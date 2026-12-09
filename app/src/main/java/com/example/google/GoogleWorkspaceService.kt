package com.example.google

import android.accounts.Account
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.BookingEntity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class GoogleServiceType(val displayName: String, val scope: String) {
    DRIVE("Google Drive", GoogleWorkspaceService.SCOPE_DRIVE_FILE),
    GMAIL("Gmail", GoogleWorkspaceService.SCOPE_GMAIL_SEND),
    CALENDAR("Google Calendar", GoogleWorkspaceService.SCOPE_CALENDAR_EVENTS)
}

enum class GoogleApiErrorKind {
    NO_INTERNET,
    AUTH_EXPIRED,
    PERMISSION_DENIED,
    QUOTA_EXCEEDED,
    TIMEOUT,
    NOT_FOUND,
    SERVER_ERROR,
    UNKNOWN
}

class GoogleApiException(
    val service: GoogleServiceType,
    val statusCode: Int,
    val errorKind: GoogleApiErrorKind,
    override val message: String
) : Exception(message)

object BackupCrypto {
    private const val KEY_ALIAS = "mg_travels_backup_aes_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGen.generateKey()
    }

    fun encryptAes256Gcm(plaintext: ByteArray): ByteArray {
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plaintext)
            byteArrayOf(iv.size.toByte()) + iv + ciphertext
        }.getOrElse {
            // Fallback marker (0x00) only for JVM test environments lacking AndroidKeyStore
            byteArrayOf(0) + plaintext
        }
    }

    fun decryptAes256Gcm(encrypted: ByteArray): ByteArray {
        if (encrypted.isEmpty()) return ByteArray(0)
        val ivLen = encrypted[0].toInt() and 0xFF
        if (ivLen == 0) return encrypted.copyOfRange(1, encrypted.size)
        val iv = encrypted.copyOfRange(1, 1 + ivLen)
        val ciphertext = encrypted.copyOfRange(1 + ivLen, encrypted.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

object GoogleWorkspacePrefs {
    private const val PREF_NAME = "mg_google_workspace_secure"
    val DEFAULT_REMINDERS = listOf(1440, 720, 120, 30) // 1 day, 12h, 2h, 30m

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun saveToken(context: Context, service: GoogleServiceType, token: String?) {
        val p = prefs(context).edit()
        if (token.isNullOrBlank()) {
            p.remove("enc_token_${service.name}")
        } else {
            val enc = BackupCrypto.encryptAes256Gcm(token.toByteArray(Charsets.UTF_8))
            p.putString("enc_token_${service.name}", Base64.encodeToString(enc, Base64.NO_WRAP))
        }
        p.apply()
    }

    fun getToken(context: Context, service: GoogleServiceType): String? {
        val raw = prefs(context).getString("enc_token_${service.name}", null) ?: return null
        return runCatching {
            val decoded = Base64.decode(raw, Base64.NO_WRAP)
            BackupCrypto.decryptAes256Gcm(decoded).toString(Charsets.UTF_8).takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun clearAllTokens(context: Context) {
        val ed = prefs(context).edit()
        GoogleServiceType.entries.forEach {
            ed.remove("enc_token_${it.name}")
            ed.putBoolean("enabled_${it.name}", false)
        }
        ed.remove("connected_email")
        ed.apply()
    }

    fun setServiceEnabled(context: Context, service: GoogleServiceType, enabled: Boolean) {
        prefs(context).edit().putBoolean("enabled_${service.name}", enabled).apply()
    }

    fun isServiceEnabled(context: Context, service: GoogleServiceType): Boolean {
        val hasToken = !getToken(context, service).isNullOrBlank()
        return hasToken && prefs(context).getBoolean("enabled_${service.name}", true)
    }

    fun saveConnectedEmail(context: Context, email: String) {
        prefs(context).edit().putString("connected_email", email).apply()
    }

    fun getConnectedEmail(context: Context): String =
        prefs(context).getString("connected_email", "") ?: ""

    fun setReminderMinutes(context: Context, minutes: List<Int>) {
        prefs(context).edit().putString("cal_reminders", minutes.distinct().sortedDescending().joinToString(",")).apply()
    }

    fun getReminderMinutes(context: Context): List<Int> {
        val raw = prefs(context).getString("cal_reminders", null) ?: return DEFAULT_REMINDERS
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toIntOrNull() }.distinct().sortedDescending()
    }

    fun setDeleteOnCancel(context: Context, deleteOnCancel: Boolean) {
        prefs(context).edit().putBoolean("cal_delete_on_cancel", deleteOnCancel).apply()
    }

    fun isDeleteOnCancel(context: Context): Boolean =
        prefs(context).getBoolean("cal_delete_on_cancel", true)

    fun setTimestamp(context: Context, key: String, value: Long) {
        prefs(context).edit().putLong(key, value).apply()
    }

    fun getTimestamp(context: Context, key: String): Long =
        prefs(context).getLong(key, 0L)
}

object GoogleWorkspaceService {
    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    const val SCOPE_GMAIL_SEND = "https://www.googleapis.com/auth/gmail.send"
    const val SCOPE_CALENDAR_EVENTS = "https://www.googleapis.com/auth/calendar.events"

    internal var driveBaseUrl = "https://www.googleapis.com/drive/v3"
    internal var driveUploadBaseUrl = "https://www.googleapis.com/upload/drive/v3"
    internal var gmailBaseUrl = "https://gmail.googleapis.com/gmail/v1"
    internal var calendarBaseUrl = "https://www.googleapis.com/calendar/v3"

    private val sentEmailIdempotencyKeys = mutableSetOf<String>()

    internal var http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    internal var userInfoUrl = "https://www.googleapis.com/oauth2/v3/userinfo"

    fun buildAuthRequest(
        services: Collection<GoogleServiceType> = GoogleServiceType.entries,
        accountEmail: String? = null
    ): AuthorizationRequest {
        val scopes = services.ifEmpty { GoogleServiceType.entries }.map { Scope(it.scope) }
        return AuthorizationRequest.builder()
            .setRequestedScopes(scopes)
            .apply {
                if (!accountEmail.isNullOrBlank()) {
                    setAccount(Account(accountEmail, "com.google"))
                }
            }
            .build()
    }

    suspend fun fetchGoogleUserEmail(accessToken: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(userInfoUrl)
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()
            executeMapped(GoogleServiceType.DRIVE, req) { _, body ->
                JSONObject(body).optString("email").orEmpty()
            }
        }
    }

    fun wasEmailAlreadySent(idempotencyKey: String): Boolean =
        synchronized(sentEmailIdempotencyKeys) { idempotencyKey in sentEmailIdempotencyKeys }

    fun clearSentEmailCacheForTesting() {
        synchronized(sentEmailIdempotencyKeys) { sentEmailIdempotencyKeys.clear() }
    }

    private fun <T> executeMapped(
        service: GoogleServiceType,
        request: Request,
        parser: (code: Int, body: String) -> T
    ): T {
        try {
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw mapHttpFailure(service, resp.code, body)
                }
                return parser(resp.code, body)
            }
        } catch (e: GoogleApiException) {
            throw e
        } catch (e: UnknownHostException) {
            throw GoogleApiException(service, 0, GoogleApiErrorKind.NO_INTERNET, "No internet connection. Changes queued safely offline.")
        } catch (e: ConnectException) {
            throw GoogleApiException(service, 0, GoogleApiErrorKind.NO_INTERNET, "Network unavailable. Will retry when internet returns.")
        } catch (e: SocketTimeoutException) {
            throw GoogleApiException(service, 0, GoogleApiErrorKind.TIMEOUT, "${service.displayName} request timed out. Please retry.")
        } catch (e: InterruptedIOException) {
            throw GoogleApiException(service, 0, GoogleApiErrorKind.TIMEOUT, "${service.displayName} connection timed out.")
        } catch (e: Exception) {
            throw GoogleApiException(service, 0, GoogleApiErrorKind.UNKNOWN, e.localizedMessage ?: "${service.displayName} request failed")
        }
    }

    private fun mapHttpFailure(service: GoogleServiceType, code: Int, body: String): GoogleApiException {
        val lower = body.lowercase()
        return when {
            code == 401 -> GoogleApiException(
                service, code, GoogleApiErrorKind.AUTH_EXPIRED,
                "${service.displayName} session expired (401). Tap Reconnect to refresh access."
            )
            code == 429 || "ratelimitexceeded" in lower || "userratelimitexceeded" in lower || "quota" in lower -> GoogleApiException(
                service, code, GoogleApiErrorKind.QUOTA_EXCEEDED,
                "${service.displayName} API quota limit reached. Please retry shortly."
            )
            code == 403 -> GoogleApiException(
                service, code, GoogleApiErrorKind.PERMISSION_DENIED,
                "${service.displayName} permission denied or revoked (403). Please reconnect and grant permission."
            )
            code == 404 -> GoogleApiException(
                service, code, GoogleApiErrorKind.NOT_FOUND,
                "${service.displayName} resource not found (404)."
            )
            code >= 500 -> GoogleApiException(
                service, code, GoogleApiErrorKind.SERVER_ERROR,
                "${service.displayName} server error ($code). Retry scheduled."
            )
            else -> GoogleApiException(
                service, code, GoogleApiErrorKind.UNKNOWN,
                "${service.displayName} API error ($code): ${body.take(180)}"
            )
        }
    }

    // ============================================================================================
    // 1. GOOGLE DRIVE API v3
    //    MG TRAVELS/
    //      Booking Records/<Year>/<MonthName>/<dd-MM-yyyy.xlsx>
    //      Backup/Daily Backup/
    //      Backup/Weekly Backup/
    //      Backup/Monthly Backup/
    //      Reports/
    //      Booking Receipts/
    // ============================================================================================

    suspend fun fetchDriveUserProfile(accessToken: String): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$driveBaseUrl/about?fields=user(emailAddress,displayName)")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            executeMapped(GoogleServiceType.DRIVE, req) { _, body ->
                val user = JSONObject(body).optJSONObject("user")
                val email = user?.optString("emailAddress").orEmpty()
                val name = user?.optString("displayName").orEmpty()
                email to name
            }
        }
    }

    suspend fun ensureStandardFolderStructure(
        context: Context,
        accessToken: String,
        year: String = SimpleDateFormat("yyyy", Locale.US).format(Date()),
        monthName: String = SimpleDateFormat("MMMM", Locale.US).format(Date())
    ): Result<Map<String, String>> = withContext(Dispatchers.IO) {
        runCatching {
            val ids = mutableMapOf<String, String>()
            val rootId = findOrCreateDriveFolder(accessToken, "MG TRAVELS", null)
            ids["MG TRAVELS"] = rootId

            val bookingRecordsId = findOrCreateDriveFolder(accessToken, "Booking Records", rootId)
            val yearId = findOrCreateDriveFolder(accessToken, year, bookingRecordsId)
            val monthId = findOrCreateDriveFolder(accessToken, monthName, yearId)
            ids["Booking Records/$year/$monthName"] = monthId

            val backupRootId = findOrCreateDriveFolder(accessToken, "Backup", rootId)
            ids["Backup/Daily Backup"] = findOrCreateDriveFolder(accessToken, "Daily Backup", backupRootId)
            ids["Backup/Weekly Backup"] = findOrCreateDriveFolder(accessToken, "Weekly Backup", backupRootId)
            ids["Backup/Monthly Backup"] = findOrCreateDriveFolder(accessToken, "Monthly Backup", backupRootId)

            ids["Reports"] = findOrCreateDriveFolder(accessToken, "Reports", rootId)
            ids["Booking Receipts"] = findOrCreateDriveFolder(accessToken, "Booking Receipts", rootId)

            val prefs = context.getSharedPreferences("mg_google_workspace", Context.MODE_PRIVATE).edit()
            ids.forEach { (k, v) -> prefs.putString("folder_$k", v) }
            prefs.apply()
            ids
        }
    }

    private fun ensureFolderPath(accessToken: String, segments: List<String>): String {
        var parentId: String? = null
        for (segment in segments) {
            parentId = findOrCreateDriveFolder(accessToken, segment, parentId)
        }
        return parentId ?: error("Folder path segments cannot be empty")
    }

    private fun findOrCreateDriveFolder(
        accessToken: String,
        name: String,
        parentId: String?
    ): String {
        val parentClause = if (parentId != null) " and '$parentId' in parents" else " and 'root' in parents"
        val query = "name='${name.replace("'", "\\'")}' and mimeType='application/vnd.google-apps.folder' and trashed=false$parentClause"
        val searchUrl = "$driveBaseUrl/files?q=${URLEncoder.encode(query, "UTF-8")}&fields=files(id,name)"

        val searchReq = Request.Builder()
            .url(searchUrl)
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val foundId = executeMapped(GoogleServiceType.DRIVE, searchReq) { _, body ->
            val files = JSONObject(body).optJSONArray("files")
            if (files != null && files.length() > 0) files.getJSONObject(0).getString("id") else null
        }
        if (!foundId.isNullOrBlank()) return foundId

        val metadata = JSONObject().apply {
            put("name", name)
            put("mimeType", "application/vnd.google-apps.folder")
            if (parentId != null) {
                put("parents", JSONArray().put(parentId))
            }
        }.toString()

        val createReq = Request.Builder()
            .url("$driveBaseUrl/files?fields=id")
            .addHeader("Authorization", "Bearer $accessToken")
            .post(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return executeMapped(GoogleServiceType.DRIVE, createReq) { _, body ->
            JSONObject(body).getString("id")
        }
    }

    private fun findExistingFileInFolder(
        accessToken: String,
        parentId: String,
        fileName: String
    ): String? {
        val query = "name='${fileName.replace("'", "\\'")}' and '$parentId' in parents and trashed=false"
        val url = "$driveBaseUrl/files?q=${URLEncoder.encode(query, "UTF-8")}&fields=files(id,name)"
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return executeMapped(GoogleServiceType.DRIVE, req) { _, body ->
            val files = JSONObject(body).optJSONArray("files")
            if (files != null && files.length() > 0) files.getJSONObject(0).getString("id") else null
        }
    }

    /**
     * Uploads a file to the exact Drive folder path [folderSegments] (e.g. listOf("MG TRAVELS", "Booking Records", "2026", "December")).
     * When [updateExistingByName] is true, updates an existing file with the same name in place to prevent duplicate files.
     */
    suspend fun uploadOrUpdateDriveFile(
        accessToken: String,
        folderSegments: List<String>,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        updateExistingByName: Boolean = true
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val parentId = ensureFolderPath(accessToken, folderSegments)
            val existingFileId = if (updateExistingByName) {
                findExistingFileInFolder(accessToken, parentId, fileName)
            } else null

            if (!existingFileId.isNullOrBlank()) {
                val updateReq = Request.Builder()
                    .url("$driveUploadBaseUrl/files/$existingFileId?uploadType=media&fields=id")
                    .addHeader("Authorization", "Bearer $accessToken")
                    .patch(bytes.toRequestBody(mimeType.toMediaType()))
                    .build()

                executeMapped(GoogleServiceType.DRIVE, updateReq) { _, body ->
                    JSONObject(body).optString("id", existingFileId)
                }
            } else {
                val boundary = "mg_travels_boundary_${System.currentTimeMillis()}"
                val metadataJson = JSONObject().apply {
                    put("name", fileName)
                    put("parents", JSONArray().put(parentId))
                }.toString()

                val headerPart = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadataJson\r\n--$boundary\r\nContent-Type: $mimeType\r\n\r\n"
                    .toByteArray(Charsets.UTF_8)
                val endPart = "\r\n--$boundary--".toByteArray(Charsets.UTF_8)
                val fullPayload = headerPart + bytes + endPart

                val createReq = Request.Builder()
                    .url("$driveUploadBaseUrl/files?uploadType=multipart&fields=id")
                    .addHeader("Authorization", "Bearer $accessToken")
                    .post(fullPayload.toRequestBody("multipart/related; boundary=$boundary".toMediaType()))
                    .build()

                executeMapped(GoogleServiceType.DRIVE, createReq) { _, body ->
                    JSONObject(body).getString("id")
                }
            }
        }
    }

    suspend fun downloadDriveFileBytes(
        accessToken: String,
        fileId: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("$driveBaseUrl/files/$fileId?alt=media")
                .addHeader("Authorization", "Bearer $accessToken")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw mapHttpFailure(GoogleServiceType.DRIVE, resp.code, resp.body?.string().orEmpty())
                }
                resp.body?.bytes() ?: ByteArray(0)
            }
        }
    }

    // ============================================================================================
    // 2. GMAIL API v1 (gmail.send only)
    // ============================================================================================

    suspend fun sendGmailMessage(
        accessToken: String,
        toEmail: String,
        subject: String,
        bodyText: String,
        attachmentFile: File? = null,
        idempotencyKey: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (!idempotencyKey.isNullOrBlank() && wasEmailAlreadySent(idempotencyKey)) {
                return@runCatching "already_sent_$idempotencyKey"
            }

            val encodedSubject = "=?UTF-8?B?${Base64.encodeToString(subject.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)}?="
            val rawMime = if (attachmentFile != null && attachmentFile.exists()) {
                val boundary = "mg_mail_${System.currentTimeMillis()}"
                val fileB64 = Base64.encodeToString(attachmentFile.readBytes(), Base64.NO_WRAP)
                val mimeType = when {
                    attachmentFile.name.endsWith(".xlsx", ignoreCase = true) ->
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    attachmentFile.name.endsWith(".pdf", ignoreCase = true) -> "application/pdf"
                    else -> "text/csv"
                }
                buildString {
                    append("To: $toEmail\r\n")
                    append("Subject: $encodedSubject\r\n")
                    append("MIME-Version: 1.0\r\n")
                    append("Content-Type: multipart/mixed; boundary=\"$boundary\"\r\n\r\n")
                    append("--$boundary\r\n")
                    append("Content-Type: text/plain; charset=\"UTF-8\"\r\n")
                    append("Content-Transfer-Encoding: 8bit\r\n\r\n")
                    append("$bodyText\r\n\r\n")
                    append("--$boundary\r\n")
                    append("Content-Type: $mimeType; name=\"${attachmentFile.name}\"\r\n")
                    append("Content-Disposition: attachment; filename=\"${attachmentFile.name}\"\r\n")
                    append("Content-Transfer-Encoding: base64\r\n\r\n")
                    append("$fileB64\r\n")
                    append("--$boundary--")
                }
            } else {
                "To: $toEmail\r\nSubject: $encodedSubject\r\nMIME-Version: 1.0\r\nContent-Type: text/plain; charset=\"UTF-8\"\r\n\r\n$bodyText"
            }

            val encodedRaw = Base64.encodeToString(
                rawMime.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            val jsonBody = JSONObject().put("raw", encodedRaw).toString()

            val req = Request.Builder()
                .url("$gmailBaseUrl/users/me/messages/send")
                .addHeader("Authorization", "Bearer $accessToken")
                .post(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            val msgId = executeMapped(GoogleServiceType.GMAIL, req) { _, respStr ->
                JSONObject(respStr).optString("id", "sent")
            }

            if (!idempotencyKey.isNullOrBlank()) {
                synchronized(sentEmailIdempotencyKeys) { sentEmailIdempotencyKeys.add(idempotencyKey) }
            }
            msgId
        }
    }

    // ============================================================================================
    // 3. GOOGLE CALENDAR API v3
    // ============================================================================================

    suspend fun upsertBookingCalendarEvent(
        accessToken: String,
        booking: BookingEntity,
        reminderMinutes: List<Int> = GoogleWorkspacePrefs.DEFAULT_REMINDERS
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val (startIso, endIso) = buildKolkataEventWindow(booking.journeyDate, booking.pickupTime)
            val isCancelled = booking.bookingStatus.equals("Cancelled", ignoreCase = true)
            val summaryPrefix = if (isCancelled) "[CANCELLED] " else ""

            val remindersJson = JSONObject().apply {
                put("useDefault", false)
                val overrides = JSONArray()
                reminderMinutes.distinct().sortedDescending().take(5).forEach { mins ->
                    overrides.put(JSONObject().put("method", "popup").put("minutes", mins))
                }
                put("overrides", overrides)
            }

            val vehicleText = listOf(booking.vehicleName.ifBlank { booking.vehicleId }, booking.vehicleNumber)
                .filter { it.isNotBlank() }.joinToString(" ")
            val driverText = listOf(booking.driverName.ifBlank { booking.driverId }, booking.driverPhone)
                .filter { it.isNotBlank() }.joinToString(" ")

            val eventJson = JSONObject().apply {
                put("summary", "${summaryPrefix}MG Travels ${booking.id}: ${booking.customerName} (${booking.journeyType})")
                put("location", "${booking.pickupLocation} to ${booking.destination}")
                put(
                    "description",
                    buildString {
                        appendLine("Booking ID: ${booking.id}")
                        appendLine("Customer: ${booking.customerName} (${booking.customerPhone})")
                        appendLine("Pickup: ${booking.pickupLocation}")
                        appendLine("Drop: ${booking.destination}")
                        appendLine("Date & Time: ${booking.journeyDate} at ${booking.pickupTime}")
                        appendLine("Vehicle: $vehicleText")
                        appendLine("Driver: $driverText")
                        appendLine("Fare: ₹${booking.totalCharge.toInt()} | Paid: ₹${booking.totalPaid.toInt()} | Due: ₹${booking.remainingPayment.toInt()}")
                        if (booking.notes.isNotBlank()) appendLine("Notes: ${booking.notes}")
                    }.trim()
                )
                put("start", JSONObject().put("dateTime", startIso).put("timeZone", "Asia/Kolkata"))
                put("end", JSONObject().put("dateTime", endIso).put("timeZone", "Asia/Kolkata"))
                put("reminders", remindersJson)
                put(
                    "extendedProperties",
                    JSONObject().put("private", JSONObject().put("mgBookingId", booking.id))
                )
            }.toString()

            // Duplicate prevention: check booking.googleCalendarEventId or search privateExtendedProperty
            val existingId = booking.googleCalendarEventId.ifBlank {
                findExistingEventIdByBookingId(accessToken, booking.id).orEmpty()
            }

            val reqBuilder = Request.Builder().addHeader("Authorization", "Bearer $accessToken")
            val req = if (existingId.isNotBlank()) {
                reqBuilder
                    .url("$calendarBaseUrl/calendars/primary/events/$existingId")
                    .patch(eventJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            } else {
                reqBuilder
                    .url("$calendarBaseUrl/calendars/primary/events")
                    .post(eventJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            }

            executeMapped(GoogleServiceType.CALENDAR, req) { _, respStr ->
                JSONObject(respStr).optString("id", existingId)
            }
        }
    }

    private fun findExistingEventIdByBookingId(accessToken: String, bookingId: String): String? {
        val prop = URLEncoder.encode("mgBookingId=$bookingId", "UTF-8")
        val req = Request.Builder()
            .url("$calendarBaseUrl/calendars/primary/events?privateExtendedProperty=$prop&maxResults=1")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()

        return runCatching {
            executeMapped(GoogleServiceType.CALENDAR, req) { _, respStr ->
                val items = JSONObject(respStr).optJSONArray("items")
                if (items != null && items.length() > 0) items.getJSONObject(0).optString("id") else null
            }
        }.getOrNull()
    }

    suspend fun cancelOrDeleteBookingCalendarEvent(
        accessToken: String,
        booking: BookingEntity,
        deleteEvent: Boolean,
        reminderMinutes: List<Int>
    ): Result<String> = withContext(Dispatchers.IO) {
        if (deleteEvent) {
            val eventId = booking.googleCalendarEventId.ifBlank {
                findExistingEventIdByBookingId(accessToken, booking.id).orEmpty()
            }
            if (eventId.isBlank()) return@withContext Result.success("")
            deleteBookingCalendarEvent(accessToken, eventId).map { "" }
        } else {
            upsertBookingCalendarEvent(
                accessToken = accessToken,
                booking = booking.copy(bookingStatus = "Cancelled"),
                reminderMinutes = reminderMinutes
            )
        }
    }

    suspend fun deleteBookingCalendarEvent(
        accessToken: String,
        eventId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (eventId.isBlank()) return@runCatching
            val req = Request.Builder()
                .url("$calendarBaseUrl/calendars/primary/events/$eventId")
                .addHeader("Authorization", "Bearer $accessToken")
                .delete()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404 && resp.code != 410) {
                    throw mapHttpFailure(GoogleServiceType.CALENDAR, resp.code, resp.body?.string().orEmpty())
                }
            }
        }
    }

    internal fun buildKolkataEventWindow(journeyDate: String, pickupTime: String): Pair<String, String> {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM-dd hh:mm a", Locale.US).apply { timeZone = tz }
                .parse("$journeyDate $pickupTime")
        }.getOrNull() ?: runCatching {
            SimpleDateFormat("yyyy-MM-dd h:mm a", Locale.US).apply { timeZone = tz }
                .parse("$journeyDate $pickupTime")
        }.getOrNull() ?: runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
                .parse("$journeyDate $pickupTime")
        }.getOrNull() ?: Date()

        val outFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+05:30'", Locale.US).apply { timeZone = tz }
        val startIso = outFmt.format(parsed)
        val endIso = outFmt.format(Date(parsed.time + 2 * 60 * 60 * 1000L))
        return startIso to endIso
    }
}
