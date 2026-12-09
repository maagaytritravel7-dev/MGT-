package com.example.data

import kotlinx.coroutines.flow.Flow

class Repository(private val db: AppDatabase) {
    val allDrivers: Flow<List<DriverEntity>> = db.driverDao().getAllDrivers()
    val allVehicles: Flow<List<VehicleEntity>> = db.vehicleDao().getAllVehicles()
    val allBookings: Flow<List<BookingEntity>> = db.bookingDao().getAllBookings()
    val allPayments: Flow<List<PaymentEntity>> = db.paymentDao().getAllPayments()
    val allStatusHistory: Flow<List<BookingStatusHistoryEntity>> = db.statusHistoryDao().getAllHistory()
    val allExpenses: Flow<List<ExpenseEntity>> = db.expenseDao().getAllExpenses()
    val allBackups: Flow<List<BackupHistoryEntity>> = db.backupHistoryDao().getAllBackups()
    val allDevices: Flow<List<DeviceEntity>> = db.deviceDao().getAllDevices()
    val pendingSyncQueue: Flow<List<SyncQueueEntity>> = db.syncQueueDao().observePendingQueue()
    val recentSyncLogs: Flow<List<SyncLogEntity>> = db.syncLogDao().observeRecentLogs()
    val accountCount: Flow<Int> = db.userDao().getAccountCount()

    suspend fun getAccount(username: String) = db.userDao().getAccountByUsername(username)
    suspend fun registerAccount(account: AccountEntity) = db.userDao().insertAccount(account)
    suspend fun updateAccount(account: AccountEntity) = db.userDao().updateAccount(account)

    suspend fun insertDriver(driver: DriverEntity) = db.driverDao().insertDriver(driver)
    suspend fun updateDriver(driver: DriverEntity) = db.driverDao().updateDriver(driver)
    suspend fun deleteDriver(id: String) = db.driverDao().deleteDriver(id)

    suspend fun insertVehicle(vehicle: VehicleEntity) = db.vehicleDao().insertVehicle(vehicle)
    suspend fun updateVehicle(vehicle: VehicleEntity) = db.vehicleDao().updateVehicle(vehicle)
    suspend fun deleteVehicle(id: String) = db.vehicleDao().deleteVehicle(id)

    suspend fun insertBooking(booking: BookingEntity) = db.bookingDao().insertBooking(booking)
    suspend fun updateBooking(booking: BookingEntity) = db.bookingDao().updateBooking(booking)
    suspend fun deleteBooking(id: String) = db.bookingDao().deleteBooking(id)

    suspend fun insertPayment(payment: PaymentEntity) = db.paymentDao().insertPayment(payment)
    suspend fun insertStatusHistory(entry: BookingStatusHistoryEntity) = db.statusHistoryDao().insertHistory(entry)

    suspend fun insertExpense(expense: ExpenseEntity) = db.expenseDao().insertExpense(expense)
    suspend fun deleteExpense(id: String) = db.expenseDao().deleteExpense(id)

    suspend fun insertBackup(backup: BackupHistoryEntity) = db.backupHistoryDao().insertBackup(backup)

    suspend fun insertDevice(device: DeviceEntity) = db.deviceDao().insertDevice(device)
    suspend fun deleteDevice(id: String) = db.deviceDao().deleteDevice(id)

    suspend fun enqueueSyncTask(task: SyncQueueEntity) = db.syncQueueDao().upsertTask(task)
    suspend fun getPendingSyncTasks(): List<SyncQueueEntity> = db.syncQueueDao().getAllPending()
    suspend fun removeSyncTask(dedupKey: String) = db.syncQueueDao().deleteTask(dedupKey)
    suspend fun insertSyncLog(log: SyncLogEntity) = db.syncLogDao().insertLog(log)
    suspend fun clearSyncLogs() = db.syncLogDao().clearLogs()
}
