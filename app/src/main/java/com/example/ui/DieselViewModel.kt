package com.example.ui

import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

data class SystemNotification(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val message: String,
    val date: String,
    val type: String // "info", "warning", "error", "success"
)

class DieselViewModel(private val repository: AppRepository) : ViewModel() {

    // Authentication State
    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    // Master Data Flows
    val buses: StateFlow<List<Bus>> = repository.allBuses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeBuses: StateFlow<List<Bus>> = repository.activeBuses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val users: StateFlow<List<User>> = repository.allUsers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val entries: StateFlow<List<DieselEntry>> = repository.allEntries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val auditLogs: StateFlow<List<AuditLog>> = repository.allAuditLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // UI state notifications
    private val _notifications = MutableStateFlow<List<SystemNotification>>(emptyList())
    val notifications: StateFlow<List<SystemNotification>> = _notifications.asStateFlow()

    init {
        // Automatically check for anomalies / generate warnings reactive to entries
        viewModelScope.launch {
            combine(entries, auditLogs) { entriesList, logsList ->
                generateNotifications(entriesList, logsList)
            }.collect { generated ->
                _notifications.value = generated
            }
        }
    }

    // --- Authentication ---
    fun login(email: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            val user = repository.getUserByEmail(email.trim())
            if (user != null && user.isActive && user.passwordHash == password) {
                _currentUser.value = user
                _authError.value = null
                onSuccess()
            } else if (user != null && !user.isActive) {
                _authError.value = "User is inactive. Please contact administrator."
            } else {
                _authError.value = "Invalid email or password."
            }
        }
    }

    fun logout() {
        _currentUser.value = null
    }

    fun clearAuthError() {
        _authError.value = null
    }

    // --- Bus Master Operations ---
    fun addBus(bus: Bus) {
        viewModelScope.launch {
            repository.insertBus(bus)
        }
    }

    fun updateBus(bus: Bus) {
        viewModelScope.launch {
            repository.updateBus(bus)
        }
    }

    fun deleteBus(bus: Bus) {
        viewModelScope.launch {
            repository.deleteBus(bus)
        }
    }

    // --- User Master Operations ---
    fun addUser(user: User) {
        viewModelScope.launch {
            repository.insertUser(user)
        }
    }

    fun registerOwner(user: User, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            val existing = repository.getUserByEmail(user.email.trim())
            if (existing != null) {
                onError("Email already registered. Please login or use a different email.")
            } else {
                val schoolId = "SCH-" + java.util.UUID.randomUUID().toString().substring(0, 6).uppercase()
                val ownerId = "OWN-" + java.util.UUID.randomUUID().toString().substring(0, 6).uppercase()
                val updatedUser = user.copy(
                    schoolId = schoolId,
                    ownerId = ownerId
                )
                repository.insertUser(updatedUser)
                _currentUser.value = updatedUser
                _authError.value = null
                onSuccess()
            }
        }
    }

    fun updateUser(user: User) {
        viewModelScope.launch {
            repository.updateUser(user)
        }
    }

    fun deleteUser(user: User) {
        viewModelScope.launch {
            repository.deleteUser(user)
        }
    }

    // --- Diesel Entry Operations ---
    suspend fun addDieselEntry(
        entryDate: String,
        entryTime: String,
        busNumber: String,
        driverName: String,
        dieselFilled: Double,
        amountPaid: Double,
        dieselRate: Double,
        odometerReading: Double,
        petrolPumpName: String,
        billNumber: String,
        remarks: String,
        gpsLocation: String? = null
    ): String? {
        val creator = _currentUser.value?.email ?: "operator@school.com"

        // Basic validation
        if (dieselFilled <= 0) return "Diesel quantity must be positive."
        if (amountPaid <= 0) return "Amount paid must be positive."
        if (dieselRate <= 0) return "Diesel rate must be positive."
        if (odometerReading <= 0) return "Odometer reading must be positive."
        if (billNumber.isBlank()) return "Bill number is required."

        // Check duplicate bill number
        val billExists = repository.existsBillNumber(billNumber.trim())
        if (billExists) {
            return "Warning: Bill number already exists! Please verify and enter a unique bill number."
        }

        // Check duplicate entry (same bus, same date, same odometer)
        val duplicateExists = repository.existsDuplicateEntry(busNumber, entryDate, odometerReading)
        if (duplicateExists) {
            return "Duplicate Entry Error: This bus already has an entry on this date with the same odometer reading."
        }

        // Check odometer reading is not less than previous reading for same bus
        val previous = repository.getPreviousEntryForBus(busNumber, odometerReading)
        if (previous != null && odometerReading < previous.odometerReading) {
            return "Data Integrity Error: Odometer reading ($odometerReading KM) cannot be less than previous reading (${previous.odometerReading} KM)."
        }

        val entry = DieselEntry(
            entryDate = entryDate,
            entryTime = entryTime,
            timestamp = System.currentTimeMillis(),
            busNumber = busNumber,
            driverName = driverName,
            dieselFilled = dieselFilled,
            amountPaid = amountPaid,
            dieselRate = dieselRate,
            odometerReading = odometerReading,
            petrolPumpName = petrolPumpName,
            billNumber = billNumber,
            remarks = remarks,
            createdBy = creator,
            gpsLocation = gpsLocation
        )

        repository.insertEntry(entry)
        return null
    }

    suspend fun updateDieselEntry(
        original: DieselEntry,
        updated: DieselEntry,
        reason: String
    ): String? {
        val editor = _currentUser.value?.userName ?: "Admin"

        if (updated.dieselFilled <= 0) return "Diesel quantity must be positive."
        if (updated.amountPaid <= 0) return "Amount paid must be positive."
        if (updated.odometerReading <= 0) return "Odometer reading must be positive."
        if (reason.isBlank()) return "Reason for edit is required."

        // Check odometer
        val previous = repository.getPreviousEntryForBus(updated.busNumber, updated.odometerReading)
        if (previous != null && previous.id != original.id && updated.odometerReading < previous.odometerReading) {
            return "Data Integrity Error: Odometer reading cannot be less than previous reading (${previous.odometerReading} KM)."
        }

        // Create audit trail
        val prevSummary = "Odo: ${original.odometerReading} KM, Diesel: ${original.dieselFilled} L, Rate: ${original.dieselRate}, Paid: ₹${original.amountPaid}, Pump: ${original.petrolPumpName}, Bill: ${original.billNumber}"
        val newSummary = "Odo: ${updated.odometerReading} KM, Diesel: ${updated.dieselFilled} L, Rate: ${updated.dieselRate}, Paid: ₹${updated.amountPaid}, Pump: ${updated.petrolPumpName}, Bill: ${updated.billNumber}"

        val auditLog = AuditLog(
            entryId = original.id,
            editedBy = editor,
            timestamp = System.currentTimeMillis(),
            device = android.os.Build.MODEL ?: "Android Device",
            previousValues = prevSummary,
            newValues = newSummary,
            reason = reason
        )

        repository.insertAuditLog(auditLog)
        repository.updateEntry(updated)
        return null
    }

    suspend fun deleteDieselEntry(entry: DieselEntry, reason: String): String? {
        val editor = _currentUser.value?.userName ?: "Admin"
        if (reason.isBlank()) return "Reason for deletion is required."

        // Soft delete: set flag and log audit trail
        val updated = entry.copy(isSoftDeleted = true)
        
        val prevSummary = "ACTIVE - Bill: ${entry.billNumber}, Bus: ${entry.busNumber}, Odo: ${entry.odometerReading} KM, Diesel: ${entry.dieselFilled} L"
        val newSummary = "SOFT DELETED"

        val auditLog = AuditLog(
            entryId = entry.id,
            editedBy = editor,
            timestamp = System.currentTimeMillis(),
            device = android.os.Build.MODEL ?: "Android Device",
            previousValues = prevSummary,
            newValues = newSummary,
            reason = reason
        )

        repository.insertAuditLog(auditLog)
        repository.updateEntry(updated)
        return null
    }

    fun lockPreviousMonthData() {
        viewModelScope.launch {
            // Lock all entries that belong to the previous month or older
            val calendar = Calendar.getInstance()
            val currentYear = calendar.get(Calendar.YEAR)
            val currentMonth = calendar.get(Calendar.MONTH) + 1 // 1-indexed

            val currentMonthStr = String.format("%04d-%02d", currentYear, currentMonth)

            val currentEntries = entries.value
            currentEntries.forEach { entry ->
                // Check if entryDate (YYYY-MM-DD) starts with currentMonthStr
                if (!entry.entryDate.startsWith(currentMonthStr)) {
                    if (!entry.isLocked) {
                        repository.updateEntry(entry.copy(isLocked = true))
                    }
                }
            }
        }
    }

    // --- Dynamic Calculations Helper ---
    // Calculates calculations for an entry compared to its previous entry
    suspend fun getCalculationsForEntry(entry: DieselEntry): EntryCalculations {
        val previous = repository.getPreviousEntryForBus(entry.busNumber, entry.odometerReading)
        return if (previous != null) {
            val distance = entry.odometerReading - previous.odometerReading
            val mileage = if (entry.dieselFilled > 0) distance / entry.dieselFilled else 0.0
            val costPerKm = if (distance > 0) entry.amountPaid / distance else 0.0
            EntryCalculations(
                distanceTravelled = distance,
                mileage = mileage,
                costPerKm = costPerKm,
                hasPrevious = true
            )
        } else {
            EntryCalculations(
                distanceTravelled = 0.0,
                mileage = 0.0,
                costPerKm = 0.0,
                hasPrevious = false
            )
        }
    }

    // Batch calculations for lists (fast calculations based on offline dataset)
    fun getCalculationsList(allEntriesList: List<DieselEntry>): Map<Long, EntryCalculations> {
        val result = mutableMapOf<Long, EntryCalculations>()
        val busGroups = allEntriesList.sortedBy { it.odometerReading }.groupBy { it.busNumber }
        
        for ((_, busEntries) in busGroups) {
            for (i in busEntries.indices) {
                val current = busEntries[i]
                if (i > 0) {
                    val prev = busEntries[i - 1]
                    val distance = current.odometerReading - prev.odometerReading
                    val mileage = if (current.dieselFilled > 0) distance / current.dieselFilled else 0.0
                    val costPerKm = if (distance > 0) current.amountPaid / distance else 0.0
                    result[current.id] = EntryCalculations(distance, mileage, costPerKm, true)
                } else {
                    result[current.id] = EntryCalculations(0.0, 0.0, 0.0, false)
                }
            }
        }
        return result
    }

    // --- Alerts & System Anomaly Generation ---
    private suspend fun generateNotifications(
        entriesList: List<DieselEntry>,
        logsList: List<AuditLog>
    ): List<SystemNotification> {
        val alerts = mutableListOf<SystemNotification>()
        val calendar = Calendar.getInstance()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayStr = dateFormat.format(calendar.time)

        // 1. Check Missing Daily Entries (if no entry today)
        val enteredToday = entriesList.any { it.entryDate == todayStr }
        if (!enteredToday && buses.value.isNotEmpty()) {
            alerts.add(
                SystemNotification(
                    title = "Missing Daily Entries",
                    message = "No diesel entries have been submitted today ($todayStr) yet.",
                    date = todayStr,
                    type = "info"
                )
            )
        }

        // 2. Audit notifications
        val sortedLogs = logsList.sortedByDescending { it.timestamp }
        for (log in sortedLogs.take(5)) {
            val logDate = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date(log.timestamp))
            val isDeletion = log.newValues == "SOFT DELETED"
            alerts.add(
                SystemNotification(
                    title = if (isDeletion) "Entry Deleted (Soft)" else "Diesel Entry Modified",
                    message = "${log.editedBy} changed entry #${log.entryId}. Reason: ${log.reason}",
                    date = logDate,
                    type = if (isDeletion) "error" else "warning"
                )
            )
        }

        // 3. Scan calculations for anomalies (mileage drop, duplicate fills)
        val calculationsMap = getCalculationsList(entriesList)
        val busDateCount = mutableMapOf<Pair<String, String>, Int>()

        for (entry in entriesList) {
            // Count entries per bus per day
            val key = Pair(entry.busNumber, entry.entryDate)
            busDateCount[key] = (busDateCount[key] ?: 0) + 1

            // Check mileage drops
            val calcs = calculationsMap[entry.id]
            if (calcs != null && calcs.hasPrevious) {
                if (calcs.mileage < 4.0) {
                    alerts.add(
                        SystemNotification(
                            title = "Low Mileage Warning",
                            message = "${entry.busNumber} fuel efficiency dropped to ${String.format("%.2f", calcs.mileage)} KM/L on ${entry.entryDate}.",
                            date = entry.entryDate,
                            type = "warning"
                        )
                    )
                }
                if (calcs.mileage > 10.0) {
                    alerts.add(
                        SystemNotification(
                            title = "Unusual Fuel Efficiency",
                            message = "${entry.busNumber} has unusually high mileage of ${String.format("%.2f", calcs.mileage)} KM/L on ${entry.entryDate}.",
                            date = entry.entryDate,
                            type = "info"
                        )
                    )
                }
            }
        }

        // 4. Double filled twice on same day warning
        for ((busDate, count) in busDateCount) {
            if (count > 1) {
                alerts.add(
                    SystemNotification(
                        title = "Double Refill Alert",
                        message = "${busDate.first} was refilled $count times on same day (${busDate.second}).",
                        date = busDate.second,
                        type = "error"
                    )
                )
            }
        }

        return alerts.distinctBy { it.title + it.message }
    }
}

data class EntryCalculations(
    val distanceTravelled: Double,
    val mileage: Double,
    val costPerKm: Double,
    val hasPrevious: Boolean
)

@Suppress("UNCHECKED_CAST")
class DieselViewModelFactory(private val repository: AppRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(DieselViewModel::class.java)) {
            return DieselViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
