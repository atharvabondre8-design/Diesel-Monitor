package com.example.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.AuthUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FirstTimeOwnerSetupScreen(
    viewModel: DieselViewModel,
    showBackButton: Boolean = false,
    onGoToLogin: () -> Unit,
    onSetupSuccess: () -> Unit
) {
    val context = LocalContext.current
    val isLoading by viewModel.isLoading.collectAsState()

    var userName by remember { mutableStateOf("") }
    var loginId by remember { mutableStateOf("owner") }
    var recoveryEmail by remember { mutableStateOf("") }
    var mobileNumber by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }

    var nameError by remember { mutableStateOf<String?>(null) }
    var loginIdError by remember { mutableStateOf<String?>(null) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var phoneError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var confirmPasswordError by remember { mutableStateOf<String?>(null) }
    var generalError by remember { mutableStateOf<String?>(null) }

    if (showBackButton) {
        BackHandler { onGoToLogin() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("First-Time Owner Setup") },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onGoToLogin) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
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
                    .widthIn(max = 520.dp)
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
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = "Owner Setup",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Text(
                    text = "Set Up School Owner Account",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "No Owner account was found yet. Provide a real email address so you can verify your account and recover your password anytime.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                if (generalError != null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Error,
                                contentDescription = "Error",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = generalError ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = userName,
                    onValueChange = {
                        userName = it
                        nameError = null
                        generalError = null
                    },
                    label = { Text("Owner Full Name") },
                    leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_owner_name_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                OutlinedTextField(
                    value = loginId,
                    onValueChange = {
                        loginId = it
                        loginIdError = null
                        generalError = null
                    },
                    label = { Text("Display Login ID (e.g. owner)") },
                    leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null) },
                    isError = loginIdError != null,
                    supportingText = {
                        Text(loginIdError ?: "Shown on your profile and audit logs.")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_owner_login_id_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                OutlinedTextField(
                    value = recoveryEmail,
                    onValueChange = {
                        recoveryEmail = it
                        emailError = null
                        generalError = null
                    },
                    label = { Text("Owner Email (for Sign-In & Recovery)") },
                    leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                    isError = emailError != null,
                    supportingText = {
                        Text(emailError ?: "Used for verification and password resets. Sign in with this email.")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_owner_email_input"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    enabled = !isLoading
                )

                OutlinedTextField(
                    value = mobileNumber,
                    onValueChange = {
                        mobileNumber = it
                        phoneError = null
                        generalError = null
                    },
                    label = { Text("Mobile Number") },
                    leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                    isError = phoneError != null,
                    supportingText = phoneError?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_owner_phone_input"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    enabled = !isLoading
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        passwordError = null
                        generalError = null
                    },
                    label = { Text("Password (min 6 characters)") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = passwordError != null,
                    supportingText = passwordError?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_owner_password_input"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !isLoading
                )

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        confirmPasswordError = null
                        generalError = null
                    },
                    label = { Text("Confirm Password") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    isError = confirmPasswordError != null,
                    supportingText = confirmPasswordError?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reg_owner_confirm_password_input"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !isLoading
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = {
                        nameError = if (userName.isBlank()) "Owner full name is required." else null
                        loginIdError = AuthUtils.validateOperatorLoginId(loginId)
                        emailError = AuthUtils.validateRealEmail(recoveryEmail)
                        phoneError = when {
                            mobileNumber.isBlank() -> "Mobile number is required."
                            mobileNumber.trim().length < 10 -> "Enter a valid mobile number."
                            else -> null
                        }
                        passwordError = when {
                            password.isBlank() -> "Password is required."
                            password.length < AuthUtils.MIN_PASSWORD_LENGTH ->
                                "Password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters."
                            else -> null
                        }
                        confirmPasswordError = if (confirmPassword != password) {
                            "Passwords do not match."
                        } else null

                        if (nameError != null || loginIdError != null || emailError != null ||
                            phoneError != null || passwordError != null || confirmPasswordError != null
                        ) {
                            return@Button
                        }

                        viewModel.registerOwner(
                            userName = userName.trim(),
                            mobileNumber = mobileNumber.trim(),
                            loginId = loginId.trim(),
                            recoveryEmail = recoveryEmail.trim(),
                            password = password,
                            onSuccess = {
                                onSetupSuccess()
                            },
                            onError = { msg ->
                                generalError = msg
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("reg_owner_submit_button"),
                    shape = RoundedCornerShape(12.dp),
                    enabled = !isLoading
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Creating Owner Account...")
                    } else {
                        Text("Create Owner Account")
                    }
                }

                TextButton(
                    onClick = onGoToLogin,
                    enabled = !isLoading,
                    modifier = Modifier.testTag("setup_go_to_login_button")
                ) {
                    Text("Already have an account? Sign In")
                }
            }
        }
    }
}
