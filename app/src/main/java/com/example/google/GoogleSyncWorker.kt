package com.example.google

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.data.AppDatabase
import com.example.data.BackupHistoryEntity
import com.example.data.Repository
import com.example.data.SyncLogEntity
import com.example.data.SyncQueueEntity
import com.example.utils.ExcelGenerator
import com.example.utils.FormatUtils
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class GoogleSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = AppDatabase.getDatabase(applicationContext)
        val repo = Repository(db)
        val isPeriodicBackup = inputData.getBoolean(KEY_PERIODIC_BACKUP, false)

        return try {
            val driveToken = GoogleWorkspacePrefs.getToken(applicationContext, GoogleServiceType.DRIVE)
            val calendarToken = GoogleWorkspacePrefs.getToken(applicationContext, GoogleServiceType.CALENDAR)

            if (isPeriodicBackup &&
                GoogleWorkspacePrefs.isServiceEnabled(applicationContext, GoogleServiceType.DRIVE) &&
                !driveToken.isNullOrBlank()
            ) {
                repo.enqueueSyncTask(
                    SyncQueueEntity(
                        dedupKey = "BACKUP_Daily_${FormatUtils.todayIso()}",
                        service = GoogleServiceType.DRIVE.name,
                        operation = OP_BACKUP,
                        targetId = "Daily"
                    )
                )
            }

            val pendingTasks = repo.getPendingSyncTasks()
            if (pendingTasks.isEmpty()) return Result.success()

            val allBookings = repo.allBookings.first()
            val allDrivers = repo.allDrivers.first()
            val allVehicles = repo.allVehicles.first()
            val allExpenses = repo.allExpenses.first()
            val reminderMinutes = GoogleWorkspacePrefs.getReminderMinutes(applicationContext)
            val deleteOnCancel = GoogleWorkspacePrefs.isDeleteOnCancel(applicationContext)

            var shouldRetryLater = false

            for (task in pendingTasks) {
                when (task.operation) {
                    OP_UPLOAD_EXCEL -> {
                        if (!GoogleWorkspacePrefs.isServiceEnabled(applicationContext, GoogleServiceType.DRIVE)) continue
                        val dateIso = task.targetId
                        val dateBookings = allBookings.filter { it.journeyDate == dateIso }
                        val loc = ExcelGenerator.resolveDailyLocation(dateIso)
                        val xlsxFile = ExcelGenerator.generateDailyBookingsXlsx(applicationContext, dateIso, dateBookings)
                        val segments = listOf("MG TRAVELS", "Booking Records", loc.year, loc.monthName)
                        val res = executeWithRefresh(GoogleServiceType.DRIVE) { freshToken ->
                            GoogleWorkspaceService.uploadOrUpdateDriveFile(
                                accessToken = freshToken,
                                folderSegments = segments,
                                fileName = loc.fileName,
                                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                bytes = xlsxFile.readBytes(),
                                updateExistingByName = true
                            )
                        } ?: continue
                        if (res.isSuccess) {
                            repo.removeSyncTask(task.dedupKey)
                            GoogleWorkspacePrefs.setTimestamp(applicationContext, "last_excel_upload", System.currentTimeMillis())
                            repo.insertSyncLog(
                                SyncLogEntity(
                                    service = "Drive",
                                    action = "Auto Excel Sync (${loc.fileName})",
                                    status = "Success",
                                    message = "Uploaded to MG TRAVELS/Booking Records/${loc.year}/${loc.monthName}/${loc.fileName}"
                                )
                            )
                        } else {
                            shouldRetryLater = handleFailure(repo, task, res.exceptionOrNull()) || shouldRetryLater
                        }
                    }

                    OP_BACKUP -> {
                        if (!GoogleWorkspacePrefs.isServiceEnabled(applicationContext, GoogleServiceType.DRIVE)) continue
                        val tier = task.targetId.ifBlank { "Daily" }
                        val payload = JSONObject().apply {
                            put("app", "MG TRAVELS")
                            put("schemaVersion", 4)
                            put("tier", tier)
                            put("createdAt", System.currentTimeMillis())
                            put("bookings", JSONArray().apply {
                                allBookings.forEach { b ->
                                    put(JSONObject().apply {
                                        put("id", b.id); put("customerName", b.customerName)
                                        put("customerPhone", b.customerPhone); put("customerAddress", b.customerAddress)
                                        put("journeyDate", b.journeyDate); put("pickupTime", b.pickupTime)
                                        put("pickupLocation", b.pickupLocation); put("destination", b.destination)
                                        put("vehicleId", b.vehicleId); put("vehicleName", b.vehicleName)
                                        put("vehicleNumber", b.vehicleNumber); put("driverId", b.driverId)
                                        put("driverName", b.driverName); put("driverPhone", b.driverPhone)
                                        put("journeyType", b.journeyType); put("distance", b.distance)
                                        put("totalCharge", b.totalCharge); put("advancePayment", b.advancePayment)
                                        put("totalPaid", b.totalPaid); put("remainingPayment", b.remainingPayment)
                                        put("paymentStatus", b.paymentStatus); put("bookingStatus", b.bookingStatus)
                                        put("paymentMethod", b.paymentMethod); put("notes", b.notes)
                                    })
                                }
                            })
                            put("driversCount", allDrivers.size)
                            put("vehiclesCount", allVehicles.size)
                            put("expensesCount", allExpenses.size)
                        }.toString(2)

                        val checksum = FormatUtils.sha256(payload)
                        val encrypted = BackupCrypto.encryptAes256Gcm(payload.toByteArray(Charsets.UTF_8))
                        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                        val fileName = "mg_travels_${tier.lowercase()}_$stamp.enc"
                        val localDir = File(applicationContext.filesDir, "backups").apply { mkdirs() }
                        val localFile = File(localDir, fileName).apply { writeBytes(encrypted) }

                        val segments = listOf("MG TRAVELS", "Backup", "$tier Backup")
                        val res = executeWithRefresh(GoogleServiceType.DRIVE) { freshToken ->
                            GoogleWorkspaceService.uploadOrUpdateDriveFile(
                                accessToken = freshToken,
                                folderSegments = segments,
                                fileName = fileName,
                                mimeType = "application/octet-stream",
                                bytes = encrypted,
                                updateExistingByName = false
                            )
                        } ?: continue
                        if (res.isSuccess) {
                            repo.removeSyncTask(task.dedupKey)
                            GoogleWorkspacePrefs.setTimestamp(applicationContext, "last_backup", System.currentTimeMillis())
                            repo.insertBackup(
                                BackupHistoryEntity(
                                    fileName = fileName,
                                    sizeBytes = localFile.length(),
                                    checksumSha256 = checksum,
                                    recordCount = allBookings.size + allDrivers.size + allVehicles.size + allExpenses.size,
                                    status = "Drive Verified ($tier)",
                                    driveFileId = res.getOrDefault(""),
                                    tier = tier
                                )
                            )
                            repo.insertSyncLog(
                                SyncLogEntity(
                                    service = "Drive",
                                    action = "$tier Backup",
                                    status = "Success",
                                    message = "Uploaded $fileName to Backup/$tier Backup"
                                )
                            )
                        } else {
                            shouldRetryLater = handleFailure(repo, task, res.exceptionOrNull()) || shouldRetryLater
                        }
                    }

                    OP_UPSERT_EVENT -> {
                        if (!GoogleWorkspacePrefs.isServiceEnabled(applicationContext, GoogleServiceType.CALENDAR)) continue
                        val booking = allBookings.firstOrNull { it.id == task.targetId }
                        if (booking == null) {
                            repo.removeSyncTask(task.dedupKey)
                            continue
                        }
                        val res = executeWithRefresh(GoogleServiceType.CALENDAR) { freshToken ->
                            GoogleWorkspaceService.upsertBookingCalendarEvent(
                                accessToken = freshToken,
                                booking = booking,
                                reminderMinutes = reminderMinutes
                            )
                        } ?: continue
                        if (res.isSuccess) {
                            val eventId = res.getOrDefault("")
                            repo.updateBooking(booking.copy(googleCalendarEventId = eventId))
                            repo.removeSyncTask(task.dedupKey)
                            GoogleWorkspacePrefs.setTimestamp(applicationContext, "last_calendar_sync", System.currentTimeMillis())
                            repo.insertSyncLog(
                                SyncLogEntity(
                                    service = "Calendar",
                                    action = "Sync ${booking.id}",
                                    status = "Success",
                                    message = "Calendar event synced (${booking.journeyDate})"
                                )
                            )
                        } else {
                            shouldRetryLater = handleFailure(repo, task, res.exceptionOrNull()) || shouldRetryLater
                        }
                    }

                    OP_CANCEL_EVENT -> {
                        if (!GoogleWorkspacePrefs.isServiceEnabled(applicationContext, GoogleServiceType.CALENDAR)) continue
                        val booking = allBookings.firstOrNull { it.id == task.targetId }
                        if (booking == null) {
                            repo.removeSyncTask(task.dedupKey)
                            continue
                        }
                        val res = executeWithRefresh(GoogleServiceType.CALENDAR) { freshToken ->
                            GoogleWorkspaceService.cancelOrDeleteBookingCalendarEvent(
                                accessToken = freshToken,
                                booking = booking,
                                deleteEvent = deleteOnCancel,
                                reminderMinutes = reminderMinutes
                            )
                        } ?: continue
                        if (res.isSuccess) {
                            repo.updateBooking(booking.copy(googleCalendarEventId = res.getOrDefault("")))
                            repo.removeSyncTask(task.dedupKey)
                            GoogleWorkspacePrefs.setTimestamp(applicationContext, "last_calendar_sync", System.currentTimeMillis())
                            repo.insertSyncLog(
                                SyncLogEntity(
                                    service = "Calendar",
                                    action = "Cancel ${booking.id}",
                                    status = "Success",
                                    message = if (deleteOnCancel) "Calendar event removed" else "Calendar event marked cancelled"
                                )
                            )
                        } else {
                            shouldRetryLater = handleFailure(repo, task, res.exceptionOrNull()) || shouldRetryLater
                        }
                    }
                }
            }

            if (shouldRetryLater && runAttemptCount < 4) Result.retry() else Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Background GoogleSyncWorker failed", e)
            if (runAttemptCount < 4) Result.retry() else Result.failure()
        }
    }

    private suspend fun <T> executeWithRefresh(
        service: GoogleServiceType,
        block: suspend (String) -> kotlin.Result<T>
    ): kotlin.Result<T>? {
        val token = GoogleWorkspacePrefs.getToken(applicationContext, service)
        if (token.isNullOrBlank()) return null
        val first = block(token)
        val apiErr = first.exceptionOrNull() as? GoogleApiException
        if (apiErr?.errorKind == GoogleApiErrorKind.AUTH_EXPIRED) {
            val email = GoogleWorkspacePrefs.getConnectedEmail(applicationContext).ifBlank { null }
            val refreshed = GoogleAuthRuntime.trySilentTokenRefresh(applicationContext, service, token, email)
            val freshToken = refreshed.getOrNull()
            if (!freshToken.isNullOrBlank()) {
                GoogleWorkspacePrefs.saveToken(applicationContext, service, freshToken)
                return block(freshToken)
            }
        }
        return first
    }

    private suspend fun handleFailure(
        repo: Repository,
        task: SyncQueueEntity,
        error: Throwable?
    ): Boolean {
        val apiErr = error as? GoogleApiException
        val status = when (apiErr?.errorKind) {
            GoogleApiErrorKind.AUTH_EXPIRED, GoogleApiErrorKind.PERMISSION_DENIED -> "AUTH_EXPIRED"
            else -> "FAILED"
        }
        if (apiErr?.errorKind == GoogleApiErrorKind.AUTH_EXPIRED) {
            GoogleWorkspacePrefs.saveToken(applicationContext, apiErr.service, null)
            GoogleWorkspacePrefs.setServiceEnabled(applicationContext, apiErr.service, false)
        }
        val msg = error?.localizedMessage ?: "Sync error"
        repo.enqueueSyncTask(
            task.copy(
                status = status,
                retryCount = task.retryCount + 1,
                lastError = msg,
                updatedAt = System.currentTimeMillis()
            )
        )
        repo.insertSyncLog(
            SyncLogEntity(
                service = apiErr?.service?.displayName ?: task.service,
                action = task.operation,
                status = if (status == "AUTH_EXPIRED") "Auth Expired" else "Failed",
                message = msg
            )
        )
        return status != "AUTH_EXPIRED"
    }

    companion object {
        private const val TAG = "GoogleSyncWorker"
        const val KEY_PERIODIC_BACKUP = "periodic_backup"
        const val OP_UPLOAD_EXCEL = "UPLOAD_EXCEL"
        const val OP_BACKUP = "BACKUP"
        const val OP_UPSERT_EVENT = "UPSERT_EVENT"
        const val OP_CANCEL_EVENT = "CANCEL_EVENT"

        private const val PERIODIC_WORK_NAME = "mg_travels_daily_google_sync"
        private const val IMMEDIATE_WORK_NAME = "mg_travels_pending_google_sync"

        fun schedulePeriodicBackupAndSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()

            val periodic = PeriodicWorkRequestBuilder<GoogleSyncWorker>(24, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setInputData(androidx.work.workDataOf(KEY_PERIODIC_BACKUP to true))
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                periodic
            )
        }

        fun enqueueImmediateSync(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val oneTime = OneTimeWorkRequestBuilder<GoogleSyncWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                oneTime
            )
        }
    }
}
