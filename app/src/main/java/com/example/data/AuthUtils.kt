package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.UnknownHostException
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object AuthUtils {
    const val LOGIN_EMAIL_DOMAIN = "dieselmonitor.app"
    const val COMPANY_LOGIN_SEPARATOR = "--"
    const val MIN_PASSWORD_LENGTH = 6

    private val LOGIN_ID_REGEX = Regex("^[a-z0-9._-]{3,32}$")
    private val COMPANY_CODE_REGEX = Regex("^[a-z0-9][a-z0-9._-]{1,23}$")
    private val TEMP_UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private val TEMP_LOWER = "abcdefghijkmnopqrstuvwxyz"
    private val TEMP_DIGITS = "23456789"
    private val TEMP_ALL = TEMP_UPPER + TEMP_LOWER + TEMP_DIGITS
    private val secureRandom = SecureRandom()

    fun normalizeCompanyCode(input: String?): String {
        return input?.trim()?.lowercase().orEmpty()
    }

    fun effectiveCompanyCode(raw: String?): String {
        val normalized = normalizeCompanyCode(raw)
        return normalized.ifEmpty { CompanyDefaults.DEFAULT_COMPANY_CODE }
    }

    fun validateCompanyCode(input: String?, required: Boolean = true, allowDefault: Boolean = false): String? {
        val normalized = normalizeCompanyCode(input)
        if (normalized.isEmpty()) {
            return if (required) "Company Code is required." else null
        }
        if (normalized == CompanyDefaults.DEFAULT_COMPANY_CODE && !allowDefault) {
            return "'default' is reserved for the existing company. Please choose another Company Code."
        }
        if (normalized.length < 2 || normalized.length > 24) {
            return "Company Code must be 2 to 24 characters."
        }
        if (normalized.contains(COMPANY_LOGIN_SEPARATOR)) {
            return "Company Code cannot contain '--'."
        }
        if (!COMPANY_CODE_REGEX.matches(normalized)) {
            return "Use only letters, numbers, dots, underscores, or hyphens (start with a letter or number)."
        }
        return null
    }

    fun normalizeLoginId(input: String): String {
        val trimmed = input.trim().lowercase()
        return if (trimmed.endsWith("@$LOGIN_EMAIL_DOMAIN")) {
            trimmed.removeSuffix("@$LOGIN_EMAIL_DOMAIN")
        } else {
            trimmed
        }
    }

    fun isSyntheticEmail(email: String?): Boolean {
        if (email.isNullOrBlank()) return false
        return email.trim().lowercase().endsWith("@$LOGIN_EMAIL_DOMAIN")
    }

    /**
     * Converts a Login ID (plus optional Company Code) into the Firebase Auth email.
     * - If input already contains '@', it is used directly (e.g. verified Owner real email).
     * - Blank / "default" company keeps legacy `<loginId>@dieselmonitor.app` format untouched.
     * - Any other company produces `<loginId>--<companyCode>@dieselmonitor.app`.
     */
    fun loginIdToEmail(input: String, companyCode: String? = null): String {
        val normalized = normalizeLoginId(input)
        if (normalized.contains("@")) {
            return normalized
        }
        val cleanCompany = normalizeCompanyCode(companyCode)
        return if (cleanCompany.isEmpty() || cleanCompany == CompanyDefaults.DEFAULT_COMPANY_CODE) {
            "$normalized@$LOGIN_EMAIL_DOMAIN"
        } else {
            "$normalized$COMPANY_LOGIN_SEPARATOR$cleanCompany@$LOGIN_EMAIL_DOMAIN"
        }
    }

    fun emailToLoginId(email: String): String {
        val lower = email.trim().lowercase()
        return if (lower.endsWith("@$LOGIN_EMAIL_DOMAIN")) {
            lower.removeSuffix("@$LOGIN_EMAIL_DOMAIN").substringBefore(COMPANY_LOGIN_SEPARATOR)
        } else {
            lower
        }
    }

    fun validateLoginId(input: String): String? {
        val normalized = normalizeLoginId(input)
        if (normalized.isBlank()) return "Login ID is required."
        if (normalized.contains("@")) {
            return if (android.util.Patterns.EMAIL_ADDRESS.matcher(normalized).matches()) {
                null
            } else {
                "Enter a valid Login ID or email address."
            }
        }
        if (normalized.length < 3) return "Login ID must be at least 3 characters."
        if (normalized.contains(COMPANY_LOGIN_SEPARATOR)) {
            return "Login ID cannot contain '--'."
        }
        if (!LOGIN_ID_REGEX.matches(normalized)) {
            return "Use only letters, numbers, dots, underscores, or hyphens (no spaces)."
        }
        return null
    }

    fun validateOperatorLoginId(input: String): String? {
        val normalized = normalizeLoginId(input)
        if (normalized.isBlank()) return "Login ID is required."
        if (normalized.contains("@")) {
            return "Use a simple Login ID without '@' (e.g. op2)."
        }
        if (normalized.length < 3) return "Login ID must be at least 3 characters."
        if (normalized.contains(COMPANY_LOGIN_SEPARATOR)) {
            return "Login ID cannot contain '--'."
        }
        if (!LOGIN_ID_REGEX.matches(normalized)) {
            return "Use only letters, numbers, dots, underscores, or hyphens (no spaces)."
        }
        return null
    }

    fun validateRealEmail(input: String): String? {
        val trimmed = input.trim().lowercase()
        if (trimmed.isBlank()) return "A real email address is required for account recovery."
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()) {
            return "Please enter a valid email address."
        }
        if (isSyntheticEmail(trimmed)) {
            return "Please enter a real email address you can open, not @$LOGIN_EMAIL_DOMAIN."
        }
        return null
    }

    fun generateTempPassword(length: Int = 10): String {
        val safeLen = length.coerceAtLeast(8)
        val chars = CharArray(safeLen)
        // Guarantee mix of upper, lower, and digit
        chars[0] = TEMP_UPPER[secureRandom.nextInt(TEMP_UPPER.length)]
        chars[1] = TEMP_LOWER[secureRandom.nextInt(TEMP_LOWER.length)]
        chars[2] = TEMP_DIGITS[secureRandom.nextInt(TEMP_DIGITS.length)]
        for (i in 3 until safeLen) {
            chars[i] = TEMP_ALL[secureRandom.nextInt(TEMP_ALL.length)]
        }
        // Fisher-Yates shuffle
        for (i in chars.lastIndex downTo 1) {
            val j = secureRandom.nextInt(i + 1)
            val tmp = chars[i]
            chars[i] = chars[j]
            chars[j] = tmp
        }
        return String(chars)
    }

    fun suggestResetLoginId(currentLoginId: String): String {
        val clean = normalizeLoginId(currentLoginId)
            .substringBefore("@")
            .replace(Regex("-r[0-9a-z]{2,4}$"), "")
            .replace(Regex("[^a-z0-9._-]"), "")
            .ifBlank { "op" }
        val suffix = (1..3).map { TEMP_DIGITS[secureRandom.nextInt(TEMP_DIGITS.length)] }.joinToString("")
        val maxBase = (32 - 5).coerceAtLeast(3)
        return "${clean.take(maxBase)}-r$suffix"
    }

    fun isOwnerRole(role: String?): Boolean {
        return role.equals(User.ROLE_OWNER, ignoreCase = true) || role.equals("Admin", ignoreCase = true)
    }

    fun displayRole(role: String?): String {
        return if (isOwnerRole(role)) User.ROLE_OWNER else User.ROLE_OPERATOR
    }

    fun isOnline(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun mapAuthError(throwable: Throwable): String {
        val rawDetail = (throwable.localizedMessage ?: throwable.message)?.trim().orEmpty()
        fun withDetail(label: String, code: String? = null): String {
            val codeTag = if (!code.isNullOrBlank()) " [$code]" else ""
            return if (rawDetail.isNotBlank()) "$label$codeTag: $rawDetail" else "$label$codeTag"
        }

        return when (throwable) {
            is FirebaseNetworkException, is UnknownHostException ->
                withDetail("Network error (no internet connection)", "NETWORK_ERROR")
            is FirebaseAuthRecentLoginRequiredException ->
                withDetail("Recent sign-in required — please re-enter your current password", throwable.errorCode)
            is FirebaseAuthInvalidUserException -> {
                when (throwable.errorCode) {
                    "ERROR_USER_DISABLED" ->
                        withDetail("Account disabled — contact the Owner", throwable.errorCode)
                    else ->
                        withDetail("User not found — check your Login ID or email", throwable.errorCode)
                }
            }
            is FirebaseAuthInvalidCredentialsException -> {
                when (throwable.errorCode) {
                    "ERROR_WRONG_PASSWORD" ->
                        withDetail("Wrong password", throwable.errorCode)
                    "ERROR_INVALID_EMAIL" ->
                        withDetail("Invalid email or Login ID format", throwable.errorCode)
                    else ->
                        withDetail("Incorrect Login ID/email or password", throwable.errorCode)
                }
            }
            is FirebaseAuthWeakPasswordException ->
                withDetail("Password is too weak (minimum $MIN_PASSWORD_LENGTH characters)", throwable.errorCode)
            is FirebaseAuthUserCollisionException ->
                withDetail("Login ID or email is already registered", throwable.errorCode)
            is FirebaseAuthException -> {
                when (throwable.errorCode) {
                    "ERROR_WRONG_PASSWORD" -> withDetail("Wrong password", throwable.errorCode)
                    "ERROR_USER_NOT_FOUND" -> withDetail("User not found", throwable.errorCode)
                    "ERROR_USER_DISABLED" -> withDetail("Account disabled", throwable.errorCode)
                    "ERROR_TOO_MANY_REQUESTS" -> withDetail("Too many attempts — wait a moment and retry", throwable.errorCode)
                    "ERROR_OPERATION_NOT_ALLOWED" ->
                        withDetail("Email/Password sign-in provider is disabled in Firebase Console", throwable.errorCode)
                    "ERROR_REQUIRES_RECENT_LOGIN" ->
                        withDetail("Recent sign-in required — re-enter your current password", throwable.errorCode)
                    "ERROR_EMAIL_ALREADY_IN_USE", "ERROR_CREDENTIAL_ALREADY_IN_USE" ->
                        withDetail("Email address is already linked to another account", throwable.errorCode)
                    "ERROR_NETWORK_REQUEST_FAILED" ->
                        withDetail("Network error (no internet connection)", throwable.errorCode)
                    "ERROR_INVALID_CREDENTIAL" ->
                        withDetail("Incorrect Login ID/email or password", throwable.errorCode)
                    "ERROR_INVALID_EMAIL" ->
                        withDetail("Invalid email address format", throwable.errorCode)
                    else -> withDetail("Firebase Auth error", throwable.errorCode)
                }
            }
            is FirebaseFirestoreException -> {
                when (throwable.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        withDetail("Permission denied by Firestore rules", throwable.code.name)
                    FirebaseFirestoreException.Code.UNAVAILABLE ->
                        withDetail("Network error or Firestore temporarily unavailable", throwable.code.name)
                    FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                        withDetail("Request timed out", throwable.code.name)
                    else -> withDetail("Firestore error", throwable.code.name)
                }
            }
            else -> {
                when {
                    rawDetail.contains("network", ignoreCase = true) ||
                        rawDetail.contains("offline", ignoreCase = true) ||
                        rawDetail.contains("unable to resolve host", ignoreCase = true) ->
                        withDetail("Network error", "NETWORK_ERROR")
                    rawDetail.isNotBlank() ->
                        "${throwable::class.java.simpleName}: $rawDetail"
                    else ->
                        "${throwable::class.java.simpleName}: Unknown error"
                }
            }
        }
    }
}

suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exception ->
        if (cont.isActive) cont.resumeWithException(exception)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
