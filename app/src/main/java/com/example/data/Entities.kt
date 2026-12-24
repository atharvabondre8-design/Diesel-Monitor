package com.example.data

import androidx.annotation.Keep
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

object CompanyDefaults {
    const val DEFAULT_COMPANY_CODE = "default"
    const val DEFAULT_COMPANY_NAME = "Default Company"
}

@Keep
@IgnoreExtraProperties
data class Company(
    @DocumentId val id: String = "",
    val companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE,
    val name: String = "",
    val ownerUid: String = "",
    val schoolId: String = "",
    @get:PropertyName("isActive")
    @PropertyName("isActive")
    val isActive: Boolean = false,
    val createdAt: Long = 0L
)

data class CompanyRegistrationResult(
    val company: Company,
    val owner: User
)

@Keep
@IgnoreExtraProperties
data class Bus(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val companyCode: String? = null,
    val busNumber: String = "",
    val registrationNumber: String = "",
    val route: String = "",
    val driverName: String = "",
    val driverMobile: String = "",
    val capacity: Int = 40,
    @get:PropertyName("isActive")
    @PropertyName("isActive")
    val isActive: Boolean = true
) {
    val effectiveCompanyCode: String
        get() = AuthUtils.effectiveCompanyCode(companyCode)
}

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
    val companyCode: String? = null,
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
    val effectiveCompanyCode: String
        get() = AuthUtils.effectiveCompanyCode(companyCode)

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
data class CustomFuelType(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val companyCode: String? = null,
    val name: String = "",
    val unit: String = FuelTypeCatalog.UNIT_LITRES,
    val createdByUid: String = "",
    val createdAt: Long = 0L
) {
    val effectiveCompanyCode: String
        get() = AuthUtils.effectiveCompanyCode(companyCode)
}

data class FuelTypeOption(
    val name: String,
    val unit: String,
    val isCustom: Boolean = false,
    val customId: String = ""
)

object FuelTypeCatalog {
    const val DEFAULT_FUEL_TYPE = "Diesel"
    const val UNIT_LITRES = "L"
    const val UNIT_KG = "kg"
    const val UNIT_KWH = "kWh"
    const val UNIT_UNITS = "units"

    val AVAILABLE_UNITS = listOf(UNIT_LITRES, UNIT_KG, UNIT_KWH, UNIT_UNITS)

    val BUILT_IN: List<FuelTypeOption> = listOf(
        FuelTypeOption(name = "Diesel", unit = UNIT_LITRES),
        FuelTypeOption(name = "Petrol", unit = UNIT_LITRES),
        FuelTypeOption(name = "CNG", unit = UNIT_KG),
        FuelTypeOption(name = "LPG", unit = UNIT_KG),
        FuelTypeOption(name = "Electric (kWh)", unit = UNIT_KWH),
        FuelTypeOption(name = "Other", unit = UNIT_UNITS)
    )

    fun normalizeFuelType(raw: String?): String {
        return raw?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_FUEL_TYPE
    }

    fun allOptions(customTypes: List<CustomFuelType>): List<FuelTypeOption> {
        val builtInNames = BUILT_IN.map { it.name.lowercase() }.toSet()
        val customs = customTypes
            .filter { it.name.isNotBlank() && it.name.trim().lowercase() !in builtInNames }
            .sortedBy { it.name.lowercase() }
            .map {
                FuelTypeOption(
                    name = it.name.trim(),
                    unit = normalizeUnit(it.unit),
                    isCustom = true,
                    customId = it.id
                )
            }
        return BUILT_IN + customs
    }

    fun normalizeUnit(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        return AVAILABLE_UNITS.firstOrNull { it.equals(trimmed, ignoreCase = true) }
            ?: trimmed.ifEmpty { UNIT_UNITS }
    }

    fun unitFor(
        fuelType: String?,
        customTypes: List<CustomFuelType> = emptyList(),
        explicitUnit: String? = null
    ): String {
        explicitUnit?.trim()?.takeIf { it.isNotEmpty() }?.let { return normalizeUnit(it) }
        val normalized = normalizeFuelType(fuelType)
        BUILT_IN.firstOrNull { it.name.equals(normalized, ignoreCase = true) }?.let { return it.unit }
        customTypes.firstOrNull { it.name.equals(normalized, ignoreCase = true) }?.let { return normalizeUnit(it.unit) }
        return if (normalized.equals(DEFAULT_FUEL_TYPE, ignoreCase = true)) UNIT_LITRES else UNIT_UNITS
    }

    fun unitLabel(unit: String): String = when {
        unit.equals(UNIT_LITRES, ignoreCase = true) -> "Litres"
        unit.equals(UNIT_KG, ignoreCase = true) -> "kg"
        unit.equals(UNIT_KWH, ignoreCase = true) -> "kWh"
        unit.equals(UNIT_UNITS, ignoreCase = true) -> "units"
        else -> unit
    }

    fun efficiencyLabel(unit: String): String = when {
        unit.equals(UNIT_LITRES, ignoreCase = true) -> "KM/L"
        unit.equals(UNIT_KG, ignoreCase = true) -> "KM/kg"
        unit.equals(UNIT_KWH, ignoreCase = true) -> "KM/kWh"
        unit.equals(UNIT_UNITS, ignoreCase = true) -> "KM/unit"
        else -> "KM/$unit"
    }

    fun isLiquidFuel(unit: String): Boolean = unit.equals(UNIT_LITRES, ignoreCase = true)

    fun isBuiltIn(name: String): Boolean = BUILT_IN.any { it.name.equals(name.trim(), ignoreCase = true) }
}

@Keep
@IgnoreExtraProperties
data class DieselEntry(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val companyCode: String? = null,
    val entryDate: String = "", // YYYY-MM-DD
    val entryTime: String = "", // HH:MM
    val timestamp: Long = 0L, // epoch millis
    val busNumber: String = "",
    val driverName: String = "",
    val dieselFilled: Double = 0.0, // Quantity in fuel's unit (Litres, kg, kWh, units)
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
    val isLocked: Boolean = false,
    val fuelType: String = FuelTypeCatalog.DEFAULT_FUEL_TYPE,
    val fuelUnit: String? = null
) {
    val effectiveCompanyCode: String
        get() = AuthUtils.effectiveCompanyCode(companyCode)

    val effectiveFuelType: String
        get() = FuelTypeCatalog.normalizeFuelType(fuelType)

    fun effectiveUnit(customTypes: List<CustomFuelType> = emptyList()): String {
        return FuelTypeCatalog.unitFor(fuelType, customTypes, fuelUnit)
    }
}

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val schoolId: String = "",
    val companyCode: String? = null,
    val entryId: String = "",
    val editedBy: String = "",
    val editedByUid: String = "",
    val timestamp: Long = 0L, // epoch millis
    val device: String = "",
    val previousValues: String = "",
    val newValues: String = "",
    val reason: String = ""
) {
    val effectiveCompanyCode: String
        get() = AuthUtils.effectiveCompanyCode(companyCode)
}

sealed class SetupStatus {
    object Checking : SetupStatus()
    object SetupRequired : SetupStatus()
    object Ready : SetupStatus()
    data class Error(val message: String) : SetupStatus()
}
