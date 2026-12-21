package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

    val isFirebaseConfigured: Boolean
        get() = repository.isFirebaseConfigured

    // Setup State
    private val _setupStatus = MutableStateFlow<SetupStatus>(
        if (repository.isFirebaseConfigured) SetupStatus.Checking
        else SetupStatus.Error(AppRepository.NOT_CONFIGURED_MESSAGE)
    )
    val setupStatus: StateFlow<SetupStatus> = _setupStatus.asStateFlow()

    // Authentication State
    private val _currentUser = MutableStateFlow<User?>(null)
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _syncError = MutableStateFlow<String?>(null)
    val syncError: StateFlow<String?> = _syncError.asStateFlow()

    // Real-time Master Data StateFlows (synced from Cloud Firestore)
    private val _buses = MutableStateFlow<List<Bus>>(emptyList())
    val buses: StateFlow<List<Bus>> = _buses.asStateFlow()

    val activeBuses: StateFlow<List<Bus>> = _buses
        .map { list -> list.filter { it.isActive } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _users = MutableStateFlow<List<User>>(emptyList())
    val users: StateFlow<List<User>> = _users.asStateFlow()

    private val _isUsersLoaded = MutableStateFlow(false)
    val isUsersLoaded: StateFlow<Boolean> = _isUsersLoaded.asStateFlow()

    private val _entries = MutableStateFlow<List<DieselEntry>>(emptyList())
    val entries: StateFlow<List<DieselEntry>> = _entries.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AuditLog>>(emptyList())
    val auditLogs: StateFlow<List<AuditLog>> = _auditLogs.asStateFlow()

    // UI state notifications
    private val _notifications = MutableStateFlow<List<SystemNotification>>(emptyList())
    val notifications: StateFlow<List<SystemNotification>> = _notifications.asStateFlow()

    private var listenerJobs: MutableList<Job> = mutableListOf()

    init {
        viewModelScope.launch {
            combine(_entries, _auditLogs) { entriesList, logsList ->
                generateNotifications(entriesList, logsList)
            }.collect { generated ->
                _notifications.value = generated
            }
        }

        if (repository.isFirebaseConfigured) {
            initializeSessionAndSetup()
        }
    }

    private fun initializeSessionAndSetup() {
        viewModelScope.launch {
            _setupStatus.value = SetupStatus.Checking
            val status = repository.checkOwnerSetupStatus()
            _setupStatus.value = status

            if (repository.getCurrentAuthUid() != null) {
                _isLoading.value = true
                val profileResult = repository.loadCurrentUserProfile()
                _isLoading.value = false
                profileResult.onSuccess { user ->
                    if (user != null) {
                        _currentUser.value = user
                        _authError.value = null
                        attachListeners(user)
                    }
                }.onFailure { err ->
                    _currentUser.value = null
                    _authError.value = err.message
                }
            }
        }
    }

    fun refreshSetupStatus() {
        if (!repository.isFirebaseConfigured) {
            _setupStatus.value = SetupStatus.Error(AppRepository.NOT_CONFIGURED_MESSAGE)
            return
        }
        viewModelScope.launch {
            _setupStatus.value = SetupStatus.Checking
            _setupStatus.value = repository.checkOwnerSetupStatus()
        }
    }

    private fun attachListeners(user: User) {
        cancelListeners()
        _syncError.value = null
        _isUsersLoaded.value = false

        val schoolId = user.schoolId
        val isOwner = AuthUtils.isOwnerRole(user.role)

        // Watch own profile so deactivation/deletion on another device kicks user out live
        listenerJobs += viewModelScope.launch {
            repository.observeCurrentUserProfile(user.id)
                .catch { e ->
                    if (e is CancellationException) throw e
                    _syncError.value = AuthUtils.mapAuthError(e)
                }
                .collect { liveProfile ->
                    if (liveProfile == null) {
                        performLocalSignOut("Your account was removed by the Owner.")
                    } else if (!liveProfile.isActive) {
                        performLocalSignOut("Your account has been deactivated by the Owner.")
                    } else {
                        val wasMustChange = _currentUser.value?.mustChangePassword == true
                        _currentUser.value = liveProfile
                        if (wasMustChange && !liveProfile.mustChangePassword) {
                            attachListeners(liveProfile)
                        }
                    }
                }
        }

        // Block school data listeners until an Operator finishes a mandatory password change
        if (user.mustChangePassword && !isOwner) {
            _buses.value = emptyList()
            _entries.value = emptyList()
            _users.value = emptyList()
            _auditLogs.value = emptyList()
            _isUsersLoaded.value = true
            return
        }

        // Buses synced for both Owner and Operator (Operator needs bus list for fuel entry dropdown)
        listenerJobs += viewModelScope.launch {
            repository.observeBuses(schoolId)
                .catch { e ->
                    if (e is CancellationException) throw e
                    _syncError.value = AuthUtils.mapAuthError(e)
                }
                .collect { _buses.value = it }
        }

        // Diesel entries synced in real time for both Owner and Operator
        listenerJobs += viewModelScope.launch {
            repository.observeEntries(schoolId)
                .catch { e ->
                    if (e is CancellationException) throw e
                    _syncError.value = AuthUtils.mapAuthError(e)
                }
                .collect { _entries.value = it }
        }

        // Only Owner can read all school users and audit logs
        if (isOwner) {
            listenerJobs += viewModelScope.launch {
                repository.observeUsers(schoolId)
                    .catch { e ->
                        if (e is CancellationException) throw e
                        _syncError.value = AuthUtils.mapAuthError(e)
                        _isUsersLoaded.value = true
                    }
                    .collect {
                        _users.value = it
                        _isUsersLoaded.value = true
                    }
            }

            listenerJobs += viewModelScope.launch {
                repository.observeAuditLogs(schoolId)
                    .catch { e ->
                        if (e is CancellationException) throw e
                        _syncError.value = AuthUtils.mapAuthError(e)
                    }
                    .collect { _auditLogs.value = it }
            }
        } else {
            _users.value = emptyList()
            _auditLogs.value = emptyList()
            _isUsersLoaded.value = true
        }
    }

    private fun cancelListeners() {
        listenerJobs.forEach { it.cancel() }
        listenerJobs.clear()
    }

    private fun performLocalSignOut(message: String? = null) {
        cancelListeners()
        repository.signOut()
        _currentUser.value = null
        _buses.value = emptyList()
        _users.value = emptyList()
        _entries.value = emptyList()
        _auditLogs.value = emptyList()
        _isUsersLoaded.value = false
        _syncError.value = null
        _authError.value = message
    }

    // --- Authentication ---
    fun login(loginId: String, password: String, onSuccess: () -> Unit) {
        val idError = AuthUtils.validateLoginId(loginId)
        if (idError != null) {
            _authError.value = idError
            return
        }
        if (password.isBlank()) {
            _authError.value = "Please enter your password."
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            _authError.value = null
            val result = repository.signIn(loginId, password)
            _isLoading.value = false

            result.onSuccess { user ->
                _currentUser.value = user
                _setupStatus.value = SetupStatus.Ready
                attachListeners(user)
                onSuccess()
            }.onFailure { err ->
                _authError.value = err.message ?: "Login failed. Please try again."
            }
        }
    }

    fun logout() {
        performLocalSignOut(null)
    }

    fun clearAuthError() {
        _authError.value = null
    }

    fun clearSyncError() {
        _syncError.value = null
    }

    // --- First-Time Owner Setup ---
    fun registerOwner(
        userName: String,
        mobileNumber: String,
        loginId: String,
        recoveryEmail: String,
        password: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val idError = AuthUtils.validateOperatorLoginId(loginId)
        if (idError != null) {
            onError(idError)
            return
        }
        val emailError = AuthUtils.validateRealEmail(recoveryEmail)
        if (emailError != null) {
            onError(emailError)
            return
        }
        if (password.length < AuthUtils.MIN_PASSWORD_LENGTH) {
            onError("Password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters.")
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.registerFirstOwner(
                userName = userName,
                mobileNumber = mobileNumber,
                loginIdInput = loginId,
                recoveryEmailInput = recoveryEmail,
                password = password
            )
            _isLoading.value = false

            result.onSuccess { owner ->
                _currentUser.value = owner
                _setupStatus.value = SetupStatus.Ready
                _authError.value = null
                attachListeners(owner)
                onSuccess()
            }.onFailure { err ->
                val message = err.message ?: "Failed to create Owner account."
                _authError.value = message
                onError(message)
            }
        }
    }

    // --- Owner Account Recovery & Neutral Password Reset ---
    fun getCurrentAuthEmail(): String? = repository.getCurrentAuthEmail()

    fun sendPasswordReset(
        loginIdOrEmail: String,
        onNeutralSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val trimmed = loginIdOrEmail.trim()
        if (trimmed.isBlank()) {
            onError("Enter your Login ID or registered email address.")
            return
        }
        val idError = AuthUtils.validateLoginId(trimmed)
        if (idError != null) {
            onError(idError)
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.sendPasswordReset(trimmed)
            _isLoading.value = false

            result.onSuccess { onNeutralSuccess() }
                .onFailure { onError(it.message ?: "Could not process request. Please try again.") }
        }
    }

    fun requestOwnerRecoveryEmail(
        newEmail: String,
        currentPassword: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val owner = _currentUser.value
        if (owner == null || !AuthUtils.isOwnerRole(owner.role)) {
            onError("Only the Owner can configure a recovery email.")
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.requestOwnerRecoveryEmail(newEmail, currentPassword)
            _isLoading.value = false
            result.onSuccess { msg ->
                repository.refreshOwnerEmailVerification().onSuccess { updated ->
                    _currentUser.value = updated
                }
                onSuccess(msg)
            }.onFailure {
                onError(it.message ?: "Could not send verification email.")
            }
        }
    }

    fun resendOwnerVerificationEmail(
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.resendOwnerVerificationEmail()
            _isLoading.value = false
            result.onSuccess(onSuccess)
                .onFailure { onError(it.message ?: "Could not resend verification email.") }
        }
    }

    fun refreshOwnerEmailVerification(
        onResult: (User?, String?) -> Unit
    ) {
        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.refreshOwnerEmailVerification()
            _isLoading.value = false
            result.onSuccess { updated ->
                _currentUser.value = updated
                onResult(updated, null)
            }.onFailure {
                onResult(null, it.message ?: "Could not refresh verification status.")
            }
        }
    }

    // --- Operator User Operations (Owner Only) ---
    fun createOperator(
        userName: String,
        mobileNumber: String,
        loginId: String,
        password: String,
        employeeId: String?,
        isActive: Boolean = true,
        onSuccess: (User) -> Unit,
        onError: (String) -> Unit
    ) {
        val owner = _currentUser.value
        if (owner == null || !AuthUtils.isOwnerRole(owner.role)) {
            onError("Only the Owner can create Operator accounts.")
            return
        }
        val idError = AuthUtils.validateLoginId(loginId)
        if (idError != null) {
            onError(idError)
            return
        }
        if (password.length < AuthUtils.MIN_PASSWORD_LENGTH) {
            onError("Password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters.")
            return
        }

        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.createOperatorAccount(
                ownerSchoolId = owner.schoolId,
                userName = userName,
                mobileNumber = mobileNumber,
                loginIdInput = loginId,
                password = password,
                employeeId = employeeId,
                isActive = isActive
            )
            _isLoading.value = false

            result.onSuccess { newOp ->
                onSuccess(newOp)
            }.onFailure { err ->
                onError(err.message ?: "Failed to create Operator account.")
            }
        }
    }

    fun updateUser(user: User, onComplete: ((String?) -> Unit)? = null) {
        val owner = _currentUser.value
        if (owner == null || !AuthUtils.isOwnerRole(owner.role)) {
            onComplete?.invoke("Only the Owner can update user accounts.")
            return
        }
        viewModelScope.launch {
            val result = repository.updateUser(user)
            result.onSuccess { onComplete?.invoke(null) }
                .onFailure { onComplete?.invoke(it.message ?: "Failed to update user.") }
        }
    }

    fun resetOperatorAccess(
        oldOperator: User,
        newLoginId: String,
        onSuccess: (OperatorResetResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val owner = _currentUser.value
        if (owner == null || !AuthUtils.isOwnerRole(owner.role)) {
            onError("Only the Owner can reset Operator access.")
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.resetOperatorAccess(owner, oldOperator, newLoginId)
            _isLoading.value = false
            result.onSuccess(onSuccess)
                .onFailure { onError(it.message ?: "Failed to reset Operator access.") }
        }
    }

    fun completeForcedPasswordChange(
        currentTempPassword: String,
        newPassword: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val user = _currentUser.value
        if (user == null) {
            onError("You must be signed in.")
            return
        }
        viewModelScope.launch {
            _isLoading.value = true
            val result = repository.completeForcedPasswordChange(user, currentTempPassword, newPassword)
            _isLoading.value = false
            result.onSuccess { updated ->
                _currentUser.value = updated
                attachListeners(updated)
                onSuccess()
            }.onFailure {
                onError(it.message ?: "Failed to update password.")
            }
        }
    }

    fun deleteUser(user: User, onComplete: ((String?) -> Unit)? = null) {
        val owner = _currentUser.value
        if (owner == null || !AuthUtils.isOwnerRole(owner.role)) {
            onComplete?.invoke("Only the Owner can delete Operator accounts.")
            return
        }
        viewModelScope.launch {
            val result = repository.deleteUserProfile(user)
            result.onSuccess { onComplete?.invoke(null) }
                .onFailure { onComplete?.invoke(it.message ?: "Failed to remove Operator.") }
        }
    }

    // --- Bus Master Operations (Owner Only) ---
    fun addBus(bus: Bus) {
        val owner = _currentUser.value ?: return
        if (!AuthUtils.isOwnerRole(owner.role)) {
            _syncError.value = "Only the Owner can add buses."
            return
        }
        viewModelScope.launch {
            val result = repository.insertBus(bus, owner.schoolId)
            result.onFailure { _syncError.value = it.message }
        }
    }

    fun updateBus(bus: Bus) {
        val owner = _currentUser.value ?: return
        if (!AuthUtils.isOwnerRole(owner.role)) {
            _syncError.value = "Only the Owner can update buses."
            return
        }
        viewModelScope.launch {
            val result = repository.updateBus(bus)
            result.onFailure { _syncError.value = it.message }
        }
    }

    fun deleteBus(bus: Bus) {
        val owner = _currentUser.value ?: return
        if (!AuthUtils.isOwnerRole(owner.role)) {
            _syncError.value = "Only the Owner can delete buses."
            return
        }
        viewModelScope.launch {
            val result = repository.deleteBus(bus)
            result.onFailure { _syncError.value = it.message }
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
        val user = _currentUser.value ?: return "You must be logged in to add entries."

        // Basic validation
        if (dieselFilled <= 0) return "Diesel quantity must be positive."
        if (amountPaid <= 0) return "Amount paid must be positive."
        if (dieselRate <= 0) return "Diesel rate must be positive."
        if (odometerReading <= 0) return "Odometer reading must be positive."
        if (billNumber.isBlank()) return "Bill number is required."

        val currentEntries = _entries.value

        // Check duplicate bill number
        val billExists = currentEntries.any {
            !it.isSoftDeleted && it.billNumber.equals(billNumber.trim(), ignoreCase = true)
        }
        if (billExists) {
            return "Warning: Bill number already exists! Please verify and enter a unique bill number."
        }

        // Check duplicate entry (same bus, same date, same odometer)
        val duplicateExists = currentEntries.any {
            !it.isSoftDeleted &&
                it.busNumber == busNumber &&
                it.entryDate == entryDate &&
                it.odometerReading == odometerReading
        }
        if (duplicateExists) {
            return "Duplicate Entry Error: This bus already has an entry on this date with the same odometer reading."
        }

        // Check odometer reading is not less than highest recorded reading for same bus
        val latestForBus = currentEntries
            .filter { !it.isSoftDeleted && it.busNumber == busNumber }
            .maxByOrNull { it.odometerReading }
        if (latestForBus != null && odometerReading < latestForBus.odometerReading) {
            return "Data Integrity Error: Odometer reading ($odometerReading KM) cannot be less than previous reading (${latestForBus.odometerReading} KM)."
        }

        val entry = DieselEntry(
            schoolId = user.schoolId,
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
            billNumber = billNumber.trim(),
            remarks = remarks,
            createdBy = user.loginId.ifBlank { AuthUtils.emailToLoginId(user.email) },
            createdByUid = user.id,
            gpsLocation = gpsLocation
        )

        val result = repository.insertEntry(entry)
        return result.exceptionOrNull()?.message
    }

    suspend fun updateDieselEntry(
        original: DieselEntry,
        updated: DieselEntry,
        reason: String
    ): String? {
        val user = _currentUser.value ?: return "You must be logged in."
        if (!AuthUtils.isOwnerRole(user.role)) {
            return "Operators can only add and view diesel entries. Contact the Owner to request edits."
        }

        if (updated.dieselFilled <= 0) return "Diesel quantity must be positive."
        if (updated.amountPaid <= 0) return "Amount paid must be positive."
        if (updated.odometerReading <= 0) return "Odometer reading must be positive."
        if (reason.isBlank()) return "Reason for edit is required."

        val previous = _entries.value
            .filter { !it.isSoftDeleted && it.busNumber == updated.busNumber && it.id != original.id && it.odometerReading < updated.odometerReading }
            .maxByOrNull { it.odometerReading }
        if (previous != null && updated.odometerReading < previous.odometerReading) {
            return "Data Integrity Error: Odometer reading cannot be less than previous reading (${previous.odometerReading} KM)."
        }

        val prevSummary = "Odo: ${original.odometerReading} KM, Diesel: ${original.dieselFilled} L, Rate: ${original.dieselRate}, Paid: ₹${original.amountPaid}, Pump: ${original.petrolPumpName}, Bill: ${original.billNumber}"
        val newSummary = "Odo: ${updated.odometerReading} KM, Diesel: ${updated.dieselFilled} L, Rate: ${updated.dieselRate}, Paid: ₹${updated.amountPaid}, Pump: ${updated.petrolPumpName}, Bill: ${updated.billNumber}"

        val auditLog = AuditLog(
            schoolId = user.schoolId,
            entryId = original.id,
            editedBy = user.userName.ifBlank { user.loginId },
            editedByUid = user.id,
            timestamp = System.currentTimeMillis(),
            device = android.os.Build.MODEL ?: "Android Device",
            previousValues = prevSummary,
            newValues = newSummary,
            reason = reason
        )

        val logRes = repository.insertAuditLog(auditLog)
        if (logRes.isFailure) return logRes.exceptionOrNull()?.message

        val updateRes = repository.updateEntry(updated.copy(schoolId = user.schoolId))
        return updateRes.exceptionOrNull()?.message
    }

    suspend fun deleteDieselEntry(entry: DieselEntry, reason: String): String? {
        val user = _currentUser.value ?: return "You must be logged in."
        if (!AuthUtils.isOwnerRole(user.role)) {
            return "Only the Owner can delete diesel entries."
        }
        if (reason.isBlank()) return "Reason for deletion is required."

        val updated = entry.copy(isSoftDeleted = true, schoolId = user.schoolId)
        val prevSummary = "ACTIVE - Bill: ${entry.billNumber}, Bus: ${entry.busNumber}, Odo: ${entry.odometerReading} KM, Diesel: ${entry.dieselFilled} L"
        val newSummary = "SOFT DELETED"

        val auditLog = AuditLog(
            schoolId = user.schoolId,
            entryId = entry.id,
            editedBy = user.userName.ifBlank { user.loginId },
            editedByUid = user.id,
            timestamp = System.currentTimeMillis(),
            device = android.os.Build.MODEL ?: "Android Device",
            previousValues = prevSummary,
            newValues = newSummary,
            reason = reason
        )

        val logRes = repository.insertAuditLog(auditLog)
        if (logRes.isFailure) return logRes.exceptionOrNull()?.message

        val updateRes = repository.updateEntry(updated)
        return updateRes.exceptionOrNull()?.message
    }

    fun lockPreviousMonthData() {
        val owner = _currentUser.value ?: return
        if (!AuthUtils.isOwnerRole(owner.role)) return
        viewModelScope.launch {
            val calendar = Calendar.getInstance()
            val currentYear = calendar.get(Calendar.YEAR)
            val currentMonth = calendar.get(Calendar.MONTH) + 1
            val currentMonthStr = String.format(Locale.US, "%04d-%02d", currentYear, currentMonth)

            _entries.value.forEach { entry ->
                if (!entry.entryDate.startsWith(currentMonthStr) && !entry.isLocked) {
                    repository.updateEntry(entry.copy(isLocked = true))
                }
            }
        }
    }

    // Batch calculations for lists
    fun getCalculationsList(allEntriesList: List<DieselEntry>): Map<String, EntryCalculations> {
        val result = mutableMapOf<String, EntryCalculations>()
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
    private fun generateNotifications(
        entriesList: List<DieselEntry>,
        logsList: List<AuditLog>
    ): List<SystemNotification> {
        val alerts = mutableListOf<SystemNotification>()
        val calendar = Calendar.getInstance()
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayStr = dateFormat.format(calendar.time)

        val enteredToday = entriesList.any { it.entryDate == todayStr }
        if (!enteredToday && _buses.value.isNotEmpty()) {
            alerts.add(
                SystemNotification(
                    title = "Missing Daily Entries",
                    message = "No diesel entries have been submitted today ($todayStr) yet.",
                    date = todayStr,
                    type = "info"
                )
            )
        }

        val sortedLogs = logsList.sortedByDescending { it.timestamp }
        for (log in sortedLogs.take(5)) {
            val logDate = SimpleDateFormat("dd-MMM-yyyy", Locale.US).format(Date(log.timestamp))
            val isDeletion = log.newValues == "SOFT DELETED"
            alerts.add(
                SystemNotification(
                    title = if (isDeletion) "Entry Deleted (Soft)" else "Diesel Entry Modified",
                    message = "${log.editedBy} changed entry #${log.entryId.take(8)}. Reason: ${log.reason}",
                    date = logDate,
                    type = if (isDeletion) "error" else "warning"
                )
            )
        }

        val calculationsMap = getCalculationsList(entriesList)
        val busDateCount = mutableMapOf<Pair<String, String>, Int>()

        for (entry in entriesList) {
            val key = Pair(entry.busNumber, entry.entryDate)
            busDateCount[key] = (busDateCount[key] ?: 0) + 1

            val calcs = calculationsMap[entry.id]
            if (calcs != null && calcs.hasPrevious) {
                if (calcs.mileage < 4.0) {
                    alerts.add(
                        SystemNotification(
                            title = "Low Mileage Warning",
                            message = "${entry.busNumber} fuel efficiency dropped to ${String.format(Locale.US, "%.2f", calcs.mileage)} KM/L on ${entry.entryDate}.",
                            date = entry.entryDate,
                            type = "warning"
                        )
                    )
                }
                if (calcs.mileage > 10.0) {
                    alerts.add(
                        SystemNotification(
                            title = "Unusual Fuel Efficiency",
                            message = "${entry.busNumber} has unusually high mileage of ${String.format(Locale.US, "%.2f", calcs.mileage)} KM/L on ${entry.entryDate}.",
                            date = entry.entryDate,
                            type = "info"
                        )
                    )
                }
            }
        }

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

    override fun onCleared() {
        super.onCleared()
        cancelListeners()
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
