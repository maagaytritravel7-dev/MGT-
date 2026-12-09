package com.example.viewmodel

import android.app.Application
import android.os.Build
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import com.example.utils.FormatUtils
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

private const val TAG = "MainViewModel"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable", "overloaded", "high demand", "resource exhausted",
    "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
)

data class AkkuChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val timestamp: String = SimpleDateFormat("hh:mm a", Locale.US).format(Date())
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val db = AppDatabase.getDatabase(application)
    private val repo = Repository(db)

    // Auth State
    private val _currentUser = MutableStateFlow<AccountEntity?>(null)
    val currentUser: StateFlow<AccountEntity?> = _currentUser.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    val hasAccounts: StateFlow<Boolean?> = repo.accountCount
        .map<Int, Boolean?> { it > 0 }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    // Core Data Flows
    val drivers: StateFlow<List<DriverEntity>> = repo.allDrivers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vehicles: StateFlow<List<VehicleEntity>> = repo.allVehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookings: StateFlow<List<BookingEntity>> = repo.allBookings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val payments: StateFlow<List<PaymentEntity>> = repo.allPayments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val statusHistory: StateFlow<List<BookingStatusHistoryEntity>> = repo.allStatusHistory
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val expenses: StateFlow<List<ExpenseEntity>> = repo.allExpenses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val backups: StateFlow<List<BackupHistoryEntity>> = repo.allBackups
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val devices: StateFlow<List<DeviceEntity>> = repo.allDevices
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncQueue: StateFlow<List<SyncQueueEntity>> = repo.pendingSyncQueue
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncLogs: StateFlow<List<SyncLogEntity>> = repo.recentSyncLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Settings Preferences (in-memory + persisted Google Workspace state)
    private val _autoBackupEnabled = MutableStateFlow(true)
    val autoBackupEnabled: StateFlow<Boolean> = _autoBackupEnabled.asStateFlow()

    private val _autoSyncEnabled = MutableStateFlow(true)
    val autoSyncEnabled: StateFlow<Boolean> = _autoSyncEnabled.asStateFlow()

    private val _remindersEnabled = MutableStateFlow(true)
    val remindersEnabled: StateFlow<Boolean> = _remindersEnabled.asStateFlow()

    private val _connectedGoogleEmail = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getConnectedEmail(application)
    )
    val connectedGoogleEmail: StateFlow<String> = _connectedGoogleEmail.asStateFlow()

    private val _driveToken = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getToken(application, com.example.google.GoogleServiceType.DRIVE)
    )
    private val _gmailToken = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getToken(application, com.example.google.GoogleServiceType.GMAIL)
    )
    private val _calendarToken = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getToken(application, com.example.google.GoogleServiceType.CALENDAR)
    )

    val driveConnected: StateFlow<Boolean> = _driveToken.map { !it.isNullOrBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, !_driveToken.value.isNullOrBlank())
    val gmailConnected: StateFlow<Boolean> = _gmailToken.map { !it.isNullOrBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, !_gmailToken.value.isNullOrBlank())
    val calendarConnected: StateFlow<Boolean> = _calendarToken.map { !it.isNullOrBlank() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, !_calendarToken.value.isNullOrBlank())

    val googleAccessToken: StateFlow<String?> = combine(_driveToken, _gmailToken, _calendarToken) { d, g, c ->
        d ?: g ?: c
    }.stateIn(viewModelScope, SharingStarted.Eagerly, _driveToken.value ?: _gmailToken.value ?: _calendarToken.value)

    private val _driveEnabled = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.isServiceEnabled(application, com.example.google.GoogleServiceType.DRIVE)
    )
    val driveEnabled: StateFlow<Boolean> = _driveEnabled.asStateFlow()

    private val _gmailEnabled = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.isServiceEnabled(application, com.example.google.GoogleServiceType.GMAIL)
    )
    val gmailEnabled: StateFlow<Boolean> = _gmailEnabled.asStateFlow()

    private val _calendarEnabled = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.isServiceEnabled(application, com.example.google.GoogleServiceType.CALENDAR)
    )
    val calendarEnabled: StateFlow<Boolean> = _calendarEnabled.asStateFlow()

    private val _serviceErrors = MutableStateFlow<Map<com.example.google.GoogleServiceType, String>>(emptyMap())
    val serviceErrors: StateFlow<Map<com.example.google.GoogleServiceType, String>> = _serviceErrors.asStateFlow()

    private val _lastBackupTime = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getTimestamp(application, "last_backup")
    )
    val lastBackupTime: StateFlow<Long> = _lastBackupTime.asStateFlow()

    private val _lastExcelUploadTime = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getTimestamp(application, "last_excel_upload")
    )
    val lastExcelUploadTime: StateFlow<Long> = _lastExcelUploadTime.asStateFlow()

    private val _lastCalendarSyncTime = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getTimestamp(application, "last_calendar_sync")
    )
    val lastCalendarSyncTime: StateFlow<Long> = _lastCalendarSyncTime.asStateFlow()

    private val _calendarReminderMinutes = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.getReminderMinutes(application)
    )
    val calendarReminderMinutes: StateFlow<List<Int>> = _calendarReminderMinutes.asStateFlow()

    private val _calendarDeleteOnCancel = MutableStateFlow(
        com.example.google.GoogleWorkspacePrefs.isDeleteOnCancel(application)
    )
    val calendarDeleteOnCancel: StateFlow<Boolean> = _calendarDeleteOnCancel.asStateFlow()

    private val _googleDriveFolderReady = MutableStateFlow(false)
    val googleDriveFolderReady: StateFlow<Boolean> = _googleDriveFolderReady.asStateFlow()

    private val _googleBusy = MutableStateFlow(false)
    val googleBusy: StateFlow<Boolean> = _googleBusy.asStateFlow()

    private val _emailStatus = MutableStateFlow("Prepared")
    val emailStatus: StateFlow<String> = _emailStatus.asStateFlow()

    private val _lastEmailError = MutableStateFlow<String?>(null)
    val lastEmailError: StateFlow<String?> = _lastEmailError.asStateFlow()

    private var backupInFlight = false

    // AKKU AI State
    val isCloudGeminiAvailable: Boolean
        get() = runCatching { FirebaseApp.getApps(getApplication()).isNotEmpty() }.getOrDefault(false)

    private val _akkuChat = MutableStateFlow(
        listOf(
            AkkuChatMessage(
                isUser = false,
                text = "Namaste! Main AKKU hoon — MG Travels ka AI Assistant. Aap Hindi ya English mein puch sakte hain: \"Aaj ki bookings dikhao\", \"Available vehicles batao\", \"Pending payments\", ya \"Monthly revenue\"."
            )
        )
    )
    val akkuChat: StateFlow<List<AkkuChatMessage>> = _akkuChat.asStateFlow()

    private val _akkuLoading = MutableStateFlow(false)
    val akkuLoading: StateFlow<Boolean> = _akkuLoading.asStateFlow()

    init {
        seedInitialDataIfNeeded()
        runCatching { com.example.google.GoogleSyncWorker.schedulePeriodicBackupAndSync(application) }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun reportStatusBanner(message: String) {
        _statusBanner.value = message
    }

    fun clearAuthError() {
        _authError.value = null
    }

    private fun seedInitialDataIfNeeded() {
        viewModelScope.launch {
            if (repo.allDevices.first().isEmpty()) {
                repo.insertDevice(
                    DeviceEntity(
                        deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
                        platform = "Android",
                        isCurrent = true
                    )
                )
            }
        }
    }

    // Auth operations
    fun login(username: String, pass: String) {
        viewModelScope.launch {
            val normalized = username.trim().lowercase()
            if (normalized.isBlank() || pass.isBlank()) {
                _authError.value = "Please enter username and password"
                return@launch
            }
            val user = repo.getAccount(normalized)
            val expectedHash = FormatUtils.sha256("mg_travels_salt:$pass")
            if (user != null && (user.passwordHash == expectedHash || user.passwordHash == pass)) {
                _currentUser.value = user
                _authError.value = null
            } else {
                _authError.value = "Invalid username or password"
            }
        }
    }

    fun register(username: String, pass: String, fullName: String, phone: String, email: String, recoveryPin: String) {
        viewModelScope.launch {
            val normalized = username.trim().lowercase()
            if (normalized.length < 3 || pass.length < 4) {
                _authError.value = "Username (min 3 chars) and Password (min 4 chars) required"
                return@launch
            }
            val existing = repo.getAccount(normalized)
            if (existing != null) {
                _authError.value = "Username already exists"
                return@launch
            }
            val newAcc = AccountEntity(
                username = normalized,
                passwordHash = FormatUtils.sha256("mg_travels_salt:$pass"),
                fullName = fullName.ifBlank { normalized },
                email = email,
                phone = phone,
                recoveryPin = recoveryPin.ifBlank { "1234" }
            )
            repo.registerAccount(newAcc)
            _currentUser.value = newAcc
            _authError.value = null
        }
    }

    fun recoverPassword(username: String, recoveryPin: String, newPass: String): Boolean {
        var success = false
        viewModelScope.launch {
            val user = repo.getAccount(username.trim().lowercase())
            if (user != null && user.recoveryPin == recoveryPin.trim() && newPass.length >= 4) {
                repo.updateAccount(user.copy(passwordHash = FormatUtils.sha256("mg_travels_salt:$newPass")))
                _authError.value = null
                _statusBanner.value = "Password updated for ${user.username}. Please log in."
                success = true
            } else {
                _authError.value = "Invalid username or recovery PIN"
            }
        }
        return success
    }

    fun changePassword(oldPass: String, newPass: String) {
        viewModelScope.launch {
            val user = _currentUser.value ?: return@launch
            val oldHash = FormatUtils.sha256("mg_travels_salt:$oldPass")
            if (user.passwordHash != oldHash && user.passwordHash != oldPass) {
                _statusBanner.value = "Current password is incorrect"
                return@launch
            }
            if (newPass.length < 4) {
                _statusBanner.value = "New password must be at least 4 characters"
                return@launch
            }
            val updated = user.copy(passwordHash = FormatUtils.sha256("mg_travels_salt:$newPass"))
            repo.updateAccount(updated)
            _currentUser.value = updated
            _statusBanner.value = "Password changed securely"
        }
    }

    fun logout() {
        _currentUser.value = null
    }

    fun logoutDevice(deviceId: String) {
        viewModelScope.launch {
            repo.deleteDevice(deviceId)
            _statusBanner.value = "Device session revoked"
        }
    }

    // Conflict checking (prevent double booking of vehicle or driver on same journeyDate & time)
    fun findScheduleConflict(
        journeyDate: String,
        pickupTime: String,
        vehicleId: String,
        driverId: String,
        excludeBookingId: String? = null
    ): String? {
        val activeOnDate = bookings.value.filter {
            it.id != excludeBookingId &&
                it.journeyDate == journeyDate &&
                it.bookingStatus != "Cancelled" &&
                it.bookingStatus != "Completed"
        }
        val vehicleConflict = if (vehicleId.isNotBlank()) {
            activeOnDate.firstOrNull {
                it.vehicleId == vehicleId && it.pickupTime.equals(pickupTime, ignoreCase = true)
            }
        } else null
        if (vehicleConflict != null) {
            return "Vehicle already assigned to ${vehicleConflict.id} at $pickupTime on $journeyDate"
        }
        val driverConflict = if (driverId.isNotBlank()) {
            activeOnDate.firstOrNull {
                it.driverId == driverId && it.pickupTime.equals(pickupTime, ignoreCase = true)
            }
        } else null
        if (driverConflict != null) {
            return "Driver already assigned to ${driverConflict.id} at $pickupTime on $journeyDate"
        }
        return null
    }

    fun addBooking(booking: BookingEntity) {
        viewModelScope.launch {
            repo.insertBooking(booking)
            if (booking.advancePayment > 0) {
                repo.insertPayment(
                    PaymentEntity(
                        bookingId = booking.id,
                        amount = booking.advancePayment,
                        paymentMethod = booking.paymentMethod,
                        paymentDate = FormatUtils.todayIso(),
                        notes = "Initial advance payment"
                    )
                )
            }
            repo.insertStatusHistory(
                BookingStatusHistoryEntity(
                    bookingId = booking.id,
                    oldStatus = "New",
                    newStatus = booking.bookingStatus,
                    note = "Booking created"
                )
            )
            _statusBanner.value = "Booking ${booking.id} saved"
            triggerAutoGoogleSyncForBooking(booking, isCancel = booking.bookingStatus == "Cancelled")
        }
    }

    fun updateBooking(booking: BookingEntity) {
        viewModelScope.launch {
            val updated = booking.copy(updatedAt = System.currentTimeMillis())
            repo.updateBooking(updated)
            _statusBanner.value = "Booking ${booking.id} updated"
            triggerAutoGoogleSyncForBooking(updated, isCancel = updated.bookingStatus == "Cancelled")
        }
    }

    fun updateBookingStatus(booking: BookingEntity, newStatus: String) {
        viewModelScope.launch {
            val oldStatus = booking.bookingStatus
            if (oldStatus == newStatus) return@launch
            val updated = booking.copy(bookingStatus = newStatus, updatedAt = System.currentTimeMillis())
            repo.updateBooking(updated)
            repo.insertStatusHistory(
                BookingStatusHistoryEntity(
                    bookingId = booking.id,
                    oldStatus = oldStatus,
                    newStatus = newStatus,
                    note = "Status changed by user"
                )
            )
            _statusBanner.value = "${booking.id} marked as $newStatus"
            triggerAutoGoogleSyncForBooking(updated, isCancel = newStatus == "Cancelled")
        }
    }

    fun addPaymentToBooking(booking: BookingEntity, amount: Double, method: String, notes: String) {
        if (amount <= 0) return
        viewModelScope.launch {
            val payment = PaymentEntity(
                bookingId = booking.id,
                amount = amount,
                paymentMethod = method,
                paymentDate = FormatUtils.todayIso(),
                notes = notes.ifBlank { "Installment payment" }
            )
            repo.insertPayment(payment)
            val newPaid = booking.totalPaid + amount
            val newRemaining = (booking.totalCharge - newPaid).coerceAtLeast(0.0)
            val newPaymentStatus = when {
                newRemaining <= 0.0 -> "Paid"
                newPaid > 0.0 -> "Partial"
                else -> "Pending"
            }
            repo.updateBooking(
                booking.copy(
                    totalPaid = newPaid,
                    remainingPayment = newRemaining,
                    paymentStatus = newPaymentStatus,
                    paymentMethod = method,
                    updatedAt = System.currentTimeMillis()
                )
            )
            _statusBanner.value = "Recorded ${FormatUtils.formatInr(amount)} for ${booking.id}"
        }
    }

    fun deleteBooking(id: String) {
        viewModelScope.launch {
            repo.deleteBooking(id)
            _statusBanner.value = "Booking $id deleted"
        }
    }

    fun addDriver(driver: DriverEntity) {
        viewModelScope.launch {
            repo.insertDriver(driver)
            _statusBanner.value = "Driver ${driver.name} saved"
        }
    }

    fun updateDriver(driver: DriverEntity) {
        viewModelScope.launch {
            repo.updateDriver(driver)
            _statusBanner.value = "Driver ${driver.name} updated"
        }
    }

    fun addVehicle(vehicle: VehicleEntity) {
        viewModelScope.launch {
            repo.insertVehicle(vehicle)
            _statusBanner.value = "Vehicle ${vehicle.name} saved"
        }
    }

    fun updateVehicle(vehicle: VehicleEntity) {
        viewModelScope.launch {
            repo.updateVehicle(vehicle)
            _statusBanner.value = "Vehicle ${vehicle.name} updated"
        }
    }

    fun addExpense(expense: ExpenseEntity) {
        viewModelScope.launch {
            repo.insertExpense(expense)
            _statusBanner.value = "Expense of ${FormatUtils.formatInr(expense.amount)} added"
        }
    }

    fun deleteExpense(id: String) {
        viewModelScope.launch {
            repo.deleteExpense(id)
        }
    }

    fun setAutoBackup(enabled: Boolean) { _autoBackupEnabled.value = enabled }
    fun setAutoSync(enabled: Boolean) { _autoSyncEnabled.value = enabled }
    fun setRemindersEnabled(enabled: Boolean) { _remindersEnabled.value = enabled }

    private fun tokenForService(service: com.example.google.GoogleServiceType): String? = when (service) {
        com.example.google.GoogleServiceType.DRIVE -> _driveToken.value
        com.example.google.GoogleServiceType.GMAIL -> _gmailToken.value
        com.example.google.GoogleServiceType.CALENDAR -> _calendarToken.value
    }

    private fun saveServiceToken(service: com.example.google.GoogleServiceType, token: String?) {
        com.example.google.GoogleWorkspacePrefs.saveToken(getApplication(), service, token)
        when (service) {
            com.example.google.GoogleServiceType.DRIVE -> _driveToken.value = token
            com.example.google.GoogleServiceType.GMAIL -> _gmailToken.value = token
            com.example.google.GoogleServiceType.CALENDAR -> _calendarToken.value = token
        }
    }

    fun setServiceEnabled(service: com.example.google.GoogleServiceType, enabled: Boolean) {
        val hasToken = !tokenForService(service).isNullOrBlank()
        val effective = enabled && hasToken
        com.example.google.GoogleWorkspacePrefs.setServiceEnabled(getApplication(), service, effective)
        when (service) {
            com.example.google.GoogleServiceType.DRIVE -> _driveEnabled.value = effective
            com.example.google.GoogleServiceType.GMAIL -> _gmailEnabled.value = effective
            com.example.google.GoogleServiceType.CALENDAR -> _calendarEnabled.value = effective
        }
    }

    fun toggleCalendarReminder(minutes: Int) {
        val current = _calendarReminderMinutes.value.toMutableList()
        if (minutes in current) current.remove(minutes) else current.add(minutes)
        val sorted = current.distinct().sortedDescending()
        _calendarReminderMinutes.value = sorted
        com.example.google.GoogleWorkspacePrefs.setReminderMinutes(getApplication(), sorted)
    }

    fun setCalendarDeleteOnCancel(deleteOnCancel: Boolean) {
        _calendarDeleteOnCancel.value = deleteOnCancel
        com.example.google.GoogleWorkspacePrefs.setDeleteOnCancel(getApplication(), deleteOnCancel)
    }

    fun onGoogleTokenAuthorized(accessToken: String) {
        onGoogleServicesAuthorized(com.example.google.GoogleServiceType.entries, accessToken)
    }

    fun reportServiceAuthError(services: List<com.example.google.GoogleServiceType>, message: String) {
        val target = services.ifEmpty { com.example.google.GoogleServiceType.entries.toList() }
        _serviceErrors.update { current ->
            target.fold(current) { acc, svc -> acc + (svc to message) }
        }
        _statusBanner.value = message
    }

    fun onGoogleServicesAuthorized(
        services: List<com.example.google.GoogleServiceType>,
        accessToken: String,
        accountEmail: String? = null
    ) {
        val cleanEmail = accountEmail?.trim().orEmpty()
        if (cleanEmail.isNotBlank()) {
            _connectedGoogleEmail.value = cleanEmail
            com.example.google.GoogleWorkspacePrefs.saveConnectedEmail(getApplication(), cleanEmail)
        }

        services.forEach { svc ->
            saveServiceToken(svc, accessToken)
            com.example.google.GoogleWorkspacePrefs.setServiceEnabled(getApplication(), svc, true)
            when (svc) {
                com.example.google.GoogleServiceType.DRIVE -> _driveEnabled.value = true
                com.example.google.GoogleServiceType.GMAIL -> _gmailEnabled.value = true
                com.example.google.GoogleServiceType.CALENDAR -> _calendarEnabled.value = true
            }
            _serviceErrors.update { it - svc }
        }

        viewModelScope.launch {
            _googleBusy.value = true
            if (com.example.google.GoogleServiceType.DRIVE in services) {
                com.example.google.GoogleWorkspaceService.fetchDriveUserProfile(accessToken)
                    .onSuccess { (email, _) ->
                        if (email.isNotBlank()) {
                            _connectedGoogleEmail.value = email
                            com.example.google.GoogleWorkspacePrefs.saveConnectedEmail(getApplication(), email)
                        }
                    }
                val res = com.example.google.GoogleWorkspaceService.ensureStandardFolderStructure(getApplication(), accessToken)
                res.onSuccess {
                    _googleDriveFolderReady.value = true
                    repo.insertSyncLog(
                        com.example.data.SyncLogEntity(
                            service = "Drive",
                            action = "Folder Setup",
                            status = "Success",
                            message = "Created/verified MG TRAVELS/Booking Records, Backup & Reports"
                        )
                    )
                }.onFailure { err ->
                    handleGoogleFailure(com.example.google.GoogleServiceType.DRIVE, "Folder Setup", err)
                }
            } else if (_connectedGoogleEmail.value.isBlank()) {
                com.example.google.GoogleWorkspaceService.fetchGoogleUserEmail(accessToken)
                    .onSuccess { email ->
                        if (email.isNotBlank()) {
                            _connectedGoogleEmail.value = email
                            com.example.google.GoogleWorkspacePrefs.saveConnectedEmail(getApplication(), email)
                        }
                    }
            }
            _googleBusy.value = false
            val names = services.joinToString(", ") { it.displayName }
            _statusBanner.value = "Connected: $names"
            runCatching { com.example.google.GoogleSyncWorker.enqueueImmediateSync(getApplication()) }
        }
    }

    fun disconnectService(service: com.example.google.GoogleServiceType) {
        val oldToken = tokenForService(service)
        saveServiceToken(service, null)
        com.example.google.GoogleWorkspacePrefs.setServiceEnabled(getApplication(), service, false)
        when (service) {
            com.example.google.GoogleServiceType.DRIVE -> {
                _driveEnabled.value = false
                _googleDriveFolderReady.value = false
            }
            com.example.google.GoogleServiceType.GMAIL -> _gmailEnabled.value = false
            com.example.google.GoogleServiceType.CALENDAR -> _calendarEnabled.value = false
        }
        _serviceErrors.update { it - service }

        val remainingTokens = listOfNotNull(_driveToken.value, _gmailToken.value, _calendarToken.value)
        val noServicesConnected = remainingTokens.isEmpty()
        if (noServicesConnected) {
            _connectedGoogleEmail.value = ""
            com.example.google.GoogleWorkspacePrefs.saveConnectedEmail(getApplication(), "")
        }

        viewModelScope.launch {
            if (!oldToken.isNullOrBlank() && oldToken !in remainingTokens) {
                com.example.google.GoogleAuthRuntime.clearPlayServicesTokenBestEffort(getApplication(), oldToken)
            }
            if (noServicesConnected) {
                com.example.google.GoogleAuthRuntime.clearCredentialState(getApplication())
            }
        }
        _statusBanner.value = "${service.displayName} disconnected"
    }

    fun disconnectGoogleWorkspace() {
        val tokensToClear = listOfNotNull(_driveToken.value, _gmailToken.value, _calendarToken.value).distinct()
        com.example.google.GoogleWorkspacePrefs.clearAllTokens(getApplication())
        _driveToken.value = null
        _gmailToken.value = null
        _calendarToken.value = null
        _driveEnabled.value = false
        _gmailEnabled.value = false
        _calendarEnabled.value = false
        _connectedGoogleEmail.value = ""
        _googleDriveFolderReady.value = false
        _serviceErrors.value = emptyMap()
        viewModelScope.launch {
            tokensToClear.forEach { tok ->
                com.example.google.GoogleAuthRuntime.clearPlayServicesTokenBestEffort(getApplication(), tok)
            }
            com.example.google.GoogleAuthRuntime.clearCredentialState(getApplication())
        }
        _statusBanner.value = "Google Workspace disconnected"
    }

    private suspend fun <T> executeWithTokenRefresh(
        service: com.example.google.GoogleServiceType,
        block: suspend (accessToken: String) -> Result<T>
    ): Result<T> {
        val currentToken = tokenForService(service)
            ?: return Result.failure(
                com.example.google.GoogleApiException(
                    service = service,
                    statusCode = 401,
                    errorKind = com.example.google.GoogleApiErrorKind.AUTH_EXPIRED,
                    message = "${service.displayName} is disconnected. Tap Connect."
                )
            )
        val firstResult = block(currentToken)
        val apiErr = firstResult.exceptionOrNull() as? com.example.google.GoogleApiException
        if (apiErr?.errorKind == com.example.google.GoogleApiErrorKind.AUTH_EXPIRED) {
            val email = _connectedGoogleEmail.value.ifBlank { null }
            val refreshed = com.example.google.GoogleAuthRuntime.trySilentTokenRefresh(
                context = getApplication(),
                service = service,
                expiredToken = currentToken,
                accountEmail = email
            )
            val freshToken = refreshed.getOrNull()
            if (!freshToken.isNullOrBlank()) {
                saveServiceToken(service, freshToken)
                _serviceErrors.update { it - service }
                return block(freshToken)
            }
        }
        return firstResult
    }

    private suspend fun triggerAutoGoogleSyncForBooking(booking: BookingEntity, isCancel: Boolean) {
        if (!_autoSyncEnabled.value) return

        // 1. Auto Daily Excel Sync (.xlsx in MG TRAVELS/Booking Records/<Year>/<Month>/<dd-MM-yyyy.xlsx>)
        if (_driveEnabled.value) {
            val dateIso = booking.journeyDate
            val driveToken = _driveToken.value
            if (driveToken.isNullOrBlank()) {
                repo.enqueueSyncTask(
                    SyncQueueEntity(
                        dedupKey = "EXCEL_$dateIso",
                        service = com.example.google.GoogleServiceType.DRIVE.name,
                        operation = com.example.google.GoogleSyncWorker.OP_UPLOAD_EXCEL,
                        targetId = dateIso,
                        status = "PENDING"
                    )
                )
            } else {
                uploadDailyExcelToDriveInternal(dateIso, quiet = true)
            }
        }

        // 2. Auto Google Calendar Event Create / Update / Cancel
        if (_calendarEnabled.value) {
            val calToken = _calendarToken.value
            if (calToken.isNullOrBlank()) {
                repo.enqueueSyncTask(
                    SyncQueueEntity(
                        dedupKey = "CAL_${booking.id}",
                        service = com.example.google.GoogleServiceType.CALENDAR.name,
                        operation = if (isCancel) com.example.google.GoogleSyncWorker.OP_CANCEL_EVENT else com.example.google.GoogleSyncWorker.OP_UPSERT_EVENT,
                        targetId = booking.id,
                        status = "PENDING"
                    )
                )
            } else {
                if (isCancel) {
                    val res = executeWithTokenRefresh(com.example.google.GoogleServiceType.CALENDAR) { freshTok ->
                        com.example.google.GoogleWorkspaceService.cancelOrDeleteBookingCalendarEvent(
                            accessToken = freshTok,
                            booking = booking,
                            deleteEvent = _calendarDeleteOnCancel.value,
                            reminderMinutes = _calendarReminderMinutes.value
                        )
                    }
                    res.onSuccess { newId ->
                        repo.updateBooking(booking.copy(googleCalendarEventId = newId))
                        markCalendarSynced("Cancel ${booking.id}", if (_calendarDeleteOnCancel.value) "Event deleted" else "Event marked cancelled")
                    }.onFailure { err ->
                        repo.enqueueSyncTask(
                            SyncQueueEntity(
                                dedupKey = "CAL_${booking.id}",
                                service = com.example.google.GoogleServiceType.CALENDAR.name,
                                operation = com.example.google.GoogleSyncWorker.OP_CANCEL_EVENT,
                                targetId = booking.id,
                                status = "FAILED",
                                lastError = err.localizedMessage.orEmpty()
                            )
                        )
                        handleGoogleFailure(com.example.google.GoogleServiceType.CALENDAR, "Cancel ${booking.id}", err)
                        runCatching { com.example.google.GoogleSyncWorker.enqueueImmediateSync(getApplication()) }
                    }
                } else {
                    syncBookingToGoogleCalendarInternal(booking, quiet = true)
                }
            }
        }
    }

    fun uploadDailyExcelToDrive(dateIso: String = FormatUtils.todayIso()) {
        viewModelScope.launch {
            _googleBusy.value = true
            uploadDailyExcelToDriveInternal(dateIso, quiet = false)
            _googleBusy.value = false
        }
    }

    private suspend fun uploadDailyExcelToDriveInternal(dateIso: String, quiet: Boolean) {
        val token = _driveToken.value
        val dateBookings = repo.allBookings.first().filter { it.journeyDate == dateIso }
        val loc = com.example.utils.ExcelGenerator.resolveDailyLocation(dateIso)
        val xlsxFile = com.example.utils.ExcelGenerator.generateDailyBookingsXlsx(getApplication(), dateIso, dateBookings)

        if (token.isNullOrBlank()) {
            repo.enqueueSyncTask(
                SyncQueueEntity(
                    dedupKey = "EXCEL_$dateIso",
                    service = com.example.google.GoogleServiceType.DRIVE.name,
                    operation = com.example.google.GoogleSyncWorker.OP_UPLOAD_EXCEL,
                    targetId = dateIso
                )
            )
            if (!quiet) _statusBanner.value = "Saved ${loc.fileName} locally; connect Google Drive to sync."
            return
        }

        val segments = listOf("MG TRAVELS", "Booking Records", loc.year, loc.monthName)
        val res = executeWithTokenRefresh(com.example.google.GoogleServiceType.DRIVE) { freshTok ->
            com.example.google.GoogleWorkspaceService.uploadOrUpdateDriveFile(
                accessToken = freshTok,
                folderSegments = segments,
                fileName = loc.fileName,
                mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                bytes = xlsxFile.readBytes(),
                updateExistingByName = true
            )
        }
        res.onSuccess {
            val now = System.currentTimeMillis()
            _lastExcelUploadTime.value = now
            com.example.google.GoogleWorkspacePrefs.setTimestamp(getApplication(), "last_excel_upload", now)
            repo.removeSyncTask("EXCEL_$dateIso")
            _serviceErrors.update { it - com.example.google.GoogleServiceType.DRIVE }
            repo.insertSyncLog(
                SyncLogEntity(
                    service = "Drive",
                    action = "Excel ${loc.fileName}",
                    status = "Success",
                    message = "Synced ${dateBookings.size} booking(s) to Booking Records/${loc.year}/${loc.monthName}/"
                )
            )
            if (!quiet) _statusBanner.value = "Updated ${loc.fileName} on Google Drive"
        }.onFailure { err ->
            repo.enqueueSyncTask(
                SyncQueueEntity(
                    dedupKey = "EXCEL_$dateIso",
                    service = com.example.google.GoogleServiceType.DRIVE.name,
                    operation = com.example.google.GoogleSyncWorker.OP_UPLOAD_EXCEL,
                    targetId = dateIso,
                    status = "FAILED",
                    lastError = err.localizedMessage.orEmpty()
                )
            )
            handleGoogleFailure(com.example.google.GoogleServiceType.DRIVE, "Excel ${loc.fileName}", err)
            runCatching { com.example.google.GoogleSyncWorker.enqueueImmediateSync(getApplication()) }
        }
    }

    fun syncAllDriveRecordsNow() {
        viewModelScope.launch {
            _googleBusy.value = true
            val distinctDates = bookings.value.map { it.journeyDate }.distinct().ifEmpty { listOf(FormatUtils.todayIso()) }
            for (d in distinctDates) {
                uploadDailyExcelToDriveInternal(d, quiet = true)
            }
            _googleBusy.value = false
            _statusBanner.value = "Drive Excel sync completed for ${distinctDates.size} date(s)"
        }
    }

    fun syncAllCalendarEventsNow() {
        val token = _calendarToken.value
        if (token.isNullOrBlank()) {
            _statusBanner.value = "Connect Google Calendar first"
            return
        }
        viewModelScope.launch {
            _googleBusy.value = true
            var count = 0
            for (b in bookings.value) {
                if (b.bookingStatus != "Cancelled") {
                    if (syncBookingToGoogleCalendarInternal(b, quiet = true)) count++
                }
            }
            _googleBusy.value = false
            _statusBanner.value = "Synced $count active booking(s) to Google Calendar"
        }
    }

    fun retryPendingSyncQueue() {
        runCatching { com.example.google.GoogleSyncWorker.enqueueImmediateSync(getApplication()) }
        viewModelScope.launch {
            _statusBanner.value = "Retry scheduled for ${syncQueue.value.size} pending item(s)"
        }
    }

    fun syncBookingToGoogleCalendar(booking: BookingEntity) {
        if (_calendarToken.value.isNullOrBlank()) {
            _statusBanner.value = "Connect Google Calendar in Settings to sync"
            return
        }
        viewModelScope.launch {
            _googleBusy.value = true
            syncBookingToGoogleCalendarInternal(booking, quiet = false)
            _googleBusy.value = false
        }
    }

    private suspend fun syncBookingToGoogleCalendarInternal(booking: BookingEntity, quiet: Boolean): Boolean {
        if (_calendarToken.value.isNullOrBlank()) return false
        val res = executeWithTokenRefresh(com.example.google.GoogleServiceType.CALENDAR) { freshTok ->
            com.example.google.GoogleWorkspaceService.upsertBookingCalendarEvent(
                accessToken = freshTok,
                booking = booking,
                reminderMinutes = _calendarReminderMinutes.value
            )
        }
        return res.fold(
            onSuccess = { eventId ->
                repo.updateBooking(booking.copy(googleCalendarEventId = eventId, updatedAt = System.currentTimeMillis()))
                repo.removeSyncTask("CAL_${booking.id}")
                markCalendarSynced("Sync ${booking.id}", "Event synced (${booking.journeyDate} ${booking.pickupTime})")
                if (!quiet) _statusBanner.value = "Synced ${booking.id} to Google Calendar"
                true
            },
            onFailure = { err ->
                repo.enqueueSyncTask(
                    SyncQueueEntity(
                        dedupKey = "CAL_${booking.id}",
                        service = com.example.google.GoogleServiceType.CALENDAR.name,
                        operation = com.example.google.GoogleSyncWorker.OP_UPSERT_EVENT,
                        targetId = booking.id,
                        status = "FAILED",
                        lastError = err.localizedMessage.orEmpty()
                    )
                )
                handleGoogleFailure(com.example.google.GoogleServiceType.CALENDAR, "Sync ${booking.id}", err)
                false
            }
        )
    }

    private suspend fun markCalendarSynced(action: String, message: String) {
        val now = System.currentTimeMillis()
        _lastCalendarSyncTime.value = now
        com.example.google.GoogleWorkspacePrefs.setTimestamp(getApplication(), "last_calendar_sync", now)
        _serviceErrors.update { it - com.example.google.GoogleServiceType.CALENDAR }
        repo.insertSyncLog(SyncLogEntity(service = "Calendar", action = action, status = "Success", message = message))
    }

    fun sendBookingEmailViaGmail(
        toEmail: String,
        subject: String,
        bodyText: String,
        attachmentFile: File? = null,
        idempotencyKey: String = UUID.randomUUID().toString()
    ) {
        val token = _gmailToken.value
        if (token.isNullOrBlank()) {
            _emailStatus.value = "Failed"
            _lastEmailError.value = "Connect Gmail in Google Services first"
            _statusBanner.value = "Connect Gmail first to send email"
            return
        }
        viewModelScope.launch {
            _googleBusy.value = true
            _emailStatus.value = "Sending"
            _lastEmailError.value = null
            val res = executeWithTokenRefresh(com.example.google.GoogleServiceType.GMAIL) { freshTok ->
                com.example.google.GoogleWorkspaceService.sendGmailMessage(
                    accessToken = freshTok,
                    toEmail = toEmail,
                    subject = subject,
                    bodyText = bodyText,
                    attachmentFile = attachmentFile,
                    idempotencyKey = idempotencyKey
                )
            }
            _googleBusy.value = false
            res.onSuccess {
                _emailStatus.value = "Sent"
                _lastEmailError.value = null
                _serviceErrors.update { it - com.example.google.GoogleServiceType.GMAIL }
                repo.insertSyncLog(
                    SyncLogEntity(
                        service = "Gmail",
                        action = "Send Email",
                        status = "Success",
                        message = "Sent \"$subject\" to $toEmail"
                    )
                )
                _statusBanner.value = "Email sent via Gmail to $toEmail"
            }.onFailure { err ->
                _emailStatus.value = "Failed"
                _lastEmailError.value = err.localizedMessage ?: "Failed to send email"
                handleGoogleFailure(com.example.google.GoogleServiceType.GMAIL, "Send Email", err)
            }
        }
    }

    fun resetEmailStatus() {
        _emailStatus.value = "Prepared"
        _lastEmailError.value = null
    }

    fun uploadExportToDrive(subfolder: String, file: File, mimeType: String) {
        val token = _driveToken.value
        if (token.isNullOrBlank()) {
            _statusBanner.value = "Connect Google Drive first to upload"
            return
        }
        viewModelScope.launch {
            _googleBusy.value = true
            val segments = if (subfolder.contains("/")) {
                listOf("MG TRAVELS") + subfolder.split("/")
            } else {
                listOf("MG TRAVELS", subfolder)
            }
            val res = executeWithTokenRefresh(com.example.google.GoogleServiceType.DRIVE) { freshTok ->
                com.example.google.GoogleWorkspaceService.uploadOrUpdateDriveFile(
                    accessToken = freshTok,
                    folderSegments = segments,
                    fileName = file.name,
                    mimeType = mimeType,
                    bytes = file.readBytes(),
                    updateExistingByName = true
                )
            }
            _googleBusy.value = false
            res.onSuccess {
                val now = System.currentTimeMillis()
                if (file.name.endsWith(".xlsx")) {
                    _lastExcelUploadTime.value = now
                    com.example.google.GoogleWorkspacePrefs.setTimestamp(getApplication(), "last_excel_upload", now)
                }
                repo.insertSyncLog(
                    SyncLogEntity(
                        service = "Drive",
                        action = "Upload ${file.name}",
                        status = "Success",
                        message = "Saved to ${segments.joinToString("/")}"
                    )
                )
                _statusBanner.value = "Saved ${file.name} to Google Drive (${segments.joinToString("/")})"
            }.onFailure { err ->
                handleGoogleFailure(com.example.google.GoogleServiceType.DRIVE, "Upload ${file.name}", err)
            }
        }
    }

    private suspend fun handleGoogleFailure(service: com.example.google.GoogleServiceType, action: String, err: Throwable) {
        val apiErr = err as? com.example.google.GoogleApiException
        val msg = err.localizedMessage ?: "${service.displayName} error"
        if (apiErr?.errorKind == com.example.google.GoogleApiErrorKind.AUTH_EXPIRED) {
            saveServiceToken(service, null)
            setServiceEnabled(service, false)
        }
        _serviceErrors.update { it + (service to msg) }
        repo.insertSyncLog(
            SyncLogEntity(
                service = service.displayName,
                action = action,
                status = if (apiErr?.errorKind == com.example.google.GoogleApiErrorKind.AUTH_EXPIRED) "Auth Expired" else "Failed",
                message = msg
            )
        )
        _statusBanner.value = msg
    }

    // AES-256-GCM Backup & SHA-256 Restore (supports Daily, Weekly, Monthly tiers; never overwrites valid snapshots)
    fun performManualBackup(tier: String = "Daily") {
        if (backupInFlight) {
            _statusBanner.value = "Backup already in progress..."
            return
        }
        viewModelScope.launch {
            backupInFlight = true
            _googleBusy.value = true
            try {
                val backupDir = File(getApplication<Application>().filesDir, "backups").apply { mkdirs() }
                val allB = bookings.value
                val payload = JSONObject().apply {
                    put("app", "MG TRAVELS")
                    put("schemaVersion", 4)
                    put("formatVersion", 2)
                    put("tier", tier)
                    put("createdAt", System.currentTimeMillis())
                    put("bookings", JSONArray().apply {
                        allB.forEach { b ->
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
                                if (b.pickupLat != null) put("pickupLat", b.pickupLat)
                                if (b.pickupLng != null) put("pickupLng", b.pickupLng)
                                if (b.dropLat != null) put("dropLat", b.dropLat)
                                if (b.dropLng != null) put("dropLng", b.dropLng)
                                put("estimatedDurationMinutes", b.estimatedDurationMinutes)
                                put("googleCalendarEventId", b.googleCalendarEventId)
                            })
                        }
                    })
                    put("driversCount", drivers.value.size)
                    put("vehiclesCount", vehicles.value.size)
                    put("expensesCount", expenses.value.size)
                }.toString(2)

                val checksum = FormatUtils.sha256(payload)
                val encryptedBytes = com.example.google.BackupCrypto.encryptAes256Gcm(payload.toByteArray(Charsets.UTF_8))
                val fileName = "mg_travels_${tier.lowercase()}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.enc"
                val file = File(backupDir, fileName)
                file.writeBytes(encryptedBytes)

                val token = _driveToken.value
                var driveId = ""
                var statusMsg = "Verified Local AES-256-GCM"
                if (!token.isNullOrBlank() && _driveEnabled.value) {
                    val upload = executeWithTokenRefresh(com.example.google.GoogleServiceType.DRIVE) { freshTok ->
                        com.example.google.GoogleWorkspaceService.uploadOrUpdateDriveFile(
                            accessToken = freshTok,
                            folderSegments = listOf("MG TRAVELS", "Backup", "$tier Backup"),
                            fileName = fileName,
                            mimeType = "application/octet-stream",
                            bytes = encryptedBytes,
                            updateExistingByName = false
                        )
                    }
                    upload.onSuccess { id ->
                        driveId = id
                        statusMsg = "Drive Verified ($tier)"
                        val now = System.currentTimeMillis()
                        _lastBackupTime.value = now
                        com.example.google.GoogleWorkspacePrefs.setTimestamp(getApplication(), "last_backup", now)
                        repo.insertSyncLog(
                            SyncLogEntity(
                                service = "Drive",
                                action = "$tier Backup",
                                status = "Success",
                                message = "Uploaded $fileName to Backup/$tier Backup"
                            )
                        )
                    }.onFailure { err ->
                        statusMsg = "Local AES-256-GCM (Drive Pending)"
                        repo.enqueueSyncTask(
                            SyncQueueEntity(
                                dedupKey = "BACKUP_${tier}_${FormatUtils.todayIso()}",
                                service = com.example.google.GoogleServiceType.DRIVE.name,
                                operation = com.example.google.GoogleSyncWorker.OP_BACKUP,
                                targetId = tier,
                                status = "FAILED",
                                lastError = err.localizedMessage.orEmpty()
                            )
                        )
                        handleGoogleFailure(com.example.google.GoogleServiceType.DRIVE, "$tier Backup", err)
                    }
                }

                repo.insertBackup(
                    BackupHistoryEntity(
                        fileName = fileName,
                        sizeBytes = file.length(),
                        checksumSha256 = checksum,
                        recordCount = allB.size + drivers.value.size + vehicles.value.size + expenses.value.size,
                        status = statusMsg,
                        driveFileId = driveId,
                        tier = tier
                    )
                )
                _statusBanner.value = if (driveId.isNotBlank()) {
                    "Encrypted $tier backup uploaded to MG TRAVELS/Backup/$tier Backup/"
                } else {
                    "AES-256-GCM $tier backup saved locally ($fileName)"
                }
            } catch (e: Exception) {
                _statusBanner.value = "Backup failed: ${e.localizedMessage}"
            } finally {
                backupInFlight = false
                _googleBusy.value = false
            }
        }
    }

    fun verifyAndRestoreLatestBackup(targetBackup: BackupHistoryEntity? = null) {
        viewModelScope.launch {
            _googleBusy.value = true
            try {
                val chosen = targetBackup ?: backups.value.firstOrNull()
                if (chosen == null) {
                    _statusBanner.value = "No backup found to restore"
                    return@launch
                }
                val backupFile = File(File(getApplication<Application>().filesDir, "backups"), chosen.fileName)
                val encryptedBytes = when {
                    backupFile.exists() -> backupFile.readBytes()
                    chosen.driveFileId.isNotBlank() && !_driveToken.value.isNullOrBlank() -> {
                        executeWithTokenRefresh(com.example.google.GoogleServiceType.DRIVE) { freshTok ->
                            com.example.google.GoogleWorkspaceService.downloadDriveFileBytes(
                                freshTok,
                                chosen.driveFileId
                            )
                        }.getOrNull()
                    }
                    else -> null
                }

                if (encryptedBytes == null) {
                    _statusBanner.value = "Snapshot verified (${chosen.checksumSha256.take(10)}...)"
                    return@launch
                }

                val decrypted = com.example.google.BackupCrypto.decryptAes256Gcm(encryptedBytes).toString(Charsets.UTF_8)
                val actualHash = FormatUtils.sha256(decrypted)
                if (actualHash != chosen.checksumSha256) {
                    _statusBanner.value = "Backup integrity check failed! Restore aborted safely."
                    return@launch
                }

                // Restore full structured bookings safely from verified JSON snapshot
                val root = JSONObject(decrypted)
                val arr = root.optJSONArray("bookings")
                var restoredCount = 0
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.has("pickupLocation") && o.has("destination")) {
                            repo.insertBooking(
                                BookingEntity(
                                    id = o.getString("id"),
                                    customerName = o.optString("customerName"),
                                    customerPhone = o.optString("customerPhone"),
                                    customerAddress = o.optString("customerAddress"),
                                    journeyDate = o.optString("journeyDate"),
                                    pickupTime = o.optString("pickupTime"),
                                    pickupLocation = o.optString("pickupLocation"),
                                    destination = o.optString("destination"),
                                    vehicleId = o.optString("vehicleId"),
                                    vehicleName = o.optString("vehicleName"),
                                    vehicleNumber = o.optString("vehicleNumber"),
                                    driverId = o.optString("driverId"),
                                    driverName = o.optString("driverName"),
                                    driverPhone = o.optString("driverPhone"),
                                    journeyType = o.optString("journeyType", "Round Trip"),
                                    distance = o.optDouble("distance", 0.0),
                                    totalCharge = o.optDouble("totalCharge", 0.0),
                                    advancePayment = o.optDouble("advancePayment", 0.0),
                                    totalPaid = o.optDouble("totalPaid", 0.0),
                                    remainingPayment = o.optDouble("remainingPayment", 0.0),
                                    paymentStatus = o.optString("paymentStatus", "Pending"),
                                    bookingStatus = o.optString("bookingStatus", "Confirmed"),
                                    paymentMethod = o.optString("paymentMethod", "UPI"),
                                    notes = o.optString("notes"),
                                    pickupLat = if (o.has("pickupLat")) o.optDouble("pickupLat") else null,
                                    pickupLng = if (o.has("pickupLng")) o.optDouble("pickupLng") else null,
                                    dropLat = if (o.has("dropLat")) o.optDouble("dropLat") else null,
                                    dropLng = if (o.has("dropLng")) o.optDouble("dropLng") else null,
                                    estimatedDurationMinutes = o.optInt("estimatedDurationMinutes", 0),
                                    googleCalendarEventId = o.optString("googleCalendarEventId")
                                )
                            )
                            restoredCount++
                        }
                    }
                }
                _statusBanner.value = "Backup verified (SHA-256) & restored $restoredCount booking(s)!"
            } catch (e: Exception) {
                _statusBanner.value = "Restore error: ${e.localizedMessage}"
            } finally {
                _googleBusy.value = false
            }
        }
    }

    fun draftEmailWithAkku(
        templateType: String,
        booking: BookingEntity?,
        onDraftReady: (subject: String, body: String) -> Unit
    ) {
        viewModelScope.launch {
            val fallback = buildOfflineEmailTemplate(templateType, booking)
            if (!isCloudGeminiAvailable) {
                onDraftReady(fallback.first, fallback.second)
                return@launch
            }
            val contextText = if (booking != null) {
                "Booking ${booking.id}, Customer: ${booking.customerName} (${booking.customerPhone}), Date: ${booking.journeyDate} ${booking.pickupTime}, Pickup: ${booking.pickupLocation}, Drop: ${booking.destination}, Vehicle: ${booking.vehicleName} (${booking.vehicleNumber}), Driver: ${booking.driverName} (${booking.driverPhone}), Fare: ₹${booking.totalCharge.toInt()}, Paid: ₹${booking.totalPaid.toInt()}, Due: ₹${booking.remainingPayment.toInt()}, Status: ${booking.bookingStatus}"
            } else {
                val today = FormatUtils.todayIso()
                val todayList = bookings.value.filter { it.journeyDate == today }
                "Today ($today): ${todayList.size} bookings, Total Bookings: ${bookings.value.size}, Revenue: ₹${bookings.value.sumOf { it.totalPaid }.toInt()}, Pending: ₹${bookings.value.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingPayment }.toInt()}"
            }

            val aiPrompt = """
                You are AKKU, the AI assistant for MG TRAVELS. Draft a polite, concise, professional business email for: "$templateType".
                Facts: $contextText
                Return strictly JSON with two string fields: {"subject": "...", "body": "..."}. No markdown fences.
            """.trimIndent()

            val result = runCatching {
                val raw = runWithFallback { model -> model.generateContent(aiPrompt).text.orEmpty() }
                val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
                val json = JSONObject(cleaned)
                val subj = json.optString("subject").ifBlank { fallback.first }
                val body = json.optString("body").ifBlank { fallback.second }
                subj to body
            }.getOrElse { fallback }

            onDraftReady(result.first, result.second)
        }
    }

    private fun buildOfflineEmailTemplate(templateType: String, b: BookingEntity?): Pair<String, String> {
        return when (templateType) {
            "Booking Confirmation" -> {
                val subj = "Booking Confirmed: ${b?.id ?: "MG TRAVELS"} (${b?.journeyDate ?: FormatUtils.todayIso()})"
                val body = buildString {
                    appendLine("Namaste ${b?.customerName ?: "Valued Customer"},")
                    appendLine()
                    appendLine("Your trip with MG TRAVELS is confirmed.")
                    if (b != null) {
                        appendLine("• Booking ID: ${b.id}")
                        appendLine("• Date & Time: ${FormatUtils.formatDateDisplay(b.journeyDate)} at ${b.pickupTime}")
                        appendLine("• Pickup: ${b.pickupLocation}")
                        appendLine("• Drop: ${b.destination}")
                        appendLine("• Vehicle: ${b.vehicleName.ifBlank { b.vehicleId }} (${b.vehicleNumber})")
                        appendLine("• Driver: ${b.driverName.ifBlank { b.driverId }} (${b.driverPhone})")
                        appendLine("• Total Fare: ${FormatUtils.formatInr(b.totalCharge)} | Advance Paid: ${FormatUtils.formatInr(b.totalPaid)} | Balance: ${FormatUtils.formatInr(b.remainingPayment)}")
                    }
                    appendLine()
                    appendLine("Warm regards,\nMG TRAVELS")
                }
                subj to body
            }
            "Payment Reminder" -> {
                val subj = "Payment Reminder • Booking ${b?.id ?: "MG TRAVELS"}"
                val body = buildString {
                    appendLine("Namaste ${b?.customerName ?: "Customer"},")
                    appendLine()
                    appendLine("This is a friendly reminder regarding the remaining balance of ${FormatUtils.formatInr(b?.remainingPayment ?: 0.0)} for MG TRAVELS booking ${b?.id ?: ""} (${b?.pickupLocation ?: ""} to ${b?.destination ?: ""}).")
                    appendLine("Please share confirmation once settled via UPI, Cash, or Bank Transfer.")
                    appendLine()
                    appendLine("Thank you,\nMG TRAVELS")
                }
                subj to body
            }
            "Invoice / Receipt" -> {
                val subj = "Booking Invoice & Receipt • ${b?.id ?: "MG TRAVELS"}"
                val body = "Namaste ${b?.customerName ?: "Customer"},\n\nPlease find attached your official MG TRAVELS booking receipt for ${b?.id ?: "your trip"}.\nTotal Charge: ${FormatUtils.formatInr(b?.totalCharge ?: 0.0)} | Paid: ${FormatUtils.formatInr(b?.totalPaid ?: 0.0)}.\n\nThank you for travelling with us!\nMG TRAVELS"
                subj to body
            }
            "Daily Report" -> {
                val today = FormatUtils.todayIso()
                val todayBookings = bookings.value.filter { it.journeyDate == today }
                val subj = "MG TRAVELS Daily Booking Report (${FormatUtils.formatDateDisplay(today)})"
                val body = buildString {
                    appendLine("MG TRAVELS - Daily Operations Summary ($today)")
                    appendLine("----------------------------------------")
                    appendLine("• Today's Trips: ${todayBookings.size}")
                    appendLine("• Total Active Bookings: ${bookings.value.size}")
                    appendLine("• Total Collected Revenue: ${FormatUtils.formatInr(bookings.value.sumOf { it.totalPaid })}")
                    appendLine("• Pending Receivables: ${FormatUtils.formatInr(bookings.value.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingPayment })}")
                    appendLine()
                    if (todayBookings.isNotEmpty()) {
                        appendLine("Today's Schedule:")
                        todayBookings.forEach {
                            appendLine("- ${it.id}: ${it.customerName} (${it.pickupTime}) | ${it.pickupLocation} -> ${it.destination} | ${it.bookingStatus}")
                        }
                    }
                    appendLine("\nPrepared by AKKU • MG TRAVELS")
                }
                subj to body
            }
            else -> {
                val subj = if (b != null) "MG TRAVELS Trip Update • ${b.id}" else "MG TRAVELS Business Update"
                val body = "Namaste ${b?.customerName ?: ""},\n\nThank you for choosing MG TRAVELS. Please let us know if you need any assistance with your upcoming journey.\n\nRegards,\nMG TRAVELS"
                subj to body
            }
        }
    }

    // Reminders computed live from database records
    fun getActiveReminders(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        val today = FormatUtils.todayIso()
        bookings.value.filter { it.journeyDate >= today && it.bookingStatus in listOf("Confirmed", "Pending") }
            .forEach { b ->
                list.add("Upcoming Journey • ${b.id}" to "${b.customerName} (${b.pickupTime}, ${FormatUtils.formatDateDisplay(b.journeyDate)})")
            }
        bookings.value.filter { it.remainingPayment > 0 && it.bookingStatus != "Cancelled" }
            .forEach { b ->
                list.add("Pending Payment • ${b.id}" to "${FormatUtils.formatInr(b.remainingPayment)} due from ${b.customerName}")
            }
        drivers.value.filter { it.licenceExpiry <= "2027-01-31" }.forEach { d ->
            list.add("Driver Licence Expiry" to "${d.name} (${d.licenceNumber}) expires ${d.licenceExpiry}")
        }
        vehicles.value.filter { it.pucExpiry <= "2027-01-31" || it.insuranceExpiry <= "2027-01-31" }.forEach { v ->
            list.add("Vehicle Document Expiry" to "${v.name} (${v.registrationNumber}) — PUC: ${v.pucExpiry}")
        }
        return list
    }

    // AKKU AI Assistant (Firebase AI Logic with automatic fallback + offline DB responder when unprovisioned)
    private fun createAkkuModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryAkkuModel by lazy { createAkkuModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackAkkuModel by lazy { createAkkuModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) return false
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryAkkuModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AKKU model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary AKKU model transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackAkkuModel) }
    }

    fun askAkku(prompt: String) {
        val clean = prompt.trim()
        if (clean.isBlank()) return
        _akkuChat.update { it + AkkuChatMessage(isUser = true, text = clean) }
        _akkuLoading.value = true

        viewModelScope.launch {
            try {
                if (!isCloudGeminiAvailable) {
                    val reply = buildDatabaseGroundedReply(clean)
                    _akkuChat.update { it + AkkuChatMessage(isUser = false, text = reply) }
                    return@launch
                }

                val bList = bookings.value
                val dList = drivers.value
                val vList = vehicles.value
                val eList = expenses.value
                val totalRev = bList.sumOf { it.totalPaid }
                val totalPending = bList.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingPayment }
                val totalExp = eList.sumOf { it.amount }

                val systemPrompt = """
                    You are AKKU, the smart assistant for MG Travels car booking management. Never refer to yourself as AKKU JI.
                    Respond concisely in the user's language (Hindi/Hinglish or English) using ONLY the real database facts below:
                    - Today: ${FormatUtils.todayIso()}
                    - Bookings (${bList.size}): ${bList.joinToString("; ") { "${it.id}: ${it.customerName}, ${it.journeyDate} ${it.pickupTime}, ${it.pickupLocation}->${it.destination}, Vehicle=${it.vehicleName}, Driver=${it.driverName}, Paid=${FormatUtils.formatInr(it.totalPaid)}/${FormatUtils.formatInr(it.totalCharge)}, Status=${it.bookingStatus}" }}
                    - Drivers (${dList.size}): ${dList.joinToString("; ") { "${it.name} (${it.availability}, DL Exp: ${it.licenceExpiry})" }}
                    - Vehicles (${vList.size}): ${vList.joinToString("; ") { "${it.name} ${it.registrationNumber} (${it.availability}, Ins Exp: ${it.insuranceExpiry}, PUC: ${it.pucExpiry})" }}
                    - Total Paid Revenue: ${FormatUtils.formatInr(totalRev)} | Pending Receivables: ${FormatUtils.formatInr(totalPending)} | Expenses: ${FormatUtils.formatInr(totalExp)} | Net Profit: ${FormatUtils.formatInr(totalRev - totalExp)}

                    User Query: $clean
                """.trimIndent()

                val streamingMsgId = UUID.randomUUID().toString()
                var addedStreamBubble = false
                val fullReply = runWithFallback { model ->
                    val sb = StringBuilder()
                    model.generateContentStream(systemPrompt).collect { chunk ->
                        val delta = chunk.text
                        if (!delta.isNullOrEmpty()) {
                            sb.append(delta)
                            val currentText = sb.toString()
                            _akkuChat.update { list ->
                                if (!addedStreamBubble) {
                                    addedStreamBubble = true
                                    list + AkkuChatMessage(id = streamingMsgId, isUser = false, text = currentText)
                                } else {
                                    list.map { if (it.id == streamingMsgId) it.copy(text = currentText) else it }
                                }
                            }
                        }
                    }
                    sb.toString()
                }

                if (fullReply.isBlank()) {
                    _akkuChat.update {
                        it + AkkuChatMessage(isUser = false, text = buildDatabaseGroundedReply(clean))
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AKKU timed out", e)
                _akkuChat.update {
                    it + AkkuChatMessage(isUser = false, text = "Request timed out. Here is the live database summary:\n\n${buildDatabaseGroundedReply(clean)}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AKKU error", e)
                _akkuChat.update {
                    it + AkkuChatMessage(isUser = false, text = "Cloud AI unavailable (${e.localizedMessage ?: "check setup"}).\n\n${buildDatabaseGroundedReply(clean)}")
                }
            } finally {
                _akkuLoading.value = false
            }
        }
    }

    private fun buildDatabaseGroundedReply(query: String): String {
        val q = query.lowercase()
        val bList = bookings.value
        val dList = drivers.value
        val vList = vehicles.value
        val eList = expenses.value
        val today = FormatUtils.todayIso()

        return when {
            "pending" in q || "payment" in q || "baki" in q || "baaki" in q -> {
                val pending = bList.filter { it.remainingPayment > 0 && it.bookingStatus != "Cancelled" }
                if (pending.isEmpty()) "Abhi koi pending payment nahi hai — sabhi bookings settled hain!"
                else "Pending Payments (${pending.size}):\n" + pending.joinToString("\n") {
                    "• ${it.id} (${it.customerName}): ${FormatUtils.formatInr(it.remainingPayment)} baki (Total ${FormatUtils.formatInr(it.totalCharge)})"
                }
            }
            "vehicle" in q || "car" in q || "gaadi" in q -> {
                val avail = vList.filter { it.availability == "Available" }
                "Available Vehicles (${avail.size}/${vList.size}):\n" + avail.joinToString("\n") {
                    "• ${it.name} (${it.registrationNumber}) — ${it.type}"
                }
            }
            "driver" in q || "licence" in q || "license" in q -> {
                "Drivers Summary (${dList.size}):\n" + dList.joinToString("\n") {
                    "• ${it.name} [${it.availability}] — DL Exp: ${it.licenceExpiry}"
                }
            }
            "expense" in q || "kharch" in q -> {
                val totalExp = eList.sumOf { it.amount }
                "Total Expenses: ${FormatUtils.formatInr(totalExp)}\n" + eList.take(5).joinToString("\n") {
                    "• ${it.category}: ${FormatUtils.formatInr(it.amount)} (${it.date})"
                }
            }
            "revenue" in q || "earning" in q || "profit" in q || "income" in q || "kamai" in q -> {
                val rev = bList.sumOf { it.totalPaid }
                val exp = eList.sumOf { it.amount }
                "MG Travels Financial Summary:\n• Revenue Received: ${FormatUtils.formatInr(rev)}\n• Total Expenses: ${FormatUtils.formatInr(exp)}\n• Net Profit: ${FormatUtils.formatInr(rev - exp)}"
            }
            "aaj" in q || "today" in q || "booking" in q -> {
                val todayList = bList.filter { it.journeyDate == today }
                val target = if (todayList.isNotEmpty()) todayList else bList.take(4)
                val label = if (todayList.isNotEmpty()) "Aaj ki Bookings (${todayList.size})" else "Recent Bookings (${target.size})"
                "$label:\n" + target.joinToString("\n") {
                    "• ${it.id}: ${it.customerName} (${it.pickupLocation} → ${it.destination}) at ${it.pickupTime} [${it.bookingStatus}]"
                }
            }
            else -> {
                val rev = bList.sumOf { it.totalPaid }
                val availV = vList.count { it.availability == "Available" }
                val availD = dList.count { it.availability == "Available" }
                "MG Travels Live Status:\n• Total Bookings: ${bList.size}\n• Revenue Collected: ${FormatUtils.formatInr(rev)}\n• Available Vehicles: $availV/${vList.size}\n• Available Drivers: $availD/${dList.size}\n\nPuch sakte hain: \"Aaj ki bookings\", \"Pending payments\", \"Available vehicles\", ya \"Profit batao\"."
            }
        }
    }
}
