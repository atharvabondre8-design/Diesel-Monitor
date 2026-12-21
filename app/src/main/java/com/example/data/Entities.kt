package com.example.data

import androidx.annotation.Keep
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

@Keep
@IgnoreExtraProperties
data class Bus(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val busNumber: String = "",
    val registrationNumber: String = "",
    val route: String = "",
    val driverName: String = "",
    val driverMobile: String = "",
    val capacity: Int = 40,
    @get:PropertyName("isActive")
    @PropertyName("isActive")
    val isActive: Boolean = true
)

@Keep
@IgnoreExtraProperties
data class User(
    @DocumentId val id: String = "",
    val userName: String = "",
    val mobileNumber: String = "",
    val loginId: String = "",
    val email: String = "",
    val role: String = ROLE_OPERATOR,
    @get:PropertyName("isActive")
    @PropertyName("isActive")
    val isActive: Boolean = true,
    val schoolId: String = "",
    val ownerId: String? = null,
    val employeeId: String? = null,
    val createdAt: Long = 0L,
    val recoveryEmail: String? = null,
    val recoveryEmailPending: String? = null,
    @get:PropertyName("recoveryEmailVerified")
    @PropertyName("recoveryEmailVerified")
    val recoveryEmailVerified: Boolean = false,
    @get:PropertyName("mustChangePassword")
    @PropertyName("mustChangePassword")
    val mustChangePassword: Boolean = false,
    val previousAccountUid: String? = null,
    val replacedByUid: String? = null,
    val deactivatedAt: Long? = null
) {
    companion object {
        const val ROLE_OWNER = "Owner"
        const val ROLE_OPERATOR = "Operator"
    }
}

/** In-memory result only — temporaryPassword is never persisted to Firestore or disk. */
data class OperatorResetResult(
    val newOperator: User,
    val temporaryPassword: String
)

@Keep
@IgnoreExtraProperties
data class DieselEntry(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val entryDate: String = "", // YYYY-MM-DD
    val entryTime: String = "", // HH:MM
    val timestamp: Long = 0L, // epoch millis
    val busNumber: String = "",
    val driverName: String = "",
    val dieselFilled: Double = 0.0, // Litres
    val amountPaid: Double = 0.0,
    val dieselRate: Double = 0.0,
    val odometerReading: Double = 0.0,
    val petrolPumpName: String = "",
    val billNumber: String = "",
    val remarks: String = "",
    val createdBy: String = "", // Login ID of creator
    val createdByUid: String = "", // Firebase Auth UID of creator
    val gpsLocation: String? = null,
    @get:PropertyName("isSoftDeleted")
    @PropertyName("isSoftDeleted")
    val isSoftDeleted: Boolean = false,
    @get:PropertyName("isLocked")
    @PropertyName("isLocked")
    val isLocked: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val entryId: String = "",
    val editedBy: String = "",
    val editedByUid: String = "",
    val timestamp: Long = 0L, // epoch millis
    val device: String = "",
    val previousValues: String = "",
    val newValues: String = "",
    val reason: String = ""
)

sealed class SetupStatus {
    object Checking : SetupStatus()
    object SetupRequired : SetupStatus()
    object Ready : SetupStatus()
    data class Error(val message: String) : SetupStatus()
}
