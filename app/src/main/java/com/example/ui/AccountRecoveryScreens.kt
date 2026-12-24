package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.AuthUtils
import com.example.data.OperatorResetResult
import com.example.data.User

private fun copyText(context: Context, label: String, value: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    cm?.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
}

// --- 1. FORGOT PASSWORD DIALOG (Owner Self-Service, Neutral Response) ---
@Composable
fun ForgotPasswordDialog(
    initialInput: String,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (String, onNeutralSent: () -> Unit, onError: (String) -> Unit) -> Unit,
    initialCompanyCode: String = "",
    onSubmitWithCompany: ((loginIdOrEmail: String, companyCode: String, onNeutralSent: () -> Unit, onError: (String) -> Unit) -> Unit)? = null
) {
    var companyCode by remember { mutableStateOf(initialCompanyCode) }
    var input by remember { mutableStateOf(initialInput) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var sentMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = { Text("Owner Password Reset") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sentMessage != null) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Filled.MarkEmailRead,
                                contentDescription = "Reset requested",
                                tint = Color(0xFF2E7D32)
                            )
                            Text(
                                text = sentMessage ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF1B5E20)
                            )
                        }
                    }
                    Text(
                        text = "Tip: If you linked a real recovery email, use that email address here. Operators cannot reset passwords here — please contact your Owner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        text = "Enter your Owner Login ID or registered recovery email. We will send a reset link if the account exists.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = companyCode,
                        onValueChange = {
                            companyCode = it.lowercase()
                            errorMsg = null
                        },
                        label = { Text("Company Code (blank for default)") },
                        leadingIcon = { Icon(Icons.Filled.Business, contentDescription = null) },
                        singleLine = true,
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_password_company_input")
                    )
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            errorMsg = null
                        },
                        label = { Text("Owner Login ID or Email") },
                        leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                        isError = errorMsg != null,
                        supportingText = errorMsg?.let { { Text(it) } },
                        singleLine = true,
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("forgot_password_input")
                    )
                    Text(
                        text = "For privacy, no email addresses are ever shown here. If you added a real recovery email, enter that email address. Operators must contact their Owner.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (sentMessage != null) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("forgot_password_done_button")
                ) {
                    Text("Done")
                }
            } else {
                Button(
                    onClick = {
                        val trimmed = input.trim()
                        val err = AuthUtils.validateLoginId(trimmed)
                        if (err != null) {
                            errorMsg = err
                            return@Button
                        }
                        val onNeutral = {
                            sentMessage = "If this account exists, a reset link was sent to the registered email."
                        }
                        val onErr: (String) -> Unit = { msg -> errorMsg = msg }
                        if (onSubmitWithCompany != null) {
                            onSubmitWithCompany(trimmed, companyCode.trim(), onNeutral, onErr)
                        } else {
                            onSubmit(trimmed, onNeutral, onErr)
                        }
                    },
                    enabled = !isLoading,
                    modifier = Modifier.testTag("forgot_password_send_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text("Send Reset Link")
                }
            }
        },
        dismissButton = {
            if (sentMessage == null) {
                TextButton(onClick = onDismiss, enabled = !isLoading) {
                    Text("Cancel")
                }
            }
        }
    )
}

// --- 2. OWNER ACCOUNT RECOVERY SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerAccountRecoveryScreen(
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val currentUser by viewModel.currentUser.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    var newRecoveryEmail by remember { mutableStateOf("") }
    var currentPassword by remember { mutableStateOf("") }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isErrorBanner by remember { mutableStateOf(false) }

    val authEmail = viewModel.getCurrentAuthEmail() ?: currentUser?.email ?: ""
    val hasRealAuthEmail = authEmail.isNotBlank() && !AuthUtils.isSyntheticEmail(authEmail)
    val isVerified = currentUser?.recoveryEmailVerified == true && hasRealAuthEmail
    val pendingEmail = currentUser?.recoveryEmailPending

    BackHandler { onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Owner Account Recovery") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Current Status Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        isVerified -> Color(0xFFE8F5E9)
                        hasRealAuthEmail || !pendingEmail.isNullOrBlank() -> Color(0xFFFFF8E1)
                        else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                isVerified -> Icons.Filled.VerifiedUser
                                else -> Icons.Filled.Warning
                            },
                            contentDescription = "Recovery Status",
                            tint = when {
                                isVerified -> Color(0xFF2E7D32)
                                hasRealAuthEmail || !pendingEmail.isNullOrBlank() -> Color(0xFFF57F17)
                                else -> MaterialTheme.colorScheme.error
                            }
                        )
                        Text(
                            text = when {
                                isVerified -> "Recovery Email Verified"
                                !pendingEmail.isNullOrBlank() -> "Verification Pending"
                                hasRealAuthEmail -> "Email Not Verified Yet"
                                else -> "No Recovery Email Linked"
                            },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Text(
                        text = "Display Login ID: ${currentUser?.loginId ?: ""}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Current Sign-In Email: $authEmail",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!pendingEmail.isNullOrBlank()) {
                        Text(
                            text = "Pending verification: $pendingEmail — open the link sent to this inbox, then tap Refresh Status.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE65100)
                        )
                    } else if (!hasRealAuthEmail) {
                        Text(
                            text = "Your account currently uses an internal placeholder email that cannot receive password reset links. Add a real email below without recreating your account.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (isVerified) {
                        Text(
                            text = "You can sign in and use \"Forgot password?\" with $authEmail.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF1B5E20)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                viewModel.refreshOwnerEmailVerification { updated, err ->
                                    if (err != null) {
                                        isErrorBanner = true
                                        statusMessage = err
                                    } else {
                                        isErrorBanner = false
                                        statusMessage = if (updated?.recoveryEmailVerified == true) {
                                            "Verified! Your recovery email (${updated.email}) is active."
                                        } else {
                                            "Still waiting for email verification. Check your inbox (and spam folder)."
                                        }
                                    }
                                }
                            },
                            enabled = !isLoading,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("owner_recovery_refresh_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Refresh Status")
                        }
                        if (hasRealAuthEmail && !isVerified) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.resendOwnerVerificationEmail(
                                        onSuccess = { msg ->
                                            isErrorBanner = false
                                            statusMessage = msg
                                        },
                                        onError = { err ->
                                            isErrorBanner = true
                                            statusMessage = err
                                        }
                                    )
                                },
                                enabled = !isLoading,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Resend Link")
                            }
                        }
                    }
                }
            }

            if (statusMessage != null) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isErrorBanner) MaterialTheme.colorScheme.errorContainer
                        else Color(0xFFE8F5E9)
                    )
                ) {
                    Text(
                        text = statusMessage ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErrorBanner) MaterialTheme.colorScheme.onErrorContainer
                        else Color(0xFF1B5E20),
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Add / Update Recovery Email Form
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = if (hasRealAuthEmail) "Update Recovery Email" else "Add Recovery Email",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Your account ID, buses, fuel entries, and Operators stay completely untouched. Firebase will send a verification link to confirm the new email.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = newRecoveryEmail,
                        onValueChange = {
                            newRecoveryEmail = it
                            emailError = null
                        },
                        label = { Text("Real Recovery Email") },
                        leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                        isError = emailError != null,
                        supportingText = emailError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("owner_recovery_email_input")
                    )

                    OutlinedTextField(
                        value = currentPassword,
                        onValueChange = {
                            currentPassword = it
                            passwordError = null
                        },
                        label = { Text("Current Password (to confirm)") },
                        leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                        visualTransformation = PasswordVisualTransformation(),
                        isError = passwordError != null,
                        supportingText = passwordError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("owner_recovery_password_input")
                    )

                    Button(
                        onClick = {
                            emailError = AuthUtils.validateRealEmail(newRecoveryEmail)
                            passwordError = if (currentPassword.isBlank()) "Enter your current password." else null
                            if (emailError != null || passwordError != null) return@Button

                            viewModel.requestOwnerRecoveryEmail(
                                newEmail = newRecoveryEmail.trim(),
                                currentPassword = currentPassword,
                                onSuccess = { msg ->
                                    isErrorBanner = false
                                    statusMessage = msg
                                    currentPassword = ""
                                    Toast.makeText(context, "Verification link sent!", Toast.LENGTH_LONG).show()
                                },
                                onError = { err ->
                                    isErrorBanner = true
                                    statusMessage = err
                                }
                            )
                        },
                        enabled = !isLoading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("owner_recovery_send_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sending Verification...")
                        } else {
                            Text("Send Verification Link")
                        }
                    }

                    Text(
                        text = "Important: Once verified, sign in and reset forgotten passwords using that real email address. Your password is never stored in the database.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// --- 3. FORCE PASSWORD CHANGE SCREEN (Operator First Login After Reset) ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForceChangePasswordScreen(
    viewModel: DieselViewModel,
    onLogout: () -> Unit,
    onPasswordUpdated: () -> Unit
) {
    val currentUser by viewModel.currentUser.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    var currentTempPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    var tempError by remember { mutableStateOf<String?>(null) }
    var newError by remember { mutableStateOf<String?>(null) }
    var confirmError by remember { mutableStateOf<String?>(null) }
    var generalError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Set Your New Password") },
                actions = {
                    TextButton(onClick = onLogout, enabled = !isLoading) {
                        Text("Log Out", color = MaterialTheme.colorScheme.error)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockReset,
                        contentDescription = "Change Password",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Text(
                    text = "Password Change Required",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "Welcome ${currentUser?.userName ?: ""}. Your account was issued a temporary password by the Owner. Set a new private password before accessing fuel logs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (generalError != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = generalError ?: "",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = currentTempPassword,
                    onValueChange = {
                        currentTempPassword = it
                        tempError = null
                        generalError = null
                    },
                    label = { Text("Temporary Password") },
                    leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = tempError != null,
                    supportingText = tempError?.let { { Text(it) } },
                    singleLine = true,
                    enabled = !isLoading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("force_change_temp_password_input")
                )

                OutlinedTextField(
                    value = newPassword,
                    onValueChange = {
                        newPassword = it
                        newError = null
                        generalError = null
                    },
                    label = { Text("New Password (min 6 characters)") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = newError != null,
                    supportingText = newError?.let { { Text(it) } },
                    singleLine = true,
                    enabled = !isLoading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("force_change_new_password_input")
                )

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        confirmError = null
                        generalError = null
                    },
                    label = { Text("Confirm New Password") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = confirmError != null,
                    supportingText = confirmError?.let { { Text(it) } },
                    singleLine = true,
                    enabled = !isLoading,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("force_change_confirm_password_input")
                )

                Button(
                    onClick = {
                        tempError = if (currentTempPassword.isBlank()) "Enter your temporary password." else null
                        newError = when {
                            newPassword.isBlank() -> "Enter a new password."
                            newPassword.length < AuthUtils.MIN_PASSWORD_LENGTH ->
                                "Password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters."
                            newPassword == currentTempPassword ->
                                "Choose a password different from the temporary one."
                            else -> null
                        }
                        confirmError = if (confirmPassword != newPassword) "Passwords do not match." else null

                        if (tempError != null || newError != null || confirmError != null) return@Button

                        viewModel.completeForcedPasswordChange(
                            currentTempPassword = currentTempPassword,
                            newPassword = newPassword,
                            onSuccess = { onPasswordUpdated() },
                            onError = { err -> generalError = err }
                        )
                    },
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("force_change_submit_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Updating Password...")
                    } else {
                        Text("Save New Password & Continue")
                    }
                }
            }
        }
    }
}

// --- 4. RESET OPERATOR ACCESS DIALOGS ---
@Composable
fun ResetOperatorConfirmDialog(
    targetOperator: User,
    isLoading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (newLoginId: String) -> Unit
) {
    val oldLoginId = targetOperator.loginId.ifBlank { AuthUtils.emailToLoginId(targetOperator.email) }
    var newLoginId by remember(targetOperator.id) {
        mutableStateOf(AuthUtils.suggestResetLoginId(oldLoginId))
    }
    var loginIdError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = { Text("Reset Operator access") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "For ${targetOperator.userName} ($oldLoginId):",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "• The old Login ID ($oldLoginId) will be marked inactive and blocked on all devices.\n• All past fuel entries created by this Operator stay intact and visible to you.\n• A new Login ID and temporary password will be generated and shown ONCE.\n• The Operator must set a new password at first login.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = newLoginId,
                    onValueChange = {
                        newLoginId = it
                        loginIdError = null
                    },
                    label = { Text("New Login ID") },
                    isError = loginIdError != null,
                    supportingText = {
                        Text(loginIdError ?: "Simple ID without '@', e.g. ${AuthUtils.suggestResetLoginId(oldLoginId)}")
                    },
                    singleLine = true,
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reset_operator_new_login_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val err = AuthUtils.validateOperatorLoginId(newLoginId)
                    if (err != null) {
                        loginIdError = err
                        return@Button
                    }
                    if (AuthUtils.normalizeLoginId(newLoginId).equals(oldLoginId, ignoreCase = true)) {
                        loginIdError = "Choose a different Login ID from $oldLoginId."
                        return@Button
                    }
                    onConfirm(newLoginId.trim())
                },
                enabled = !isLoading,
                modifier = Modifier.testTag("reset_operator_confirm_button")
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("Reset Access")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun OneTimeTempCredentialsDialog(
    result: OperatorResetResult,
    onDone: () -> Unit,
    companyCode: String? = null
) {
    val context = LocalContext.current
    val loginId = result.newOperator.loginId
    val resolvedCompanyCode = companyCode?.takeIf { it.isNotBlank() } ?: result.newOperator.effectiveCompanyCode

    AlertDialog(
        onDismissRequest = { /* Require explicit Done tap so Owner doesn't miss the one-time password */ },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF2E7D32))
                Text("New Access Ready")
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                    border = BorderStroke(1.dp, Color(0xFFFFB300)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = "Shown ONLY ONCE — save or share these credentials now. This password is never stored in the app or database.",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFE65100),
                        modifier = Modifier.padding(10.dp)
                    )
                }

                CredentialRow(
                    label = "Company Code",
                    value = if (resolvedCompanyCode == "default") "default (leave blank)" else resolvedCompanyCode,
                    onCopy = { copyText(context, "Company Code", if (resolvedCompanyCode == "default") "" else resolvedCompanyCode) }
                )
                CredentialRow(
                    label = "New Login ID",
                    value = loginId,
                    onCopy = { copyText(context, "Login ID", loginId) }
                )
                CredentialRow(
                    label = "Temporary Password",
                    value = result.temporaryPassword,
                    onCopy = { copyText(context, "Temporary Password", result.temporaryPassword) }
                )

                Text(
                    text = "Share the Company Code, New Login ID, and Temporary Password with the Operator. They must choose a new password on first login. Their old account is now inactive, and all previous fuel entries remain visible to you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDone,
                modifier = Modifier.testTag("temp_credentials_done_button")
            ) {
                Text("I've Saved It — Close")
            }
        }
    )
}

@Composable
private fun CredentialRow(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                )
            }
            IconButton(onClick = onCopy) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy $label", tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
