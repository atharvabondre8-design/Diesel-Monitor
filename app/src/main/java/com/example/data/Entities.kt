package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "buses")
data class Bus(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val busNumber: String,
    val registrationNumber: String,
    val route: String,
    val driverName: String,
    val driverMobile: String,
    val capacity: Int,
    val isActive: Boolean = true
)

@Entity(tableName = "users")
data class User(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userName: String,
    val mobileNumber: String,
    val email: String,
    val role: String, // "Admin" or "Operator"
    val passwordHash: String,
    val isActive: Boolean = true,
    val schoolId: String? = null,
    val ownerId: String? = null,
    val employeeId: String? = null
)

@Entity(tableName = "diesel_entries")
data class DieselEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryDate: String, // YYYY-MM-DD
    val entryTime: String, // HH:MM
    val timestamp: Long, // epoch millis
    val busNumber: String,
    val driverName: String,
    val dieselFilled: Double, // Litres
    val amountPaid: Double,
    val dieselRate: Double,
    val odometerReading: Double,
    val petrolPumpName: String,
    val billNumber: String,
    val remarks: String,
    val createdBy: String,
    val gpsLocation: String? = null,
    val isSoftDeleted: Boolean = false,
    val isLocked: Boolean = false
)

@Entity(tableName = "audit_logs")
data class AuditLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: Long,
    val editedBy: String,
    val timestamp: Long, // epoch millis
    val device: String,
    val previousValues: String,
    val newValues: String,
    val reason: String
)
