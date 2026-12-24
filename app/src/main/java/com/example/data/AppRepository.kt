package com.example.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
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

    @Volatile
    private var cachedDefaultApp: FirebaseApp? = null

    @Volatile
    private var lastInitError: String? = null

    private val initLock = Any()

    /**
     * Resolves the [DEFAULT] FirebaseApp explicitly without ever picking up a secondary app
     * and without permanently caching null if a transient failure occurs.
     */
    private fun resolveDefaultFirebaseApp(): FirebaseApp? {
        cachedDefaultApp?.let { return it }
        synchronized(initLock) {
            cachedDefaultApp?.let { return it }

            // 1. Prefer the standard [DEFAULT] app initialized by FirebaseInitProvider
            try {
                val existing = FirebaseApp.getInstance(FirebaseApp.DEFAULT_APP_NAME)
                lastInitError = null
                cachedDefaultApp = existing
                return existing
            } catch (_: IllegalStateException) {
                // Default app not initialized yet; fall through to explicit init
            } catch (e: Exception) {
                val msg = "FirebaseApp.getInstance failed [${e::class.java.simpleName}]: ${e.localizedMessage ?: e.message ?: "unknown error"}"
                Log.e(TAG, msg, e)
                lastInitError = msg
                return null
            }

            // 2. Fallback: explicitly initialize the [DEFAULT] FirebaseApp from resources
            return try {
                val initialized = FirebaseApp.initializeApp(appContext)
                if (initialized != null && initialized.name == FirebaseApp.DEFAULT_APP_NAME) {
                    lastInitError = null
                    cachedDefaultApp = initialized
                    initialized
                } else {
                    val options = FirebaseOptions.fromResource(appContext)
                    if (options == null) {
                        val missing = listOf("google_app_id", "google_api_key", "project_id").filter { key ->
                            val resId = appContext.resources.getIdentifier(key, "string", appContext.packageName)
                            resId == 0 || appContext.resources.getString(resId).isBlank()
                        }
                        val msg = if (missing.isNotEmpty()) {
                            "Firebase init failed [MISSING_RESOURCES]: Missing ${missing.joinToString(", ")} in APK resources for package '${appContext.packageName}'. Check that app/google-services.json matches applicationId and rebuild."
                        } else {
                            "Firebase init failed [OPTIONS_NULL]: FirebaseOptions.fromResource() returned null for package '${appContext.packageName}'."
                        }
                        Log.e(TAG, msg)
                        lastInitError = msg
                        null
                    } else {
                        val defaultApp = FirebaseApp.initializeApp(appContext, options, FirebaseApp.DEFAULT_APP_NAME)
                        lastInitError = null
                        cachedDefaultApp = defaultApp
                        defaultApp
                    }
                }
            } catch (e: Exception) {
                val msg = "FirebaseApp.initializeApp failed [${e::class.java.simpleName}]: ${e.localizedMessage ?: e.message ?: "unknown error"}"
                Log.e(TAG, msg, e)
                lastInitError = msg
                null
            }
        }
    }

    fun getInitErrorMessage(): String {
        resolveDefaultFirebaseApp()
        return lastInitError ?: "Firebase init failed [UNKNOWN]: Default FirebaseApp is unavailable."
    }

    val isFirebaseConfigured: Boolean
        get() = resolveDefaultFirebaseApp() != null

    private val auth: FirebaseAuth?
        get() = resolveDefaultFirebaseApp()?.let { FirebaseAuth.getInstance(it) }

    private val firestore: FirebaseFirestore?
        get() = resolveDefaultFirebaseApp()?.let { FirebaseFirestore.getInstance(it) }

    /**
     * Secondary FirebaseApp used strictly for creating/resetting Operator Auth accounts
     * so the Owner stays signed in on the [DEFAULT] FirebaseApp.
     */
    @Synchronized
    private fun getOrCreateSecondaryAuth(): FirebaseAuth {
        val primary = resolveDefaultFirebaseApp()
            ?: throw IllegalStateException(getInitErrorMessage())
        check(primary.name == FirebaseApp.DEFAULT_APP_NAME) {
            "Expected default FirebaseApp '${FirebaseApp.DEFAULT_APP_NAME}' but got '${primary.name}'."
        }
        val secondaryApp = try {
            FirebaseApp.getInstance(SECONDARY_APP_NAME)
        } catch (_: IllegalStateException) {
            FirebaseApp.initializeApp(appContext, primary.options, SECONDARY_APP_NAME)
        }
        return FirebaseAuth.getInstance(secondaryApp)
    }

    fun getCurrentAuthUid(): String? = auth?.currentUser?.uid

    fun getCurrentAuthEmail(): String? = auth?.currentUser?.email

    // --- Setup Check ---
    suspend fun checkOwnerSetupStatus(): SetupStatus {
        val db = firestore ?: return SetupStatus.Error(getInitErrorMessage())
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

    // --- Company Status Checks ---
    /**
     * Checks whether a company is allowed to access data.
     * - For the legacy default company ('default'), a missing companies/default doc means active.
     * - For every other company, the doc must exist and have isActive == true.
     */
    suspend fun checkCompanyStatus(companyCode: String): Result<Company?> {
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val normalized = AuthUtils.effectiveCompanyCode(companyCode)
        return try {
            val snap = db.collection(COLLECTION_COMPANIES).document(normalized).get().awaitResult()
            if (!snap.exists()) {
                if (normalized == CompanyDefaults.DEFAULT_COMPANY_CODE) {
                    Result.success(null)
                } else {
                    Result.failure(
                        Exception("Your company ('$normalized') is pending approval or not active. Please contact the platform administrator.")
                    )
                }
            } else {
                val company = snap.toCompany()
                if (!company.isActive) {
                    Result.failure(
                        Exception("Your company ('${company.name.ifBlank { normalized }}') is pending approval or has been deactivated. Please contact the platform administrator.")
                    )
                } else {
                    Result.success(company)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    fun observeCompany(companyCode: String): Flow<Company?> {
        val db = firestore ?: return emptyFlow()
        val normalized = AuthUtils.effectiveCompanyCode(companyCode)
        return callbackFlow {
            val registration = db.collection(COLLECTION_COMPANIES).document(normalized)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    if (snapshot != null && snapshot.exists()) {
                        trySend(snapshot.toCompany())
                    } else {
                        trySend(null)
                    }
                }
            awaitClose { registration.remove() }
        }
    }

    // --- Authentication ---
    suspend fun signIn(
        loginIdOrEmailInput: String,
        password: String,
        companyCodeInput: String = ""
    ): Result<User> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        val cleanCompanyInput = AuthUtils.normalizeCompanyCode(companyCodeInput)
        if (!loginIdOrEmailInput.contains("@") && cleanCompanyInput.isNotEmpty() && cleanCompanyInput != CompanyDefaults.DEFAULT_COMPANY_CODE) {
            val companyErr = AuthUtils.validateCompanyCode(cleanCompanyInput, required = false, allowDefault = true)
            if (companyErr != null) {
                return Result.failure(IllegalArgumentException(companyErr))
            }
        }

        val email = AuthUtils.loginIdToEmail(loginIdOrEmailInput, cleanCompanyInput)
        return try {
            val authResult = firebaseAuth.signInWithEmailAndPassword(email, password).awaitResult()
            val authUser = authResult.user
                ?: return Result.failure(Exception("Authentication succeeded but user ID was missing."))

            val userDoc = db.collection(COLLECTION_USERS).document(authUser.uid).get().awaitResult()
            if (!userDoc.exists()) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Account profile not found or removed by the Owner."))
            }

            var profile = userDoc.toUser()
            if (!profile.isActive) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Your account is deactivated. Please contact the Owner."))
            }

            val companyStatus = checkCompanyStatus(profile.effectiveCompanyCode)
            if (companyStatus.isFailure) {
                firebaseAuth.signOut()
                return Result.failure(companyStatus.exceptionOrNull() ?: Exception("Company is pending or inactive."))
            }

            // Silently sync verified recovery email if Owner completed email verification
            if (AuthUtils.isOwnerRole(profile.role)) {
                profile = syncOwnerVerificationMetadata(authUser, profile, db)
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
        val authUser = firebaseAuth.currentUser ?: return Result.success(null)

        return try {
            try {
                authUser.reload().awaitResult()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Continue with cached token if offline reload fails
            }

            val doc = db.collection(COLLECTION_USERS).document(authUser.uid).get().awaitResult()
            if (!doc.exists()) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Your account was removed by the Owner."))
            }
            var user = doc.toUser()
            if (!user.isActive) {
                firebaseAuth.signOut()
                return Result.failure(Exception("Your account is deactivated. Please contact the Owner."))
            }

            val companyStatus = checkCompanyStatus(user.effectiveCompanyCode)
            if (companyStatus.isFailure) {
                firebaseAuth.signOut()
                return Result.failure(companyStatus.exceptionOrNull() ?: Exception("Company is pending or inactive."))
            }

            if (AuthUtils.isOwnerRole(user.role)) {
                user = syncOwnerVerificationMetadata(authUser, user, db)
            }

            Result.success(user)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    private suspend fun syncOwnerVerificationMetadata(
        authUser: FirebaseUser,
        profile: User,
        db: FirebaseFirestore
    ): User {
        val liveEmail = authUser.email?.trim()?.lowercase() ?: return profile
        val isReal = !AuthUtils.isSyntheticEmail(liveEmail)
        if (!isReal) return profile

        val isVerified = authUser.isEmailVerified
        val needsSync = profile.email != liveEmail ||
            profile.recoveryEmail != liveEmail ||
            profile.recoveryEmailVerified != isVerified ||
            (isVerified && !profile.recoveryEmailPending.isNullOrBlank())

        if (!needsSync) return profile

        return try {
            val updates = hashMapOf<String, Any>(
                "email" to liveEmail,
                "recoveryEmail" to liveEmail,
                "recoveryEmailVerified" to isVerified
            )
            if (isVerified && !profile.recoveryEmailPending.isNullOrBlank()) {
                updates["recoveryEmailPending"] = FieldValue.delete()
            }
            db.collection(COLLECTION_USERS).document(authUser.uid).update(updates).awaitResult()
            profile.copy(
                email = liveEmail,
                recoveryEmail = liveEmail,
                recoveryEmailVerified = isVerified,
                recoveryEmailPending = if (isVerified) null else profile.recoveryEmailPending
            )
        } catch (_: Exception) {
            profile
        }
    }

    suspend fun registerFirstOwner(
        companyName: String,
        companyCodeInput: String,
        userName: String,
        mobileNumber: String,
        loginIdInput: String,
        recoveryEmailInput: String,
        password: String
    ): Result<CompanyRegistrationResult> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        val cleanCompanyName = companyName.trim()
        if (cleanCompanyName.isBlank()) {
            return Result.failure(IllegalArgumentException("Company Name is required."))
        }
        if (cleanCompanyName.length > 80) {
            return Result.failure(IllegalArgumentException("Company Name must be 80 characters or fewer."))
        }

        val companyCodeError = AuthUtils.validateCompanyCode(companyCodeInput, required = true, allowDefault = false)
        if (companyCodeError != null) {
            return Result.failure(IllegalArgumentException(companyCodeError))
        }

        val emailError = AuthUtils.validateRealEmail(recoveryEmailInput)
        if (emailError != null) {
            return Result.failure(IllegalArgumentException(emailError))
        }

        val normalizedCompanyCode = AuthUtils.normalizeCompanyCode(companyCodeInput)
        val normalizedLoginId = AuthUtils.normalizeLoginId(loginIdInput)
        val realEmail = recoveryEmailInput.trim().lowercase()

        var createdAuthUser: FirebaseUser? = null
        return try {
            // Create the Owner Auth account directly with their real email so password resets work on Spark plan
            val authResult = firebaseAuth.createUserWithEmailAndPassword(realEmail, password).awaitResult()
            createdAuthUser = authResult.user
                ?: return Result.failure(Exception("Could not create Owner account."))

            val uid = createdAuthUser.uid
            val schoolId = "SCH-" + UUID.randomUUID().toString().take(8).uppercase()
            val ownerId = "OWN-" + UUID.randomUUID().toString().take(6).uppercase()
            val now = System.currentTimeMillis()

            val companyData = hashMapOf<String, Any>(
                "companyCode" to normalizedCompanyCode,
                "name" to cleanCompanyName,
                "ownerUid" to uid,
                "schoolId" to schoolId,
                "isActive" to false, // Pending platform admin activation in Firebase Console
                "createdAt" to FieldValue.serverTimestamp()
            )

            val userData = hashMapOf<String, Any>(
                "userName" to userName.trim(),
                "mobileNumber" to mobileNumber.trim(),
                "loginId" to normalizedLoginId,
                "email" to realEmail,
                "recoveryEmail" to realEmail,
                "recoveryEmailVerified" to false,
                "role" to User.ROLE_OWNER,
                "isActive" to true,
                "companyCode" to normalizedCompanyCode,
                "schoolId" to schoolId,
                "ownerId" to ownerId,
                "createdAt" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            )

            val companyRef = db.collection(COLLECTION_COMPANIES).document(normalizedCompanyCode)
            val userRef = db.collection(COLLECTION_USERS).document(uid)

            // Do NOT read or write app_config/setup: it is locked so default setup cannot be re-run
            // and never blocks new companies from registering.
            db.runTransaction { transaction ->
                val currentCompany = transaction.get(companyRef)
                if (currentCompany.exists()) {
                    throw IllegalStateException("Company Code '$normalizedCompanyCode' is already taken. Please choose another.")
                }
                transaction.set(companyRef, companyData)
                transaction.set(userRef, userData)
            }.awaitResult()

            // Best-effort verification email (do not roll back registration if rate-limited)
            try {
                createdAuthUser.sendEmailVerification().awaitResult()
            } catch (_: Exception) {
            }

            // Sign out immediately because new companies start pending (isActive: false)
            firebaseAuth.signOut()

            val company = Company(
                id = normalizedCompanyCode,
                companyCode = normalizedCompanyCode,
                name = cleanCompanyName,
                ownerUid = uid,
                schoolId = schoolId,
                isActive = false,
                createdAt = now
            )
            val owner = User(
                id = uid,
                userName = userName.trim(),
                mobileNumber = mobileNumber.trim(),
                loginId = normalizedLoginId,
                email = realEmail,
                role = User.ROLE_OWNER,
                isActive = true,
                schoolId = schoolId,
                companyCode = normalizedCompanyCode,
                ownerId = ownerId,
                createdAt = now,
                recoveryEmail = realEmail,
                recoveryEmailVerified = false
            )
            Result.success(CompanyRegistrationResult(company = company, owner = owner))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            createdAuthUser?.let { user ->
                try {
                    user.delete().awaitResult()
                } catch (_: Exception) {
                    firebaseAuth.signOut()
                }
            }
            val message = if (e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                "Could not register Company Code '$normalizedCompanyCode'. If the code is already taken, try another; otherwise verify the updated Firestore rules are deployed. (${AuthUtils.mapAuthError(e)})"
            } else {
                AuthUtils.mapAuthError(e)
            }
            Result.failure(Exception(message))
        }
    }

    // --- Owner Account Recovery ---
    /**
     * Adds or updates an existing Owner's real recovery email using Firebase Auth's
     * verifyBeforeUpdateEmail (free Spark plan, no account recreation, preserves UID & data).
     */
    suspend fun requestOwnerRecoveryEmail(
        newEmailInput: String,
        currentPassword: String
    ): Result<String> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val authUser = firebaseAuth.currentUser
            ?: return Result.failure(Exception("You must be signed in as Owner."))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        val emailError = AuthUtils.validateRealEmail(newEmailInput)
        if (emailError != null) {
            return Result.failure(IllegalArgumentException(emailError))
        }
        if (currentPassword.isBlank()) {
            return Result.failure(IllegalArgumentException("Please enter your current password to confirm."))
        }

        val currentAuthEmail = authUser.email
            ?: return Result.failure(Exception("Current sign-in email could not be determined."))
        val targetEmail = newEmailInput.trim().lowercase()

        return try {
            // Firebase requires recent sign-in before changing email
            val credential = EmailAuthProvider.getCredential(currentAuthEmail, currentPassword)
            authUser.reauthenticate(credential).awaitResult()

            if (currentAuthEmail.equals(targetEmail, ignoreCase = true)) {
                authUser.reload().awaitResult()
                if (authUser.isEmailVerified) {
                    db.collection(COLLECTION_USERS).document(authUser.uid).update(
                        mapOf(
                            "email" to targetEmail,
                            "recoveryEmail" to targetEmail,
                            "recoveryEmailVerified" to true,
                            "recoveryEmailPending" to FieldValue.delete()
                        )
                    ).awaitResult()
                    return Result.success("Your recovery email is already verified.")
                } else {
                    authUser.sendEmailVerification().awaitResult()
                    db.collection(COLLECTION_USERS).document(authUser.uid).update(
                        mapOf(
                            "recoveryEmail" to targetEmail,
                            "recoveryEmailVerified" to false
                        )
                    ).awaitResult()
                    return Result.success(
                        "Verification link sent to $targetEmail. Please open it (check spam too), then tap Refresh Status."
                    )
                }
            }

            // Send verification link; Firebase Auth switches the email only after the link is clicked
            authUser.verifyBeforeUpdateEmail(targetEmail).awaitResult()

            db.collection(COLLECTION_USERS).document(authUser.uid).update(
                mapOf("recoveryEmailPending" to targetEmail)
            ).awaitResult()

            Result.success(
                "Verification link sent to $targetEmail. Click the link in your inbox (check spam too), then tap Refresh Status. After verification, sign in and reset passwords using $targetEmail."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun resendOwnerVerificationEmail(): Result<String> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val authUser = firebaseAuth.currentUser
            ?: return Result.failure(Exception("You must be signed in."))
        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }
        val currentEmail = authUser.email
        if (currentEmail.isNullOrBlank() || AuthUtils.isSyntheticEmail(currentEmail)) {
            return Result.failure(Exception("Add a real recovery email first before requesting verification."))
        }
        return try {
            authUser.sendEmailVerification().awaitResult()
            Result.success("Verification email resent to $currentEmail. Please check your inbox and spam folder.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun refreshOwnerEmailVerification(): Result<User> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val authUser = firebaseAuth.currentUser
            ?: return Result.failure(Exception("You must be signed in."))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        return try {
            authUser.reload().awaitResult()
            val doc = db.collection(COLLECTION_USERS).document(authUser.uid).get().awaitResult()
            if (!doc.exists()) {
                return Result.failure(Exception("Account profile not found."))
            }
            val synced = syncOwnerVerificationMetadata(authUser, doc.toUser(), db)
            Result.success(synced)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    /**
     * Neutral password reset trigger. NEVER reads Firestore and NEVER reveals
     * whether an account exists or what email is registered.
     */
    suspend fun sendPasswordReset(
        loginIdOrEmailInput: String,
        companyCodeInput: String = ""
    ): Result<Unit> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("Network error: No internet connection [NETWORK_ERROR]. Please check your network and try again."))
        }

        val email = AuthUtils.loginIdToEmail(loginIdOrEmailInput, companyCodeInput)
        return try {
            firebaseAuth.sendPasswordResetEmail(email).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: FirebaseAuthInvalidUserException) {
            // Keep response neutral so account existence is never leaked
            Result.success(Unit)
        } catch (e: FirebaseNetworkException) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        } catch (e: FirebaseAuthException) {
            when (e.errorCode) {
                "ERROR_TOO_MANY_REQUESTS",
                "ERROR_OPERATION_NOT_ALLOWED",
                "ERROR_INVALID_EMAIL",
                "ERROR_NETWORK_REQUEST_FAILED" -> Result.failure(Exception(AuthUtils.mapAuthError(e)))
                // Keep response neutral for non-existence / credential lookup errors
                else -> Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    // --- Operator Provisioning & Reset (Owner Only, Secondary FirebaseApp) ---
    /**
     * Creates an Operator account using a secondary FirebaseApp instance so the
     * currently signed-in Owner stays logged in on the primary FirebaseAuth instance.
     * Passwords are passed ONLY to Firebase Auth and are never stored in Firestore.
     */
    suspend fun createOperatorAccount(
        ownerSchoolId: String,
        ownerCompanyCode: String,
        userName: String,
        mobileNumber: String,
        loginIdInput: String,
        password: String,
        employeeId: String?,
        isActive: Boolean = true,
        mustChangePassword: Boolean = false
    ): Result<User> {
        val primaryAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))

        if (primaryAuth.currentUser == null) {
            return Result.failure(Exception("You must be signed in as Owner to create an Operator."))
        }
        if (ownerSchoolId.isBlank()) {
            return Result.failure(Exception("Missing School ID for Owner account."))
        }
        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Creating an Operator requires internet access."))
        }

        val companyCode = AuthUtils.effectiveCompanyCode(ownerCompanyCode)
        val normalizedLoginId = AuthUtils.normalizeLoginId(loginIdInput)
        val email = AuthUtils.loginIdToEmail(normalizedLoginId, companyCode)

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
                "mustChangePassword" to mustChangePassword,
                "companyCode" to companyCode,
                "schoolId" to ownerSchoolId,
                "createdAt" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            )
            if (!employeeId.isNullOrBlank()) {
                operatorData["employeeId"] = employeeId.trim()
            }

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
                    companyCode = companyCode,
                    employeeId = employeeId?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = now,
                    mustChangePassword = mustChangePassword
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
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

    /**
     * Resets an Operator's access on the Spark plan:
     * 1. Creates a NEW Firebase Auth account with a new Login ID and generated temp password
     *    using a secondary FirebaseApp so the Owner stays logged in.
     * 2. Atomically creates the new Operator profile (mustChangePassword = true) and marks
     *    the old Operator profile inactive (isActive = false). No old data or entries are deleted.
     * 3. Writes an immutable audit log (never contains any password).
     * 4. Returns the temporary password in memory ONLY to be displayed once to the Owner.
     */
    suspend fun resetOperatorAccess(
        owner: User,
        oldOperator: User,
        newLoginIdInput: String
    ): Result<OperatorResetResult> {
        val primaryAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))

        if (primaryAuth.currentUser == null) {
            return Result.failure(Exception("You must be signed in as Owner."))
        }
        if (AuthUtils.isOwnerRole(oldOperator.role) || oldOperator.id == owner.id) {
            return Result.failure(Exception("Cannot reset the Owner account from here."))
        }
        if (oldOperator.id.isBlank()) {
            return Result.failure(Exception("Operator ID is missing."))
        }
        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }

        val idError = AuthUtils.validateOperatorLoginId(newLoginIdInput)
        if (idError != null) {
            return Result.failure(IllegalArgumentException(idError))
        }

        val normalizedNewLoginId = AuthUtils.normalizeLoginId(newLoginIdInput)
        val oldLoginId = oldOperator.loginId.ifBlank { AuthUtils.emailToLoginId(oldOperator.email) }
        if (normalizedNewLoginId.equals(oldLoginId, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Please choose a different Login ID from '$oldLoginId'."))
        }

        val companyCode = owner.effectiveCompanyCode
        val newEmail = AuthUtils.loginIdToEmail(normalizedNewLoginId, companyCode)
        val tempPassword = AuthUtils.generateTempPassword(10)

        val secondaryAuth = try {
            getOrCreateSecondaryAuth()
        } catch (e: Exception) {
            return Result.failure(Exception("Could not initialize account reset: ${e.message}"))
        }

        var createdSecondaryUser: FirebaseUser? = null
        return try {
            val authResult = secondaryAuth.createUserWithEmailAndPassword(newEmail, tempPassword).awaitResult()
            createdSecondaryUser = authResult.user
                ?: return Result.failure(Exception("Failed to create replacement Operator credentials."))

            val newUid = createdSecondaryUser.uid
            val now = System.currentTimeMillis()

            val newOperatorData = hashMapOf<String, Any>(
                "userName" to oldOperator.userName.trim(),
                "mobileNumber" to oldOperator.mobileNumber.trim(),
                "loginId" to normalizedNewLoginId,
                "email" to newEmail,
                "role" to User.ROLE_OPERATOR,
                "isActive" to true,
                "mustChangePassword" to true,
                "previousAccountUid" to oldOperator.id,
                "companyCode" to companyCode,
                "schoolId" to owner.schoolId,
                "createdAt" to now,
                "serverCreatedAt" to FieldValue.serverTimestamp()
            )
            if (!oldOperator.employeeId.isNullOrBlank()) {
                newOperatorData["employeeId"] = oldOperator.employeeId.trim()
            }

            val oldUpdates = mapOf(
                "isActive" to false,
                "replacedByUid" to newUid,
                "deactivatedAt" to now
            )

            val logRef = db.collection(COLLECTION_AUDIT_LOGS).document()
            val auditPayload = AuditLog(
                id = logRef.id,
                schoolId = owner.schoolId,
                companyCode = companyCode,
                entryId = "ACCESS_RESET",
                editedBy = owner.userName.ifBlank { owner.loginId },
                editedByUid = owner.id,
                timestamp = now,
                device = Build.MODEL ?: "Android Device",
                previousValues = "Operator '$oldLoginId' (Active)",
                newValues = "Operator '$oldLoginId' set Inactive; replaced by '$normalizedNewLoginId' (password change required on first login)",
                reason = "Owner reset Operator access"
            ).toMap()

            val batch = db.batch()
            batch.set(db.collection(COLLECTION_USERS).document(newUid), newOperatorData)
            batch.update(db.collection(COLLECTION_USERS).document(oldOperator.id), oldUpdates)
            batch.set(logRef, auditPayload)
            batch.commit().awaitResult()

            val newUser = User(
                id = newUid,
                userName = oldOperator.userName.trim(),
                mobileNumber = oldOperator.mobileNumber.trim(),
                loginId = normalizedNewLoginId,
                email = newEmail,
                role = User.ROLE_OPERATOR,
                isActive = true,
                schoolId = owner.schoolId,
                companyCode = companyCode,
                employeeId = oldOperator.employeeId?.trim()?.takeIf { it.isNotEmpty() },
                createdAt = now,
                mustChangePassword = true,
                previousAccountUid = oldOperator.id
            )

            Result.success(OperatorResetResult(newUser, tempPassword))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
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

    /**
     * Completes an Operator's mandatory password change after logging in with a temporary password.
     * Passwords are passed ONLY to Firebase Auth and never written to Firestore.
     */
    suspend fun completeForcedPasswordChange(
        currentUser: User,
        currentTempPassword: String,
        newPassword: String
    ): Result<User> {
        val firebaseAuth = auth ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        val authUser = firebaseAuth.currentUser
            ?: return Result.failure(Exception("You must be signed in to update your password."))

        if (!AuthUtils.isOnline(appContext)) {
            return Result.failure(Exception("No internet connection. Please check your network and try again."))
        }
        if (currentTempPassword.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter your temporary password."))
        }
        if (newPassword.length < AuthUtils.MIN_PASSWORD_LENGTH) {
            return Result.failure(
                IllegalArgumentException("New password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters.")
            )
        }
        if (newPassword == currentTempPassword) {
            return Result.failure(IllegalArgumentException("New password must be different from your temporary password."))
        }

        val authEmail = authUser.email
            ?: return Result.failure(Exception("Could not determine account email."))

        return try {
            val credential = EmailAuthProvider.getCredential(authEmail, currentTempPassword)
            authUser.reauthenticate(credential).awaitResult()
            authUser.updatePassword(newPassword).awaitResult()

            db.collection(COLLECTION_USERS).document(authUser.uid).update(
                mapOf(
                    "mustChangePassword" to false,
                    "passwordChangedAt" to FieldValue.serverTimestamp()
                )
            ).awaitResult()

            Result.success(currentUser.copy(mustChangePassword = false))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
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

    fun observeUsers(
        schoolId: String,
        companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE
    ): Flow<List<User>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        val normalizedCompany = AuthUtils.effectiveCompanyCode(companyCode)
        return callbackFlow {
            val registration: ListenerRegistration = db.collection(COLLECTION_USERS)
                .whereEqualTo("schoolId", schoolId)
                .whereEqualTo("companyCode", normalizedCompany)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.map { it.toUser() }
                        ?.sortedWith(
                            compareBy(
                                { !AuthUtils.isOwnerRole(it.role) },
                                { !it.isActive },
                                { it.userName.lowercase() }
                            )
                        )
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeBuses(
        schoolId: String,
        companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE
    ): Flow<List<Bus>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        val normalizedCompany = AuthUtils.effectiveCompanyCode(companyCode)
        return callbackFlow {
            val registration = db.collection(COLLECTION_BUSES)
                .whereEqualTo("schoolId", schoolId)
                .whereEqualTo("companyCode", normalizedCompany)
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

    fun observeActiveBuses(
        schoolId: String,
        companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE
    ): Flow<List<Bus>> {
        return observeBuses(schoolId, companyCode).map { list -> list.filter { it.isActive } }
    }

    fun observeEntries(
        schoolId: String,
        companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE
    ): Flow<List<DieselEntry>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        val normalizedCompany = AuthUtils.effectiveCompanyCode(companyCode)
        return callbackFlow {
            val registration = db.collection(COLLECTION_ENTRIES)
                .whereEqualTo("schoolId", schoolId)
                .whereEqualTo("companyCode", normalizedCompany)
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

    fun observeAuditLogs(
        schoolId: String,
        companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE
    ): Flow<List<AuditLog>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        val normalizedCompany = AuthUtils.effectiveCompanyCode(companyCode)
        return callbackFlow {
            val registration = db.collection(COLLECTION_AUDIT_LOGS)
                .whereEqualTo("schoolId", schoolId)
                .whereEqualTo("companyCode", normalizedCompany)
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        if (user.id.isBlank()) return Result.failure(IllegalArgumentException("User ID is missing."))
        return try {
            val updates = hashMapOf<String, Any>(
                "userName" to user.userName.trim(),
                "mobileNumber" to user.mobileNumber.trim(),
                "isActive" to user.isActive
            )
            val cleanEmpId = user.employeeId?.trim()
            if (!cleanEmpId.isNullOrEmpty()) {
                updates["employeeId"] = cleanEmpId
            } else {
                updates["employeeId"] = FieldValue.delete()
            }
            db.collection(COLLECTION_USERS).document(user.id).update(updates).awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun deleteUserProfile(user: User): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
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

    // --- Custom Fuel Types ---
    fun observeCustomFuelTypes(
        schoolId: String,
        companyCode: String = CompanyDefaults.DEFAULT_COMPANY_CODE
    ): Flow<List<CustomFuelType>> {
        val db = firestore ?: return emptyFlow()
        if (schoolId.isBlank()) return emptyFlow()
        val normalizedCompany = AuthUtils.effectiveCompanyCode(companyCode)
        return callbackFlow {
            val registration = db.collection(COLLECTION_FUEL_TYPES)
                .whereEqualTo("schoolId", schoolId)
                .whereEqualTo("companyCode", normalizedCompany)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents
                        ?.map { it.toCustomFuelType() }
                        ?.filter { it.name.isNotBlank() }
                        ?.sortedBy { it.name.lowercase() }
                        ?: emptyList()
                    trySend(list)
                }
            awaitClose { registration.remove() }
        }
    }

    suspend fun insertCustomFuelType(fuelType: CustomFuelType): Result<String> {
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        return try {
            val docRef = db.collection(COLLECTION_FUEL_TYPES).document()
            val payload = fuelType.copy(id = docRef.id).toMap()
            docRef.set(payload).awaitResult()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    suspend fun deleteCustomFuelType(fuelType: CustomFuelType): Result<Unit> {
        val db = firestore ?: return Result.failure(IllegalStateException(getInitErrorMessage()))
        if (fuelType.id.isBlank()) return Result.failure(IllegalArgumentException("Fuel type ID is missing."))
        return try {
            db.collection(COLLECTION_FUEL_TYPES).document(fuelType.id).delete().awaitResult()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(Exception(AuthUtils.mapAuthError(e)))
        }
    }

    // --- Safe Document Mappers ---
    private fun DocumentSnapshot.effectiveDocCompanyCode(): String {
        return getString("companyCode")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            ?: CompanyDefaults.DEFAULT_COMPANY_CODE
    }

    private fun DocumentSnapshot.toCompany(): Company = Company(
        id = id,
        companyCode = getString("companyCode")?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: id,
        name = getString("name") ?: "",
        ownerUid = getString("ownerUid") ?: "",
        schoolId = getString("schoolId") ?: "",
        isActive = getBoolean("isActive") ?: false,
        createdAt = getTimestamp("createdAt")?.toDate()?.time
            ?: (get("createdAt") as? Number)?.toLong()
            ?: 0L
    )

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
            companyCode = effectiveDocCompanyCode(),
            ownerId = getString("ownerId"),
            employeeId = getString("employeeId"),
            createdAt = (get("createdAt") as? Number)?.toLong() ?: 0L,
            recoveryEmail = getString("recoveryEmail"),
            recoveryEmailPending = getString("recoveryEmailPending"),
            recoveryEmailVerified = getBoolean("recoveryEmailVerified") ?: false,
            mustChangePassword = getBoolean("mustChangePassword") ?: false,
            previousAccountUid = getString("previousAccountUid"),
            replacedByUid = getString("replacedByUid"),
            deactivatedAt = (get("deactivatedAt") as? Number)?.toLong()
        )
    }

    private fun DocumentSnapshot.toBus(): Bus = Bus(
        id = id,
        schoolId = getString("schoolId") ?: "",
        companyCode = effectiveDocCompanyCode(),
        busNumber = getString("busNumber") ?: "",
        registrationNumber = getString("registrationNumber") ?: "",
        route = getString("route") ?: "",
        driverName = getString("driverName") ?: "",
        driverMobile = getString("driverMobile") ?: "",
        capacity = (get("capacity") as? Number)?.toInt() ?: 40,
        isActive = getBoolean("isActive") ?: getBoolean("active") ?: true
    )

    private fun DocumentSnapshot.toDieselEntry(): DieselEntry {
        val rawFuelType = getString("fuelType")
        val normalizedFuelType = FuelTypeCatalog.normalizeFuelType(rawFuelType)
        val rawUnit = getString("fuelUnit")?.trim()?.takeIf { it.isNotEmpty() }
        return DieselEntry(
            id = id,
            schoolId = getString("schoolId") ?: "",
            companyCode = effectiveDocCompanyCode(),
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
            isLocked = getBoolean("isLocked") ?: getBoolean("locked") ?: false,
            fuelType = normalizedFuelType,
            fuelUnit = rawUnit
        )
    }

    private fun DocumentSnapshot.toCustomFuelType(): CustomFuelType = CustomFuelType(
        id = id,
        schoolId = getString("schoolId") ?: "",
        companyCode = effectiveDocCompanyCode(),
        name = getString("name") ?: "",
        unit = FuelTypeCatalog.normalizeUnit(getString("unit")),
        createdByUid = getString("createdByUid") ?: "",
        createdAt = (get("createdAt") as? Number)?.toLong() ?: 0L
    )

    private fun DocumentSnapshot.toAuditLog(): AuditLog = AuditLog(
        id = id,
        schoolId = getString("schoolId") ?: "",
        companyCode = effectiveDocCompanyCode(),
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
        "companyCode" to effectiveCompanyCode,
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
            "companyCode" to effectiveCompanyCode,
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
            "isLocked" to isLocked,
            "fuelType" to FuelTypeCatalog.normalizeFuelType(fuelType)
        )
        if (!gpsLocation.isNullOrBlank()) {
            map["gpsLocation"] = gpsLocation
        }
        if (!fuelUnit.isNullOrBlank()) {
            map["fuelUnit"] = FuelTypeCatalog.normalizeUnit(fuelUnit)
        }
        return map
    }

    private fun CustomFuelType.toMap(): Map<String, Any> = hashMapOf(
        "schoolId" to schoolId,
        "companyCode" to effectiveCompanyCode,
        "name" to name.trim(),
        "unit" to FuelTypeCatalog.normalizeUnit(unit),
        "createdByUid" to createdByUid,
        "createdAt" to createdAt
    )

    private fun AuditLog.toMap(): Map<String, Any> = hashMapOf(
        "schoolId" to schoolId,
        "companyCode" to effectiveCompanyCode,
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
        private const val TAG = "AppRepository"
        private const val SECONDARY_APP_NAME = "operator_provisioning_app"

        const val COLLECTION_APP_CONFIG = "app_config"
        const val DOC_SETUP = "setup"
        const val COLLECTION_COMPANIES = "companies"
        const val COLLECTION_USERS = "users"
        const val COLLECTION_BUSES = "buses"
        const val COLLECTION_ENTRIES = "diesel_entries"
        const val COLLECTION_AUDIT_LOGS = "audit_logs"
        const val COLLECTION_FUEL_TYPES = "fuel_types"
    }
}
