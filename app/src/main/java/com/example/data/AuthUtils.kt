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
    const val MIN_PASSWORD_LENGTH = 6

    private val LOGIN_ID_REGEX = Regex("^[a-z0-9._-]{3,32}$")
    private val TEMP_UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ"
    private val TEMP_LOWER = "abcdefghijkmnopqrstuvwxyz"
    private val TEMP_DIGITS = "23456789"
    private val TEMP_ALL = TEMP_UPPER + TEMP_LOWER + TEMP_DIGITS
    private val secureRandom = SecureRandom()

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

    fun loginIdToEmail(input: String): String {
        val normalized = normalizeLoginId(input)
        return if (normalized.contains("@")) {
            normalized
        } else {
            "$normalized@$LOGIN_EMAIL_DOMAIN"
        }
    }

    fun emailToLoginId(email: String): String {
        val lower = email.trim().lowercase()
        return if (lower.endsWith("@$LOGIN_EMAIL_DOMAIN")) {
            lower.removeSuffix("@$LOGIN_EMAIL_DOMAIN")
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
        return when (throwable) {
            is FirebaseNetworkException, is UnknownHostException ->
                "No internet connection. Please check your network and try again."
            is FirebaseAuthRecentLoginRequiredException ->
                "For security, please enter your current password or sign in again and retry."
            is FirebaseAuthInvalidUserException -> {
                when (throwable.errorCode) {
                    "ERROR_USER_DISABLED" -> "This account has been disabled. Please contact the Owner."
                    else -> "User not found. Please check your Login ID."
                }
            }
            is FirebaseAuthInvalidCredentialsException -> {
                when (throwable.errorCode) {
                    "ERROR_WRONG_PASSWORD" -> "Incorrect password. Please try again."
                    "ERROR_INVALID_EMAIL" -> "Invalid email or Login ID format."
                    // Newer Firebase Auth SDKs return ERROR_INVALID_CREDENTIAL for wrong password or unknown user
                    else -> "Incorrect Login ID/email or password. Please check your credentials and try again."
                }
            }
            is FirebaseAuthWeakPasswordException ->
                "Password is too weak. Please use at least $MIN_PASSWORD_LENGTH characters."
            is FirebaseAuthUserCollisionException ->
                "This Login ID or email is already registered. Please choose a different one."
            is FirebaseAuthException -> {
                when (throwable.errorCode) {
                    "ERROR_WRONG_PASSWORD" -> "Incorrect password. Please try again."
                    "ERROR_USER_NOT_FOUND" -> "User not found. Please check your Login ID."
                    "ERROR_USER_DISABLED" -> "This account has been disabled. Please contact the Owner."
                    "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment and try again."
                    "ERROR_OPERATION_NOT_ALLOWED" ->
                        "Email/Password sign-in is not enabled in Firebase Console."
                    "ERROR_REQUIRES_RECENT_LOGIN" ->
                        "For security, please re-enter your current password or sign in again and retry."
                    "ERROR_EMAIL_ALREADY_IN_USE", "ERROR_CREDENTIAL_ALREADY_IN_USE" ->
                        "This email address is already linked to another account."
                    "ERROR_NETWORK_REQUEST_FAILED" ->
                        "No internet connection. Please check your network and try again."
                    "ERROR_INVALID_CREDENTIAL" ->
                        "Incorrect Login ID/email or password. Please check your credentials and try again."
                    "ERROR_INVALID_EMAIL" ->
                        "Invalid email address format. Please check and try again."
                    else -> throwable.localizedMessage ?: "Authentication failed. Please try again."
                }
            }
            is FirebaseFirestoreException -> {
                when (throwable.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                        "Access denied by database rules. Ensure your account is active and Firestore rules are published."
                    FirebaseFirestoreException.Code.UNAVAILABLE ->
                        "No internet connection or Firebase service is temporarily unavailable."
                    FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                        "Request timed out. Please check your internet connection and try again."
                    else -> throwable.localizedMessage ?: "Cloud database error. Please try again."
                }
            }
            else -> {
                val msg = throwable.message ?: ""
                when {
                    msg.contains("network", ignoreCase = true) ||
                        msg.contains("offline", ignoreCase = true) ||
                        msg.contains("unable to resolve host", ignoreCase = true) ->
                        "No internet connection. Please check your network and try again."
                    msg.isNotBlank() -> msg
                    else -> "Something went wrong. Please try again."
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
