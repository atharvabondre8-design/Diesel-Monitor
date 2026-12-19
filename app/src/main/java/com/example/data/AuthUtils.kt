package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.net.UnknownHostException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object AuthUtils {
    const val LOGIN_EMAIL_DOMAIN = "dieselmonitor.app"
    const val MIN_PASSWORD_LENGTH = 6

    private val LOGIN_ID_REGEX = Regex("^[a-z0-9._-]{3,32}$")

    fun normalizeLoginId(input: String): String {
        val trimmed = input.trim().lowercase()
        return if (trimmed.endsWith("@$LOGIN_EMAIL_DOMAIN")) {
            trimmed.removeSuffix("@$LOGIN_EMAIL_DOMAIN")
        } else {
            trimmed
        }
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
                "Enter a valid Login ID (e.g. owner or op1)."
            }
        }
        if (normalized.length < 3) return "Login ID must be at least 3 characters."
        if (!LOGIN_ID_REGEX.matches(normalized)) {
            return "Use only letters, numbers, dots, underscores, or hyphens (no spaces)."
        }
        return null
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
            is FirebaseAuthInvalidUserException -> {
                when (throwable.errorCode) {
                    "ERROR_USER_DISABLED" -> "This account has been disabled. Please contact the Owner."
                    else -> "User not found. Please check your Login ID."
                }
            }
            is FirebaseAuthInvalidCredentialsException -> {
                when (throwable.errorCode) {
                    "ERROR_WRONG_PASSWORD" -> "Incorrect password. Please try again."
                    "ERROR_INVALID_EMAIL" -> "Invalid Login ID format. Avoid spaces or special symbols."
                    // Newer Firebase Auth SDKs return ERROR_INVALID_CREDENTIAL for wrong password or unknown user
                    else -> "Incorrect Login ID or password. Please check your credentials and try again."
                }
            }
            is FirebaseAuthWeakPasswordException ->
                "Password is too weak. Please use at least $MIN_PASSWORD_LENGTH characters."
            is FirebaseAuthUserCollisionException ->
                "This Login ID is already registered. Please choose a different Login ID."
            is FirebaseAuthException -> {
                when (throwable.errorCode) {
                    "ERROR_WRONG_PASSWORD" -> "Incorrect password. Please try again."
                    "ERROR_USER_NOT_FOUND" -> "User not found. Please check your Login ID."
                    "ERROR_USER_DISABLED" -> "This account has been disabled. Please contact the Owner."
                    "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment and try again."
                    "ERROR_OPERATION_NOT_ALLOWED" ->
                        "Email/Password sign-in is not enabled in Firebase Console."
                    "ERROR_NETWORK_REQUEST_FAILED" ->
                        "No internet connection. Please check your network and try again."
                    "ERROR_INVALID_CREDENTIAL" ->
                        "Incorrect Login ID or password. Please check your credentials and try again."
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
