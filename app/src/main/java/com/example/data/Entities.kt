package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "accounts")
data class AccountEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val username: String,
    val passwordHash: String,
    val fullName: String,
    val email: String,
    val phone: String,
    val recoveryPin: String = "1234",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "drivers")
data class DriverEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phone: String,
    val licenceNumber: String,
    val licenceExpiry: String,
    val address: String,
    val availability: String = "Available", // Available, Busy, On Leave
    val notes: String = ""
)

@Entity(tableName = "vehicles")
data class VehicleEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val registrationNumber: String,
    val type: String, // SUV, Sedan, Hatchback, Luxury, Tempo Traveller
    val insuranceExpiry: String,
    val permitExpiry: String,
    val fitnessExpiry: String,
    val pucExpiry: String,
    val availability: String = "Available", // Available, On Trip, Maintenance
    val notes: String = ""
)

@Entity(tableName = "bookings")
data class BookingEntity(
    @PrimaryKey val id: String = "BK-" + (1050..9999).random(),
    val customerName: String,
    val customerPhone: String,
    val customerAddress: String,
    val journeyDate: String, // YYYY-MM-DD
    val pickupTime: String, // HH:MM AM/PM
    val pickupLocation: String,
    val destination: String,
    val vehicleId: String,
    val vehicleName: String = "",
    val vehicleNumber: String = "",
    val driverId: String,
    val driverName: String = "",
    val driverPhone: String = "",
    val journeyType: String, // One Way, Round Trip, Local
    val distance: Double,
    val totalCharge: Double,
    val advancePayment: Double,
    val totalPaid: Double,
    val remainingPayment: Double,
    val paymentStatus: String, // Paid, Partial, Pending
    val bookingStatus: String, // Pending, Confirmed, In Progress, Completed, Cancelled
    val paymentMethod: String, // Cash, UPI, Bank Transfer, Other
    val notes: String = "",
    val pickupLat: Double? = null,
    val pickupLng: Double? = null,
    val dropLat: Double? = null,
    val dropLng: Double? = null,
    val estimatedDurationMinutes: Int = 0,
    val locationSelectedAt: Long = 0L,
    val googleCalendarEventId: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "booking_payments")
data class PaymentEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val bookingId: String,
    val amount: Double,
    val paymentMethod: String,
    val paymentDate: String,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "booking_status_history")
data class BookingStatusHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val bookingId: String,
    val oldStatus: String,
    val newStatus: String,
    val changedAt: Long = System.currentTimeMillis(),
    val note: String = ""
)

@Entity(tableName = "expenses")
data class ExpenseEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val category: String, // Fuel, Maintenance, Driver Payment, Toll, Parking, Repair, Other
    val amount: Double,
    val date: String,
    val vehicleId: String = "",
    val description: String,
    val paymentMethod: String = "Cash"
)

@Entity(tableName = "backup_history")
data class BackupHistoryEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val fileName: String,
    val sizeBytes: Long,
    val checksumSha256: String,
    val recordCount: Int,
    val status: String = "Completed",
    val driveFileId: String = "",
    val tier: String = "Daily" // Daily, Weekly, Monthly
)

@Entity(tableName = "devices")
data class DeviceEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val deviceName: String,
    val platform: String = "Android",
    val lastActiveAt: Long = System.currentTimeMillis(),
    val isCurrent: Boolean = true
)

@Entity(tableName = "sync_queue")
data class SyncQueueEntity(
    @PrimaryKey val dedupKey: String, // e.g. EXCEL_2026-12-09, CAL_BK-1047, BACKUP_Daily
    val service: String, // DRIVE, GMAIL, CALENDAR
    val operation: String, // UPLOAD_EXCEL, BACKUP, UPSERT_EVENT, CANCEL_EVENT
    val targetId: String, // date YYYY-MM-DD, bookingId, or tier
    val payloadJson: String = "",
    val status: String = "PENDING", // PENDING, IN_PROGRESS, FAILED, AUTH_EXPIRED
    val retryCount: Int = 0,
    val lastError: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "sync_logs")
data class SyncLogEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val service: String, // Drive, Gmail, Calendar
    val action: String,
    val status: String, // Success, Failed, Queued, Auth Expired
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)
