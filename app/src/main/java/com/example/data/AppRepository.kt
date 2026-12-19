package com.example.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import java.util.UUID

class AppRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    private val firebaseApp: FirebaseApp? by lazy {
        try {
            FirebaseApp.getApps(appContext).firstOrNull()
                ?: FirebaseApp.initializeApp(appContext)
        } catch (_: Exception) {
            null
        }
    }

    val isFirebaseConfigured: Boolean
        get() = firebaseApp != null

    private val auth: FirebaseAuth?
        get() = firebaseApp?.let { FirebaseAuth.getInstance(it) }

    private val firestore: FirebaseFirestore?
        get() = firebaseApp?.let { FirebaseFirestore.getInstance(it) }

    private fun getOrCreateSecondaryAuth(): FirebaseAuth {
        val primary = firebaseApp
            ?: throw IllegalStateException("Firebase is not configured. Please add google-services.json.")
        val secondaryName = "operator_provisioning_app"
        val secondaryApp = try {
            FirebaseApp.getInstance(secondaryName)
        } catch (_: IllegalStateException) {
            FirebaseApp.initializeApp(appContext, primary.options, secondaryName)
        }
        return FirebaseAuth.getInstance(secondaryApp)
    }

    fun getCurrentAuthUid(): String? = auth?.currentUser?.uid

    // --- Setup Check ---
    suspend fun checkOwnerSetupStatus(): SetupStatus {
        val db = firestore ?: return SetupStatus.Error(NOT_CONFIGURED_MESSAGE)
        if (!AuthUtils.isOnline(appContext)) {
            return SetupStatus.Error("No internet connection. Connect to the internet to verify account setup.")
        }
        return try {
            val snap = db.collection(COLLECTION_APP_CONFIG)
                .document(DOC_SETUP)
                .get()
                .awaitResult()
            if (snap.exists() && snap.getBoolean("ownerExists") == true) {
                SetupStatus.Ready
            } else {
                SetupStatus.SetupRequired
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SetupStatus.Error(AuthUtils.mapAuthError(e))
        }
    }

    // --- Authentication ---
    suspend fun signIn(loginIdInput: String, password: String): Result<User> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        val email = AuthUtils.loginIdToEmail(loginIdInput)
        return try {
            val authResult = firebaseAuth.signInWithEmailAndPassword(email, password).awaitResult()
            val uid = authResult.user?.uid
                ?: return Result.failure(Exception("Authentication succeeded but user ID was missing."))

            val userDoc = db.collection(COLLECTION_USERS).document(uid).get().awaitResult()
            if (!userDoc.exists()) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Account profile not found or removed by the Owner."))
            }

            val profile = userDoc.toUser()
            if (!profile.isActive) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Your account is deactivated. Please contact the Owner."))
            }

            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun loadCurrentUserProfile(): Result<User?> {
        val firebaseAuth = auth ?: return Result.success(null)
        val db = firestore ?: return Result.success(null)
        val uid = firebaseAuth.currentUser?.uid ?: return Result.success(null)

        return try {
            val doc = db.collection(COLLECTION_USERS).document(uid).get().awaitResult()
            if (!doc.exists()) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Your account was removed by the Owner."))
            }
            val user = doc.toUser()
            if (!user.isActive) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Your account is deactivated. Please contact the Owner."))
            }
            Result.success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun registerFirstOwner(
        userName: String,
        mobileNumber: String,
        loginIdInput: String,
        password: String
    ): Result<User> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        val normalizedLoginId = AuthUtils.normalizeLoginId(loginIdInput)
        val email = AuthUtils.loginIdToEmail(normalizedLoginId)

        var createdAuthUser: FirebaseUser? = null
        return try {
            // Check setup status first before creating Auth account
            val setupSnap = db.collection(COLLECTION_APP_CONFIG).document(DOC_SETUP).get().awaitResult()
            if (setupSnap.exists() && setupSnap.getBoolean("ownerExists") == true) {
                return Result.failure(Exception("An Owner account already exists. Please sign in instead."))
            }

            val authResult = firebaseAuth.createUserWithEmailAndPassword(email, password).awaitResult()
            createdAuthUser = authResult.user
                ?: return Result.failure(Exception("Could not create Owner account."))

            val uid = createdAuthUser.uid
            val schoolId = "SCH-" + UUID.randomUUID().toString().take(6).uppercase()
            val ownerId = "OWN-" + UUID.randomUUID().toString().take(6).uppercase()
            val now = System.currentTimeMillis()

            val userData = hashMapOf<String, Any>(
                "userName" to userName.trim(),
                "mobileNumber" to mobileNumber.trim(),
                "loginId" to normalizedLoginId,
                "email" to email,
                "role" to User.ROLE_OWNER,
                "isActive" to true,
                "schoolId" to schoolId,
                "ownerId" to ownerId,
                "createdAt" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            )

            val setupData = hashMapOf<String, Any>(
                "ownerExists" to true,
                "schoolId" to schoolId,
                "ownerUid" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )

            val setupRef = db.collection(COLLECTION_APP_CONFIG).document(DOC_SETUP)
            val userRef = db.collection(COLLECTION_USERS).document(uid)

            db.runTransaction { transaction ->
                val currentSetup = transaction.get(setupRef)
                if (currentSetup.exists() && currentSetup.getBoolean("ownerExists") == true) {
                    throw IllegalStateException("An Owner account already exists. Please sign in instead.")
                }
                transaction.set(userRef, userData)
                transaction.set(setupRef, setupData)
            }.awaitResult()

            Result.success(
                User(
                    id = uid,
                    userName = userName.trim(),
                    mobileNumber = mobileNumber.trim(),
                    loginId = normalizedLoginId,
                    email = email,
                    role = User.ROLE_OWNER,
                    isActive = true,
                    schoolId = schoolId,
                    ownerId = ownerId,
                    createdAt = now
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Roll back the orphaned Auth account if Firestore setup write failed
            createdAuthUser?.let { user ->
                try {
                    user.delete().awaitResult()
                } catch (_: Exception) {
                    firebaseAuth.signOut()
                }
            }
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    /**
     * Creates an Operator account using a secondary FirebaseApp instance so the
     * currently signed-in Owner stays logged in on the primary FirebaseAuth instance.
     * Passwords are passed ONLY to Firebase Auth and are never stored in Firestore.
     */
    suspend fun createOperatorAccount(
        ownerSchoolId: String,
        userName: String,
        mobileNumber: String,
        loginIdInput: String,
        password: String,
        employeeId: String?,
        isActive: Boolean = true
    ): Result<User> {
        val primaryAuth = auth ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))

        if (primaryAuth.currentUser == null) {
            return Result.failure(Exception("You must be signed in as Owner to create an Operator."))
        }
        if (ownerSchoolId.isBlank()) {
            return Result.failure(Exception("Missing School ID for Owner account."))
        }
        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Creating an Operator requires internet access."))
        }

        val normalizedLoginId = AuthUtils.normalizeLoginId(loginIdInput)
        val email = AuthUtils.loginIdToEmail(normalizedLoginId)

        val secondaryAuth = try {
            getOrCreateSecondaryAuth()
        } catch (e: Exception) {
            return Result.failure(Exception("Could not initialize account creation: ${e.message}"))
        }

        var createdSecondaryUser: FirebaseUser? = null
        return try {
            val authResult = secondaryAuth.createUserWithEmailAndPassword(email, password).awaitResult()
            createdSecondaryUser = authResult.user
                ?: return Result.failure(Exception("Failed to create Operator credentials."))

            val newUid = createdSecondaryUser.uid
            val now = System.currentTimeMillis()
            val operatorData = hashMapOf<String, Any>(
                "userName" to userName.trim(),
                "mobileNumber" to mobileNumber.trim(),
                "loginId" to normalizedLoginId,
                "email" to email,
                "role" to User.ROLE_OPERATOR,
                "isActive" to isActive,
                "schoolId" to ownerSchoolId,
                "createdAt" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            )
            if (!employeeId.isNullOrBlank()) {
                operatorData["employeeId"] = employeeId.trim()
            }

            // Write Operator profile to Firestore as the primary authenticated Owner
            db.collection(COLLECTION_USERS).document(newUid).set(operatorData).awaitResult()

            Result.success(
                User(
                    id = newUid,
                    userName = userName.trim(),
                    mobileNumber = mobileNumber.trim(),
                    loginId = normalizedLoginId,
                    email = email,
                    role = User.ROLE_OPERATOR,
                    isActive = isActive,
                    schoolId = ownerSchoolId,
                    employeeId = employeeId?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = now
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best-effort cleanup of orphaned secondary Auth account if Firestore write failed
            createdSecondaryUser?.let { user ->
                try {
                    user.delete().awaitResult()
                } catch (_: Exception) {
                }
            }
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        } finally {
            try {
                secondaryAuth.signOut()
            } catch (_: Exception) {
            }
        }
    }

    fun signOut() {
        try {
            auth?.signOut()
        } catch (_: Exception) {
        }
    }

    // --- Real-time Listeners ---
    fun observeCurrentUserProfile(uid: String): Flow<User?> {
        val db = firestore ?: return emptyFlow()
        if (uid.isBlank()) return emptyFlow()
        return callbackFlow {
            val registration = db.collection(COLLECTION_USERS).document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        trySend(snapshot.toUser())
                    } else {
                        trySend(null)
                    }
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeUsers(schoolId: String): Flow<List<User>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        return callbackFlow {
            val registration: ListenerRegistration = db.collection(COLLECTION_USERS)
                .whereEqualTo("schoolId", schoolId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.map { it.toUser() }
                        ?.sortedWith(compareBy({ !AuthUtils.isOwnerRole(it.role) }, { it.userName.lowercase() }))
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeBuses(schoolId: String): Flow<List<Bus>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        return callbackFlow {
            val registration = db.collection(COLLECTION_BUSES)
                .whereEqualTo("schoolId", schoolId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.map { it.toBus() }
                        ?.sortedBy { it.busNumber.lowercase() }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeActiveBuses(schoolId: String): Flow<List<Bus>> {
        return observeBuses(schoolId).map { list -> list.filter { it.isActive } }
    }

    fun observeEntries(schoolId: String): Flow<List<DieselEntry>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        return callbackFlow {
            val registration = db.collection(COLLECTION_ENTRIES)
                .whereEqualTo("schoolId", schoolId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.map { it.toDieselEntry() }
                        ?.filter { !it.isSoftDeleted }
                        ?.sortedByDescending { it.timestamp }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeAuditLogs(schoolId: String): Flow<List<AuditLog>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        return callbackFlow {
            val registration = db.collection(COLLECTION_AUDIT_LOGS)
                .whereEqualTo("schoolId", schoolId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.map { it.toAuditLog() }
                        ?.sortedByDescending { it.timestamp }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    // --- User Mutations ---
    suspend fun updateUser(user: User): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        if (user.id.isBlank()) return Result.failure(IllegalArgumentException("User ID is missing."))
        return try {
            val updates = hashMapOf<String, Any?>(
                "userName" to user.userName.trim(),
                "mobileNumber" to user.mobileNumber.trim(),
                "isActive" to user.isActive,
                "employeeId" to user.employeeId?.trim()?.takeIf { it.isNotEmpty() }
            ).filterValues { it != null } as Map<String, Any>

            db.collection(COLLECTION_USERS).document(user.id).update(updates).awaitResult()
            if (user.employeeId.isNullOrBlank()) {
                db.collection(COLLECTION_USERS).document(user.id)
                    .update("employeeId", FieldValue.delete()).awaitResult()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun deleteUserProfile(user: User): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        if (user.id.isBlank()) return Result.failure(IllegalArgumentException("User ID is missing."))
        if (AuthUtils.isOwnerRole(user.role)) {
            return Result.failure(IllegalStateException("The Owner account cannot be deleted."))
        }
        return try {
            db.collection(COLLECTION_USERS).document(user.id).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    // --- Bus Mutations ---
    suspend fun insertBus(bus: Bus, schoolId: String): Result<String> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        return try {
            val docRef = db.collection(COLLECTION_BUSES).document()
            val payload = bus.copy(id = docRef.id, schoolId = schoolId).toMap()
            docRef.set(payload).awaitResult()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun updateBus(bus: Bus): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        if (bus.id.isBlank()) return Result.failure(IllegalArgumentException("Bus ID is missing."))
        return try {
            db.collection(COLLECTION_BUSES).document(bus.id).set(bus.toMap()).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun deleteBus(bus: Bus): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        if (bus.id.isBlank()) return Result.failure(IllegalArgumentException("Bus ID is missing."))
        return try {
            db.collection(COLLECTION_BUSES).document(bus.id).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    // --- Diesel Entry Mutations ---
    suspend fun insertEntry(entry: DieselEntry): Result<String> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        return try {
            val docRef = db.collection(COLLECTION_ENTRIES).document()
            val payload = entry.copy(id = docRef.id).toMap()
            docRef.set(payload).awaitResult()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun updateEntry(entry: DieselEntry): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        if (entry.id.isBlank()) return Result.failure(IllegalArgumentException("Entry ID is missing."))
        return try {
            db.collection(COLLECTION_ENTRIES).document(entry.id).set(entry.toMap()).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    // --- Audit Log Mutations ---
    suspend fun insertAuditLog(log: AuditLog): Result<String> {
        val db = firestore ?: return Result.failure(IllegalStateException(NOT_CONFIGURED_MESSAGE))
        return try {
            val docRef = db.collection(COLLECTION_AUDIT_LOGS).document()
            val payload = log.copy(id = docRef.id).toMap()
            docRef.set(payload).awaitResult()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    // --- Safe Document Mappers (explicit to avoid Kotlin reflection/boolean quirks) ---
    private fun DocumentSnapshot.toUser(): User {
        val rawEmail = getString("email") ?: ""
        val rawLoginId = getString("loginId") ?: AuthUtils.emailToLoginId(rawEmail)
        return User(
            id = id,
            userName = getString("userName") ?: "",
            mobileNumber = getString("mobileNumber") ?: "",
            loginId = rawLoginId,
            email = rawEmail,
            role = getString("role") ?: User.ROLE_OPERATOR,
            isActive = getBoolean("isActive") ?: getBoolean("active") ?: true,
            schoolId = getString("schoolId") ?: "",
            ownerId = getString("ownerId"),
            employeeId = getString("employeeId"),
            createdAt = (get("createdAt") as? Number)?.toLong() ?: 0L
        )
    }

    private fun DocumentSnapshot.toBus(): Bus = Bus(
        id = id,
        schoolId = getString("schoolId") ?: "",
        busNumber = getString("busNumber") ?: "",
        registrationNumber = getString("registrationNumber") ?: "",
        route = getString("route") ?: "",
        driverName = getString("driverName") ?: "",
        driverMobile = getString("driverMobile") ?: "",
        capacity = (get("capacity") as? Number)?.toInt() ?: 40,
        isActive = getBoolean("isActive") ?: getBoolean("active") ?: true
    )

    private fun DocumentSnapshot.toDieselEntry(): DieselEntry = DieselEntry(
        id = id,
        schoolId = getString("schoolId") ?: "",
        entryDate = getString("entryDate") ?: "",
        entryTime = getString("entryTime") ?: "",
        timestamp = (get("timestamp") as? Number)?.toLong() ?: 0L,
        busNumber = getString("busNumber") ?: "",
        driverName = getString("driverName") ?: "",
        dieselFilled = (get("dieselFilled") as? Number)?.toDouble() ?: 0.0,
        amountPaid = (get("amountPaid") as? Number)?.toDouble() ?: 0.0,
        dieselRate = (get("dieselRate") as? Number)?.toDouble() ?: 0.0,
        odometerReading = (get("odometerReading") as? Number)?.toDouble() ?: 0.0,
        petrolPumpName = getString("petrolPumpName") ?: "",
        billNumber = getString("billNumber") ?: "",
        remarks = getString("remarks") ?: "",
        createdBy = getString("createdBy") ?: "",
        createdByUid = getString("createdByUid") ?: "",
        gpsLocation = getString("gpsLocation"),
        isSoftDeleted = getBoolean("isSoftDeleted") ?: getBoolean("softDeleted") ?: false,
        isLocked = getBoolean("isLocked") ?: getBoolean("locked") ?: false
    )

    private fun DocumentSnapshot.toAuditLog(): AuditLog = AuditLog(
        id = id,
        schoolId = getString("schoolId") ?: "",
        entryId = getString("entryId") ?: "",
        editedBy = getString("editedBy") ?: "",
        editedByUid = getString("editedByUid") ?: "",
        timestamp = (get("timestamp") as? Number)?.toLong() ?: 0L,
        device = getString("device") ?: "",
        previousValues = getString("previousValues") ?: "",
        newValues = getString("newValues") ?: "",
        reason = getString("reason") ?: ""
    )

    private fun Bus.toMap(): Map<String, Any> = hashMapOf(
        "schoolId" to schoolId,
        "busNumber" to busNumber.trim(),
        "registrationNumber" to registrationNumber.trim(),
        "route" to route.trim(),
        "driverName" to driverName.trim(),
        "driverMobile" to driverMobile.trim(),
        "capacity" to capacity,
        "isActive" to isActive
    )

    private fun DieselEntry.toMap(): Map<String, Any> {
        val map = hashMapOf<String, Any>(
            "schoolId" to schoolId,
            "entryDate" to entryDate,
            "entryTime" to entryTime,
            "timestamp" to timestamp,
            "busNumber" to busNumber,
            "driverName" to driverName,
            "dieselFilled" to dieselFilled,
            "amountPaid" to amountPaid,
            "dieselRate" to dieselRate,
            "odometerReading" to odometerReading,
            "petrolPumpName" to petrolPumpName,
            "billNumber" to billNumber.trim(),
            "remarks" to remarks,
            "createdBy" to createdBy,
            "createdByUid" to createdByUid,
            "isSoftDeleted" to isSoftDeleted,
            "isLocked" to isLocked
        )
        if (!gpsLocation.isNullOrBlank()) {
            map["gpsLocation"] = gpsLocation
        }
        return map
    }

    private fun AuditLog.toMap(): Map<String, Any> = hashMapOf(
        "schoolId" to schoolId,
        "entryId" to entryId,
        "editedBy" to editedBy,
        "editedByUid" to editedByUid,
        "timestamp" to timestamp,
        "device" to device,
        "previousValues" to previousValues,
        "newValues" to newValues,
        "reason" to reason
    )

    companion object {
        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_SETUP = "setup"
        const val COLLECTION_USERS = "users"
        const val COLLECTION_BUSES = "buses"
        const val COLLECTION_ENTRIES = "diesel_entries"
        const val COLLECTION_AUDIT_LOGS = "audit_logs"

        const val NOT_CONFIGURED_MESSAGE =
            "Firebase is not configured yet. Add google-services.json to app/ and enable Email/Password Auth and Cloud Firestore in Firebase Console."
    }
}
