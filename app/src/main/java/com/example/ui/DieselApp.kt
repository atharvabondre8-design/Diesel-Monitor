@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.example.ui

import android.widget.Toast
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

// --- SEALED NAVIGATION ROUTES ---
sealed class Screen {
    object Login : Screen()
    object DashboardRouter : Screen() // Directs admin to Admin, operator to Operator
    object AdminDashboard : Screen()
    object OperatorDashboard : Screen()
    data class AddEditDieselEntry(val entryToEdit: DieselEntry? = null) : Screen()
    data class AddEditBus(val busToEdit: Bus? = null) : Screen()
    data class AddEditUser(val userToEdit: User? = null) : Screen()
    object ComparativeAnalytics : Screen()
    object Reports : Screen()
    object AuditLogs : Screen()
    object BusMasterList : Screen()
    object UsersMasterList : Screen()
    object RegisterOwner : Screen()
    object OnboardingCreateOperator : Screen()
    object OwnerRecovery : Screen()
    object ForceChangePassword : Screen()
}

@Composable
fun DieselApp(viewModel: DieselViewModel) {
    val context = LocalContext.current
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Login) }
    var userChoseLogin by remember { mutableStateOf(false) }

    val currentUser by viewModel.currentUser.collectAsState()
    val authError by viewModel.authError.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val setupStatus by viewModel.setupStatus.collectAsState()
    val isUsersLoaded by viewModel.isUsersLoaded.collectAsState()
    val syncError by viewModel.syncError.collectAsState()
    val users by viewModel.users.collectAsState()

    // Screen transition routing based on Firebase Auth & Company status
    LaunchedEffect(currentUser, users, isUsersLoaded, setupStatus, userChoseLogin) {
        if (currentUser == null) {
            // Stay on LoginScreen by default so both existing default-company users
            // and new companies can choose Sign In or Register New Company.
            if (currentScreen != Screen.RegisterOwner) {
                currentScreen = Screen.Login
            }
        } else {
            userChoseLogin = false
            if (AuthUtils.isOwnerRole(currentUser?.role)) {
                if (isUsersLoaded) {
                    val hasActiveOperator = users.any {
                        !AuthUtils.isOwnerRole(it.role) &&
                            it.schoolId == currentUser?.schoolId &&
                            it.effectiveCompanyCode == currentUser?.effectiveCompanyCode &&
                            it.isActive
                    }
                    if (!hasActiveOperator) {
                        currentScreen = Screen.OnboardingCreateOperator
                    } else if (currentScreen == Screen.Login || currentScreen == Screen.RegisterOwner) {
                        currentScreen = Screen.AdminDashboard
                    }
                }
            } else {
                // Operators with a temporary password must set a new password before any data access
                if (currentUser?.mustChangePassword == true) {
                    currentScreen = Screen.ForceChangePassword
                } else if (currentScreen == Screen.ForceChangePassword || currentScreen == Screen.Login) {
                    currentScreen = Screen.OperatorDashboard
                } else if (currentScreen != Screen.AddEditDieselEntry(null)) {
                    currentScreen = Screen.OperatorDashboard
                }
            }
        }
    }

    LaunchedEffect(syncError) {
        syncError?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.clearSyncError()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        AnimatedContent(
            targetState = currentScreen,
            transitionSpec = {
                slideInHorizontally { width -> width } + fadeIn() togetherWith
                        slideOutHorizontally { width -> -width } + fadeOut()
            },
            label = "ScreenTransition"
        ) { targetScreen ->
            when (targetScreen) {
                is Screen.Login -> LoginScreen(
                    authError = authError,
                    onLoginClick = { loginId, password ->
                        viewModel.login(loginId, password) {
                            Toast.makeText(context, "Login Successful!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onClearError = { viewModel.clearAuthError() },
                    onRegisterOwnerClick = {
                        userChoseLogin = false
                        currentScreen = Screen.RegisterOwner
                    },
                    isLoading = isLoading,
                    setupStatus = setupStatus,
                    onRetrySetup = { viewModel.refreshSetupStatus() },
                    onForgotPasswordSubmit = { input, onNeutralSent, onError ->
                        viewModel.sendPasswordReset(input, "", onNeutralSent, onError)
                    },
                    onLoginWithCompanyClick = { loginId, password, companyCode ->
                        viewModel.login(loginId, password, companyCode) {
                            Toast.makeText(context, "Login Successful!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onForgotPasswordWithCompanySubmit = { input, companyCode, onNeutralSent, onError ->
                        viewModel.sendPasswordReset(input, companyCode, onNeutralSent, onError)
                    }
                )
                is Screen.RegisterOwner -> FirstTimeOwnerSetupScreen(
                    viewModel = viewModel,
                    showBackButton = true,
                    onGoToLogin = {
                        userChoseLogin = true
                        currentScreen = Screen.Login
                    },
                    onSetupSuccess = {
                        Toast.makeText(
                            context,
                            "Company registered! Pending activation by the platform admin.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
                is Screen.ForceChangePassword -> ForceChangePasswordScreen(
                    viewModel = viewModel,
                    onLogout = { viewModel.logout() },
                    onPasswordUpdated = {
                        Toast.makeText(context, "Password updated successfully!", Toast.LENGTH_SHORT).show()
                        currentScreen = Screen.OperatorDashboard
                    }
                )
                is Screen.OwnerRecovery -> OwnerAccountRecoveryScreen(
                    viewModel = viewModel,
                    onBack = { currentScreen = Screen.AdminDashboard }
                )
                is Screen.OnboardingCreateOperator -> OnboardingCreateOperatorScreen(
                    viewModel = viewModel,
                    onLogout = { viewModel.logout() },
                    onContinueToDashboard = { currentScreen = Screen.AdminDashboard }
                )
                is Screen.AdminDashboard -> AdminDashboardScreen(
                    viewModel = viewModel,
                    onNavigate = { currentScreen = it },
                    onLogout = { viewModel.logout() }
                )
                is Screen.OperatorDashboard -> OperatorDashboardScreen(
                    viewModel = viewModel,
                    onNavigate = { screen ->
                        // Enforce Operator restrictions at navigation level too
                        if (screen is Screen.AddEditDieselEntry && screen.entryToEdit == null) {
                            currentScreen = screen
                        }
                    },
                    onLogout = { viewModel.logout() }
                )
                is Screen.AddEditDieselEntry -> AddEditDieselEntryScreen(
                    entryToEdit = targetScreen.entryToEdit,
                    viewModel = viewModel,
                    onBack = {
                        currentScreen = if (AuthUtils.isOwnerRole(currentUser?.role)) Screen.AdminDashboard else Screen.OperatorDashboard
                    }
                )
                is Screen.AddEditBus -> AddEditBusScreen(
                    busToEdit = targetScreen.busToEdit,
                    viewModel = viewModel,
                    onBack = { currentScreen = Screen.BusMasterList }
                )
                is Screen.AddEditUser -> AddEditUserScreen(
                    userToEdit = targetScreen.userToEdit,
                    viewModel = viewModel,
                    onBack = { currentScreen = Screen.UsersMasterList }
                )
                is Screen.ComparativeAnalytics -> ComparativeAnalyticsScreen(
                    viewModel = viewModel,
                    onBack = { currentScreen = Screen.AdminDashboard }
                )
                is Screen.Reports -> ReportsScreen(
                    viewModel = viewModel,
                    onBack = { currentScreen = Screen.AdminDashboard }
                )
                is Screen.AuditLogs -> AuditLogsScreen(
                    viewModel = viewModel,
                    onBack = { currentScreen = Screen.AdminDashboard }
                )
                is Screen.BusMasterList -> BusMasterListScreen(
                    viewModel = viewModel,
                    onNavigate = { currentScreen = it },
                    onBack = { currentScreen = Screen.AdminDashboard }
                )
                is Screen.UsersMasterList -> UsersMasterListScreen(
                    viewModel = viewModel,
                    onNavigate = { currentScreen = it },
                    onBack = { currentScreen = Screen.AdminDashboard }
                )
                else -> {}
            }
        }
    }
}

// --- 1. LOGIN SCREEN ---
@Composable
fun LoginScreen(
    authError: String?,
    onLoginClick: (String, String) -> Unit,
    onClearError: () -> Unit,
    onRegisterOwnerClick: () -> Unit,
    isLoading: Boolean = false,
    setupStatus: SetupStatus = SetupStatus.SetupRequired,
    onRetrySetup: () -> Unit = {},
    onForgotPasswordSubmit: (String, () -> Unit, (String) -> Unit) -> Unit = { _, onSent, _ -> onSent() },
    onLoginWithCompanyClick: ((loginId: String, password: String, companyCode: String) -> Unit)? = null,
    onForgotPasswordWithCompanySubmit: ((loginId: String, companyCode: String, () -> Unit, (String) -> Unit) -> Unit)? = null
) {
    var companyCode by remember { mutableStateOf("") }
    var loginId by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showForgotPasswordDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // App Identity Header
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.DirectionsBus,
                contentDescription = "App Logo",
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(40.dp)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Fuel Audit Sentinel",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "School Bus Fuel & Audit System",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(24.dp))

        if (setupStatus is SetupStatus.Error) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 450.dp)
                    .padding(bottom = 16.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.CloudOff, contentDescription = "Connection status", tint = MaterialTheme.colorScheme.onErrorContainer)
                        Text(
                            text = setupStatus.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    TextButton(
                        onClick = onRetrySetup,
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text("Retry", color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 450.dp),
            shape = RoundedCornerShape(24.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Sign In",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.align(Alignment.Start)
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = companyCode,
                    onValueChange = { companyCode = it.lowercase(); onClearError() },
                    label = { Text("Company Code (leave blank for default)") },
                    leadingIcon = { Icon(Icons.Filled.Business, contentDescription = null) },
                    supportingText = {
                        Text("Existing default-company users leave this blank.")
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("company_code_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = loginId,
                    onValueChange = { loginId = it; onClearError() },
                    label = { Text("Login ID or Owner Email") },
                    leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null) },
                    supportingText = {
                        if (loginId.contains("@")) {
                            Text("Signing in with email address")
                        } else if (loginId.isNotBlank()) {
                            Text("Signs in as ${AuthUtils.loginIdToEmail(loginId, companyCode)}")
                        } else {
                            Text("Operators use Login ID; verified Owners use their email.")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("email_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it; onClearError() },
                    label = { Text("Password") },
                    leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("password_input"),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !isLoading
                )

                if (authError != null) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = authError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = {
                        if (onLoginWithCompanyClick != null) {
                            onLoginWithCompanyClick(loginId, password, companyCode.trim())
                        } else {
                            onLoginClick(loginId, password)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("login_button"),
                    shape = RoundedCornerShape(12.dp),
                    enabled = !isLoading && setupStatus !is SetupStatus.Checking,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Signing In...")
                    } else {
                        Text("Secure Log In")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onRegisterOwnerClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("register_owner_button"),
                    shape = RoundedCornerShape(12.dp),
                    enabled = !isLoading
                ) {
                    Icon(imageVector = Icons.Filled.Business, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Register New Company")
                }

                Spacer(modifier = Modifier.height(12.dp))

                TextButton(
                    onClick = { showForgotPasswordDialog = true },
                    enabled = !isLoading,
                    modifier = Modifier.testTag("forgot_password_link")
                ) {
                    Text("Owner: Forgot password?")
                }

                Text(
                    text = "Operator: Forgot password? Contact your Owner.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showForgotPasswordDialog) {
        ForgotPasswordDialog(
            initialInput = loginId,
            isLoading = isLoading,
            onDismiss = { showForgotPasswordDialog = false },
            onSubmit = onForgotPasswordSubmit,
            initialCompanyCode = companyCode,
            onSubmitWithCompany = onForgotPasswordWithCompanySubmit
        )
    }
}

// --- 2. ADMIN DASHBOARD SCREEN ---
@Composable
fun AdminDashboardScreen(
    viewModel: DieselViewModel,
    onNavigate: (Screen) -> Unit,
    onLogout: () -> Unit
) {
    val currentUser by viewModel.currentUser.collectAsState()
    val currentCompany by viewModel.currentCompany.collectAsState()
    val entriesList by viewModel.entries.collectAsState()
    val busesList by viewModel.buses.collectAsState()
    val customFuelTypes by viewModel.customFuelTypes.collectAsState()
    val notificationsList by viewModel.notifications.collectAsState()
    val calculationsMap = remember(entriesList, customFuelTypes) {
        viewModel.getCalculationsList(entriesList, customFuelTypes)
    }
    val companySubtitle = remember(currentCompany, currentUser) {
        val code = currentUser?.effectiveCompanyCode ?: CompanyDefaults.DEFAULT_COMPANY_CODE
        val name = currentCompany?.name?.takeIf { it.isNotBlank() }
            ?: if (code == CompanyDefaults.DEFAULT_COMPANY_CODE) CompanyDefaults.DEFAULT_COMPANY_NAME else code
        "$name ($code)"
    }

    var selectedTab by remember { mutableIntStateOf(0) }

    Scaffold(
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text("Fuel Audit Sentinel Dashboard", fontWeight = FontWeight.Bold)
                        Text(companySubtitle, style = MaterialTheme.typography.bodySmall)
                    }
                },
                actions = {
                    IconButton(onClick = { onNavigate(Screen.Reports) }) {
                        Icon(Icons.Filled.Assessment, contentDescription = "Reports")
                    }
                    IconButton(onClick = { onNavigate(Screen.ComparativeAnalytics) }) {
                        Icon(Icons.Filled.QueryStats, contentDescription = "Compare")
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Filled.Logout, contentDescription = "Logout")
                    }
                },
                colors = TopAppBarDefaults.largeTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.drawBehind {
                    drawLine(
                        color = Color(0xFFCAC4D0),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, 0f),
                        strokeWidth = 1.dp.toPx()
                    )
                }
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.Dashboard, contentDescription = "Metrics") },
                    label = { Text("Overview") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.DirectionsBus, contentDescription = "Buses") },
                    label = { Text("Buses") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = {
                        val unreadAlerts = notificationsList.any { it.type == "error" || it.type == "warning" }
                        selectedTab = 2
                    },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (notificationsList.isNotEmpty()) {
                                    Badge { Text("${notificationsList.size}") }
                                }
                            }
                        ) {
                            Icon(Icons.Filled.Notifications, contentDescription = "Alerts")
                        }
                    },
                    label = { Text("Alerts") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer
                    )
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigate(Screen.AddEditDieselEntry(null)) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(Icons.Filled.LocalGasStation, contentDescription = "Record Fuel Fill")
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> OverviewTab(entriesList, busesList, calculationsMap, onNavigate, viewModel)
                1 -> BusesListTab(busesList, onNavigate)
                2 -> AlertsTab(notificationsList)
            }
        }
    }
}

// --- 3. OVERVIEW TAB (ADMIN) ---
@Composable
fun OverviewTab(
    entries: List<DieselEntry>,
    buses: List<Bus>,
    calculationsMap: Map<String, EntryCalculations>,
    onNavigate: (Screen) -> Unit,
    viewModel: DieselViewModel
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val customFuelTypes by viewModel.customFuelTypes.collectAsState()
    var showManageFuelTypes by remember { mutableStateOf(false) }
    var breakdownPeriod by remember { mutableStateOf("Month") } // "Month" or "All Time"

    // Calculations for overall KPIs (unit-safe across mixed fuel types)
    val totalBuses = buses.size
    val activeBuses = buses.count { it.isActive }

    val todayDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val currentYearMonth = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

    val monthEntries = remember(entries, currentYearMonth) {
        entries.filter { it.entryDate.startsWith(currentYearMonth) }
    }
    val costToday = entries.filter { it.entryDate == todayDateStr }.sumOf { it.amountPaid }
    val costThisMonth = monthEntries.sumOf { it.amountPaid }
    val totalDistanceAll = entries.mapNotNull { calculationsMap[it.id] }
        .filter { it.hasPrevious }
        .sumOf { it.distanceTravelled }
    val totalCostAll = entries.sumOf { it.amountPaid }

    val breakdownEntries = if (breakdownPeriod == "Month") monthEntries else entries
    val fuelBreakdown = remember(breakdownEntries, calculationsMap, customFuelTypes) {
        viewModel.getFuelBreakdown(breakdownEntries, calculationsMap, customFuelTypes)
    }
    val breakdownSpend = breakdownEntries.sumOf { it.amountPaid }
    val breakdownDistance = breakdownEntries.mapNotNull { calculationsMap[it.id] }
        .filter { it.hasPrevious }
        .sumOf { it.distanceTravelled }

    // Bus Analytics (unit-safe: expenditure in INR)
    val busSpend = entries.groupBy { it.busNumber }
        .mapValues { (_, list) -> list.sumOf { it.amountPaid } }
    val highestSpendingBus = busSpend.maxByOrNull { it.value }?.key ?: "N/A"
    val fuelTypesUsedCount = entries.map { it.effectiveFuelType }.distinct().size

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp)
    ) {
        // Aesthetic Brand Header Section
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Active Protection Enabled",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "All transactions locked & auditable.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Grid of KPIs
        Text(
            text = "Key Metrics",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiCard(
                title = "Total Buses",
                value = "$totalBuses ($activeBuses Active)",
                icon = Icons.Filled.DirectionsBus,
                backgroundColor = Color(0xFF00796B),
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "Fuel Cost Today",
                value = "₹${String.format(Locale.US, "%,.1f", costToday)}",
                icon = Icons.Filled.CurrencyRupee,
                backgroundColor = Color(0xFFD32F2F),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiCard(
                title = "Fuel Cost (Month)",
                value = "₹${String.format(Locale.US, "%,.0f", costThisMonth)}",
                icon = Icons.Filled.LocalGasStation,
                backgroundColor = Color(0xFFF9A825),
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "Refills (Month)",
                value = "${monthEntries.size} ($fuelTypesUsedCount ${if (fuelTypesUsedCount == 1) "fuel" else "fuels"})",
                icon = Icons.Filled.Speed,
                backgroundColor = Color(0xFF303F9F),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiCard(
                title = "Top Spend Bus",
                value = highestSpendingBus,
                icon = Icons.Filled.TrendingUp,
                backgroundColor = Color(0xFF7B1FA2),
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "Total Spend / KM",
                value = if (totalDistanceAll > 0) "₹${String.format(Locale.US, "%.1f", totalCostAll / totalDistanceAll)}/KM" else "N/A",
                icon = Icons.Filled.Route,
                backgroundColor = Color(0xFFE64A19),
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("Month" to "This Month", "All Time" to "All Time").forEach { (key, label) ->
                FilterChip(
                    selected = breakdownPeriod == key,
                    onClick = { breakdownPeriod = key },
                    label = { Text(label) }
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        FuelBreakdownSection(
            summaries = fuelBreakdown,
            totalSpend = breakdownSpend,
            totalRefills = breakdownEntries.size,
            totalDistance = breakdownDistance,
            title = if (breakdownPeriod == "Month") "This Month by Fuel Type" else "All-Time by Fuel Type"
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Fast Action Buttons Row
        Text(
            text = "Quick Actions",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { onNavigate(Screen.ComparativeAnalytics) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.QueryStats, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Compare Buses", style = MaterialTheme.typography.labelSmall)
            }
            Button(
                onClick = { onNavigate(Screen.Reports) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.Assessment, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Reports Tab", style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { onNavigate(Screen.AuditLogs) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.History, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Audit Logs", style = MaterialTheme.typography.labelSmall)
            }
            Button(
                onClick = { onNavigate(Screen.BusMasterList) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.Settings, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Masters", style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { onNavigate(Screen.UsersMasterList) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.People, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Manage Operators", style = MaterialTheme.typography.labelSmall)
            }
            Button(
                onClick = { onNavigate(Screen.AddEditUser(null)) },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.PersonAdd, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Assign Operator ID", style = MaterialTheme.typography.labelSmall)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { showManageFuelTypes = true },
                modifier = Modifier
                    .weight(1f)
                    .testTag("overview_manage_fuel_types_button"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Icon(Icons.Filled.LocalGasStation, contentDescription = null)
                Spacer(modifier = Modifier.width(4.dp))
                Text("Fuel Types", style = MaterialTheme.typography.labelSmall)
            }
            Button(
                onClick = { onNavigate(Screen.OwnerRecovery) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("overview_owner_recovery_button"),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Icon(
                    Icons.Filled.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    "Recovery Email",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Visual Data Charts (Custom drawing in Jetpack Compose)
        Text(
            text = "Bus-wise Fuel Spend (INR)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                if (busSpend.isEmpty()) {
                    Text("No fuel fills recorded yet to display charts.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DonutChart(
                            data = busSpend.toList(),
                            modifier = Modifier
                                .weight(1f)
                                .size(130.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(
                            modifier = Modifier.weight(1.2f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val colors = listOf(
                                Color(0xFF6750A4), Color(0xFF625B71), Color(0xFF7D5260),
                                Color(0xFFB3261E), Color(0xFFE91E63), Color(0xFF9C27B0)
                            )
                            busSpend.toList().sortedByDescending { it.second }.take(5).forEachIndexed { idx, pair ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(colors[idx % colors.size])
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "${pair.first}: ₹${String.format(Locale.US, "%,.0f", pair.second)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "Weekly Fuel Expenditure Trend (INR)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Generate chronological entries
                val chronologicalList = entries.sortedBy { it.timestamp }
                if (chronologicalList.isEmpty()) {
                    Text("No data available to display fuel trend.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    val points = chronologicalList.takeLast(10).map { it.amountPaid }
                    val labels = chronologicalList.takeLast(10).map { it.entryDate.substring(5) }
                    TrendLineChart(
                        points = points,
                        labels = labels,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Lock Previous Month Tool (Admin Action)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1.5f)) {
                    Text(
                        "Freeze Historical Logbooks",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        "Locks all data of prior months to prevent operator revisions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
                    )
                }
                Button(
                    onClick = {
                        viewModel.lockPreviousMonthData()
                        Toast.makeText(context, "Historical logbooks frozen successfully!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Lock Data")
                }
            }
        }
    }

    if (showManageFuelTypes) {
        ManageFuelTypesDialog(
            customFuelTypes = customFuelTypes,
            onAddFuelType = { name, unit, done ->
                viewModel.addCustomFuelType(name, unit, done)
            },
            onDeleteFuelType = { custom, done ->
                viewModel.deleteCustomFuelType(custom, done)
            },
            onDismiss = { showManageFuelTypes = false }
        )
    }
}

@Composable
fun KpiCard(
    title: String,
    value: String,
    icon: ImageVector,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = backgroundColor.copy(alpha = 0.08f)),
        border = BorderStroke(1.dp, backgroundColor.copy(alpha = 0.2f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = backgroundColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// --- 4. ALERTS / NOTIFICATIONS TAB ---
@Composable
fun AlertsTab(notifications: List<SystemNotification>) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                "Active System Alerts",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        if (notifications.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF4CAF50), modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("No active anomalies or violations detected.")
                    }
                }
            }
        } else {
            items(notifications) { alert ->
                val cardColor = when (alert.type) {
                    "error" -> MaterialTheme.colorScheme.errorContainer
                    "warning" -> Color(0xFFFFF3E0)
                    "success" -> Color(0xFFE8F5E9)
                    else -> MaterialTheme.colorScheme.secondaryContainer
                }
                val titleColor = when (alert.type) {
                    "error" -> MaterialTheme.colorScheme.onErrorContainer
                    "warning" -> Color(0xFFE65100)
                    "success" -> Color(0xFF2E7D32)
                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                }
                val leadingIcon = when (alert.type) {
                    "error" -> Icons.Filled.Error
                    "warning" -> Icons.Filled.Warning
                    "success" -> Icons.Filled.CheckCircle
                    else -> Icons.Filled.Info
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = cardColor)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = titleColor,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column {
                            Text(
                                alert.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                alert.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = titleColor.copy(alpha = 0.9f)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                "Date: ${alert.date}",
                                style = MaterialTheme.typography.labelSmall,
                                color = titleColor.copy(alpha = 0.6f)
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- 5. BUSES LIST TAB ---
@Composable
fun BusesListTab(
    buses: List<Bus>,
    onNavigate: (Screen) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "School Fleet Management",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Button(
                onClick = { onNavigate(Screen.BusMasterList) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E2836))
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Manage Fleet", fontSize = 12.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (buses.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("No buses in database.")
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(buses) { bus ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (bus.isActive) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DirectionsBus,
                                    contentDescription = null,
                                    tint = if (bus.isActive) Color(0xFF4CAF50) else Color(0xFFF44336)
                                )
                            }

                            Spacer(modifier = Modifier.width(16.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${bus.busNumber} (${bus.registrationNumber})",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text("Route: ${bus.route}", style = MaterialTheme.typography.bodySmall)
                                Text("Driver: ${bus.driverName} (${bus.driverMobile})", style = MaterialTheme.typography.bodySmall)
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (bus.isActive) Color(0xFF4CAF50).copy(alpha = 0.15f)
                                        else Color(0xFFF44336).copy(alpha = 0.15f)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    if (bus.isActive) "Active" else "Inactive",
                                    color = if (bus.isActive) Color(0xFF2E7D32) else Color(0xFFC62828),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- 6. OPERATOR DASHBOARD SCREEN ---
@Composable
fun OperatorDashboardScreen(
    viewModel: DieselViewModel,
    onNavigate: (Screen) -> Unit,
    onLogout: () -> Unit
) {
    val entriesList by viewModel.entries.collectAsState()
    val busesList by viewModel.buses.collectAsState()
    val customFuelTypes by viewModel.customFuelTypes.collectAsState()
    val calculationsMap = remember(entriesList, customFuelTypes) {
        viewModel.getCalculationsList(entriesList, customFuelTypes)
    }

    // Operators can view their school's fuel entries and add new ones
    val currentUser by viewModel.currentUser.collectAsState()
    val ownEntries = remember(entriesList, currentUser) {
        entriesList.filter {
            it.createdByUid == currentUser?.id ||
                it.createdBy.equals(currentUser?.loginId, ignoreCase = true) ||
                it.createdBy.equals(currentUser?.email, ignoreCase = true)
        }
    }
    var viewingEntry by remember { mutableStateOf<DieselEntry?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Logbook Operator Console") },
                actions = {
                    IconButton(onClick = onLogout) {
                        Icon(Icons.Filled.Logout, contentDescription = "Logout")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigate(Screen.AddEditDieselEntry(null)) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add Entry")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Operator Logged In",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Company Code: ${currentUser?.effectiveCompanyCode ?: CompanyDefaults.DEFAULT_COMPANY_CODE}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "Authorized to add and view daily fuel entries. Contact the Owner for edits or account changes.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { onNavigate(Screen.AddEditDieselEntry(null)) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E2836))
                    ) {
                        Icon(Icons.Filled.LocalGasStation, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open Logbook Form")
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                "Your Submissions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 12.dp)
            )

            if (ownEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No fuel entries found.")
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(ownEntries) { entry ->
                        val calcs = calculationsMap[entry.id] ?: EntryCalculations(0.0, 0.0, 0.0, false)
                        val entryFuel = entry.effectiveFuelType
                        val entryUnit = entry.effectiveUnit(customFuelTypes)
                        val effLabel = FuelTypeCatalog.efficiencyLabel(entryUnit)
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                entry.busNumber,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            FuelTypeBadge(fuelType = entryFuel)
                                        }
                                        Text(
                                            "Bill: ${entry.billNumber} | Date: ${entry.entryDate}",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    if (entry.isLocked) {
                                        Badge(containerColor = MaterialTheme.colorScheme.error) {
                                            Text("Locked", color = Color.White)
                                        }
                                    } else {
                                        IconButton(onClick = { viewingEntry = entry }) {
                                            Icon(Icons.Filled.Visibility, contentDescription = "View Entry", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }

                                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text("Filled: ${entry.dieselFilled} ${FuelTypeCatalog.unitLabel(entryUnit)}", style = MaterialTheme.typography.bodySmall)
                                        Text("Paid: ₹${String.format(Locale.US, "%.1f", entry.amountPaid)}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Odometer: ${entry.odometerReading} KM", style = MaterialTheme.typography.bodySmall)
                                        if (calcs.hasPrevious) {
                                            val isLowLiquid = FuelTypeCatalog.isLiquidFuel(entryUnit) && calcs.mileage < 4.0
                                            Text(
                                                "Efficiency: ${String.format(Locale.US, "%.2f", calcs.mileage)} $effLabel",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Bold,
                                                color = if (isLowLiquid) Color.Red else Color.Unspecified
                                            )
                                        } else {
                                            Text("Efficiency: N/A (First entry)", style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    viewingEntry?.let { entry ->
        val entryFuel = entry.effectiveFuelType
        val entryUnit = entry.effectiveUnit(customFuelTypes)
        AlertDialog(
            onDismissRequest = { viewingEntry = null },
            title = { Text("${entry.busNumber} • Bill ${entry.billNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Fuel Type: $entryFuel", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text("Date: ${entry.entryDate} ${entry.entryTime}", style = MaterialTheme.typography.bodySmall)
                    Text("Driver: ${entry.driverName}", style = MaterialTheme.typography.bodySmall)
                    Text("Fuel Filled: ${entry.dieselFilled} ${FuelTypeCatalog.unitLabel(entryUnit)}", style = MaterialTheme.typography.bodySmall)
                    Text("Rate: ₹${entry.dieselRate}/$entryUnit", style = MaterialTheme.typography.bodySmall)
                    Text("Amount Paid: ₹${String.format(Locale.US, "%.2f", entry.amountPaid)}", style = MaterialTheme.typography.bodySmall)
                    Text("Odometer: ${entry.odometerReading} KM", style = MaterialTheme.typography.bodySmall)
                    Text("Fuel Station: ${entry.petrolPumpName}", style = MaterialTheme.typography.bodySmall)
                    if (entry.remarks.isNotBlank()) {
                        Text("Remarks: ${entry.remarks}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingEntry = null }) {
                    Text("Close")
                }
            }
        )
    }
}

// --- 7. ADD / EDIT DIESEL ENTRY SCREEN ---
@Composable
fun AddEditDieselEntryScreen(
    entryToEdit: DieselEntry?,
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val activeBuses by viewModel.activeBuses.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val customFuelTypes by viewModel.customFuelTypes.collectAsState()
    val fuelTypeOptions by viewModel.allFuelTypeOptions.collectAsState()
    val context = LocalContext.current

    var editReason by remember { mutableStateOf("") }
    var busNumber by remember { mutableStateOf(entryToEdit?.busNumber ?: "") }
    var selectedFuelType by remember {
        mutableStateOf(entryToEdit?.effectiveFuelType ?: FuelTypeCatalog.DEFAULT_FUEL_TYPE)
    }
    var selectedFuelUnit by remember {
        mutableStateOf(
            entryToEdit?.effectiveUnit(customFuelTypes)
                ?: FuelTypeCatalog.unitFor(FuelTypeCatalog.DEFAULT_FUEL_TYPE, customFuelTypes)
        )
    }
    var entryDate by remember {
        mutableStateOf(
            entryToEdit?.entryDate ?: SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        )
    }
    var entryTime by remember {
        mutableStateOf(
            entryToEdit?.entryTime ?: SimpleDateFormat("HH:mm", Locale.US).format(Date())
        )
    }
    var driverName by remember { mutableStateOf(entryToEdit?.driverName ?: "") }
    var dieselFilledStr by remember { mutableStateOf(entryToEdit?.dieselFilled?.toString() ?: "") }
    var dieselRateStr by remember { mutableStateOf(entryToEdit?.dieselRate?.toString() ?: "") }
    var amountPaidStr by remember { mutableStateOf(entryToEdit?.amountPaid?.toString() ?: "") }
    var odometerReadingStr by remember { mutableStateOf(entryToEdit?.odometerReading?.toString() ?: "") }
    var petrolPumpName by remember { mutableStateOf(entryToEdit?.petrolPumpName ?: "Indian Oil") }
    var billNumber by remember { mutableStateOf(entryToEdit?.billNumber ?: "") }
    var remarks by remember { mutableStateOf(entryToEdit?.remarks ?: "") }
    var gpsLocation by remember { mutableStateOf(entryToEdit?.gpsLocation ?: "") }
    var billPhotoUploaded by remember { mutableStateOf(entryToEdit?.remarks?.contains("Photo Uploaded:") == true) }

    // Auto-fill driver name when bus is selected
    LaunchedEffect(busNumber) {
        val bus = activeBuses.find { it.busNumber == busNumber }
        if (bus != null && entryToEdit == null) {
            driverName = bus.driverName
        }
    }

    // Auto-calculate amount paid from litres * rate
    LaunchedEffect(dieselFilledStr, dieselRateStr) {
        val filled = dieselFilledStr.toDoubleOrNull() ?: 0.0
        val rate = dieselRateStr.toDoubleOrNull() ?: 0.0
        if (filled > 0 && rate > 0) {
            amountPaidStr = String.format("%.2f", filled * rate)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (entryToEdit == null) "Log Daily Fuel Entry" else "Edit Fuel Entry") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (entryToEdit != null) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Audit Mode Enabled",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Text(
                            "This modification will be permanently logged under the audit trail.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = editReason,
                            onValueChange = { editReason = it },
                            label = { Text("Reason for Editing") },
                            modifier = Modifier.fillMaxWidth(),
                            isError = editReason.isBlank()
                        )
                    }
                }
            }

            // Dropdown selection for Bus Number
            var expanded by remember { mutableStateOf(false) }
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = busNumber,
                    onValueChange = {},
                    label = { Text("Bus Number *") },
                    readOnly = true,
                    modifier = Modifier.fillMaxWidth(),
                    trailingIcon = {
                        IconButton(onClick = { expanded = true }) {
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = "Select Bus")
                        }
                    }
                )
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    activeBuses.forEach { bus ->
                        DropdownMenuItem(
                            text = { Text("${bus.busNumber} (${bus.registrationNumber})") },
                            onClick = {
                                busNumber = bus.busNumber
                                expanded = false
                            }
                        )
                    }
                }
            }

            FuelTypeDropdown(
                selectedFuelType = selectedFuelType,
                options = fuelTypeOptions,
                onFuelTypeSelected = { option ->
                    selectedFuelType = option.name
                    selectedFuelUnit = option.unit
                }
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = entryDate,
                    onValueChange = { entryDate = it },
                    label = { Text("Date *") },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = entryTime,
                    onValueChange = { entryTime = it },
                    label = { Text("Time (Auto)") },
                    modifier = Modifier.weight(1f),
                    readOnly = true
                )
            }

            OutlinedTextField(
                value = driverName,
                onValueChange = { driverName = it },
                label = { Text("Driver Name *") },
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = dieselFilledStr,
                    onValueChange = { dieselFilledStr = it },
                    label = { Text("Quantity ($selectedFuelUnit) *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = dieselRateStr,
                    onValueChange = { dieselRateStr = it },
                    label = { Text("Rate per $selectedFuelUnit *") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = amountPaidStr,
                onValueChange = { amountPaidStr = it },
                label = { Text("Total Paid (Calculated/Overridden)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                readOnly = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFFF9A825),
                    unfocusedBorderColor = Color.LightGray
                )
            )

            OutlinedTextField(
                value = odometerReadingStr,
                onValueChange = { odometerReadingStr = it },
                label = { Text("Odometer Reading (KM) *") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = petrolPumpName,
                onValueChange = { petrolPumpName = it },
                label = { Text("Fuel Station / Pump Name *") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = billNumber,
                onValueChange = { billNumber = it },
                label = { Text("Bill / Receipt Number *") },
                modifier = Modifier.fillMaxWidth()
            )

            // Dynamic Mock GPS Capture
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("GPS Coordinates Capture", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        if (gpsLocation.isBlank()) "No coordinates captured." else gpsLocation,
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }
                Button(
                    onClick = {
                        gpsLocation = "Lat: 18.5204° N, Lng: 73.8567° E (Precision +-3m)"
                        Toast.makeText(context, "GPS Coordinates logged!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00796B))
                ) {
                    Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Capture", fontSize = 11.sp)
                }
            }

            // Mock Bill Photo Upload
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Receipt/Bill Photo Upload", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(
                        if (billPhotoUploaded) "📄 Bill_Receipt_Photo_9811.jpg uploaded" else "Optional verification photo.",
                        fontSize = 12.sp,
                        color = Color.Gray
                    )
                }
                Button(
                    onClick = {
                        billPhotoUploaded = true
                        remarks = "$remarks [Photo Uploaded: Bill_Receipt_Photo_9811.jpg]"
                        Toast.makeText(context, "Bill receipt photo selected!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5D6D7E))
                ) {
                    Icon(Icons.Filled.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Upload", fontSize = 11.sp)
                }
            }

            OutlinedTextField(
                value = remarks,
                onValueChange = { remarks = it },
                label = { Text("Additional Notes / Remarks") },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        val filled = dieselFilledStr.toDoubleOrNull() ?: 0.0
                        val rate = dieselRateStr.toDoubleOrNull() ?: 0.0
                        val amount = amountPaidStr.toDoubleOrNull() ?: (filled * rate)
                        val odo = odometerReadingStr.toDoubleOrNull() ?: 0.0

                        if (busNumber.isBlank()) {
                            Toast.makeText(context, "Error: Bus selection required", Toast.LENGTH_SHORT).show()
                            return@Button
                        }

                        coroutineScope.launch {
                            val error = if (entryToEdit == null) {
                                viewModel.addDieselEntry(
                                    entryDate = entryDate,
                                    entryTime = entryTime,
                                    busNumber = busNumber,
                                    driverName = driverName,
                                    dieselFilled = filled,
                                    amountPaid = amount,
                                    dieselRate = rate,
                                    odometerReading = odo,
                                    petrolPumpName = petrolPumpName,
                                    billNumber = billNumber,
                                    remarks = remarks,
                                    gpsLocation = if (gpsLocation.isBlank()) null else gpsLocation,
                                    fuelType = selectedFuelType,
                                    fuelUnit = selectedFuelUnit
                                )
                            } else {
                                if (editReason.isBlank()) {
                                    Toast.makeText(context, "Error: Reason for edit is required in audit mode", Toast.LENGTH_SHORT).show()
                                    return@launch
                                }
                                val updated = entryToEdit.copy(
                                    busNumber = busNumber,
                                    entryDate = entryDate,
                                    entryTime = entryTime,
                                    driverName = driverName,
                                    dieselFilled = filled,
                                    amountPaid = amount,
                                    dieselRate = rate,
                                    odometerReading = odo,
                                    petrolPumpName = petrolPumpName,
                                    billNumber = billNumber,
                                    remarks = remarks,
                                    gpsLocation = if (gpsLocation.isBlank()) null else gpsLocation,
                                    fuelType = selectedFuelType,
                                    fuelUnit = selectedFuelUnit
                                )
                                viewModel.updateDieselEntry(entryToEdit, updated, editReason)
                            }

                            if (error != null) {
                                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Logbook saved successfully!", Toast.LENGTH_SHORT).show()
                                onBack()
                            }
                        }
                    },
                    modifier = Modifier.weight(1.5f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E2836))
                ) {
                    Text("Save Logbook", color = Color.White)
                }
            }

            if (entryToEdit != null && AuthUtils.isOwnerRole(currentUser?.role)) {
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = {
                        if (editReason.isBlank()) {
                            Toast.makeText(context, "Error: Please specify the deletion reason", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        coroutineScope.launch {
                            val err = viewModel.deleteDieselEntry(entryToEdit, editReason)
                            if (err != null) {
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Record soft-deleted and archived successfully.", Toast.LENGTH_SHORT).show()
                                onBack()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Delete Record (Soft Archive)")
                }
            }
        }
    }
}

// --- 8. COMPARATIVE ANALYTICS SCREEN ---
@Composable
fun ComparativeAnalyticsScreen(
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val entriesList by viewModel.entries.collectAsState()
    val busesList by viewModel.buses.collectAsState()
    val customFuelTypes by viewModel.customFuelTypes.collectAsState()
    val calculationsMap = remember(entriesList, customFuelTypes) {
        viewModel.getCalculationsList(entriesList, customFuelTypes)
    }

    val buses = remember(busesList) { busesList.map { it.busNumber } }
    var selectedBuses by remember { mutableStateOf(setOf<String>()) }
    val availableFuelFilters = remember(entriesList, customFuelTypes) {
        val usedTypes = entriesList.map { it.effectiveFuelType }.distinct()
        val optionTypes = FuelTypeCatalog.allOptions(customFuelTypes).map { it.name }
        listOf("All Fuels") + (optionTypes + usedTypes).distinct()
    }
    var selectedFuelFilter by remember { mutableStateOf("All Fuels") }
    val isAllFuels = selectedFuelFilter == "All Fuels"
    val activeUnit = remember(selectedFuelFilter, customFuelTypes) {
        if (isAllFuels) "" else FuelTypeCatalog.unitFor(selectedFuelFilter, customFuelTypes)
    }

    val filteredEntries = remember(entriesList, selectedFuelFilter) {
        if (isAllFuels) entriesList
        else entriesList.filter { it.effectiveFuelType.equals(selectedFuelFilter, ignoreCase = true) }
    }

    // Analytics summary (unit-safe when All Fuels is selected)
    val comparativeMetrics = remember(selectedBuses, filteredEntries, calculationsMap) {
        selectedBuses.map { busNo ->
            val busEntries = filteredEntries.filter { it.busNumber == busNo }
            val totalQty = busEntries.sumOf { it.dieselFilled }
            val totalPaid = busEntries.sumOf { it.amountPaid }
            val busCalcs = busEntries.mapNotNull { calculationsMap[it.id] }.filter { it.hasPrevious }
            val totalDistance = busCalcs.sumOf { it.distanceTravelled }
            val avgMileage = if (busCalcs.isNotEmpty()) busCalcs.map { it.mileage }.average() else 0.0
            val avgCostPerKm = if (totalDistance > 0) totalPaid / totalDistance else 0.0
            val refills = busEntries.size

            BusCompMetric(
                busNumber = busNo,
                totalQuantity = totalQty,
                totalSpend = totalPaid,
                totalDistance = totalDistance,
                avgMileage = avgMileage,
                avgCostPerKm = avgCostPerKm,
                refills = refills
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Compare Bus Fuel Metrics") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "Filter by fuel type:",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableFuelFilters.forEach { fuel ->
                    FilterChip(
                        selected = selectedFuelFilter == fuel,
                        onClick = { selectedFuelFilter = fuel },
                        label = { Text(fuel) }
                    )
                }
            }

            Text(
                "Select buses to compare:",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // Bus chips
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                buses.forEach { busNo ->
                    val isSelected = selectedBuses.contains(busNo)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedBuses = if (isSelected) {
                                selectedBuses - busNo
                            } else {
                                selectedBuses + busNo
                            }
                        },
                        label = { Text(busNo) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { selectedBuses = buses.toSet() },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5D6D7E))
                ) {
                    Text("Select All")
                }
                OutlinedButton(onClick = { selectedBuses = emptySet() }) {
                    Text("Clear")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (selectedBuses.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Select 2 or more buses to generate side-by-side comparisons.")
                }
            } else {
                Text(
                    if (isAllFuels) "Side-by-side Fuel Spend comparison:" else "Side-by-side $selectedFuelFilter Usage comparison:",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )

                // Comparison bar graph
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            if (isAllFuels) "Total Fuel Spend (INR — All Fuels Combined)"
                            else "$selectedFuelFilter Consumed (${FuelTypeCatalog.unitLabel(activeUnit)})",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(modifier = Modifier.height(16.dp))

                        val maxVal = comparativeMetrics.maxOfOrNull {
                            if (isAllFuels) it.totalSpend else it.totalQuantity
                        }?.takeIf { it > 0.0 } ?: 1.0
                        comparativeMetrics.forEach { metric ->
                            val value = if (isAllFuels) metric.totalSpend else metric.totalQuantity
                            val valueText = if (isAllFuels) {
                                "₹${String.format(Locale.US, "%,.0f", value)}"
                            } else {
                                "${String.format(Locale.US, "%.1f", value)} $activeUnit"
                            }
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(metric.busNumber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(valueText, fontSize = 12.sp)
                                }
                                val barFraction = (value / maxVal).toFloat().coerceIn(0.05f, 1f)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(barFraction)
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            Brush.horizontalGradient(
                                                colors = listOf(Color(0xFF2E3B4E), Color(0xFFF9A825))
                                            )
                                        )
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Comparative Table
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Comparative Performance Matrix",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        val effHeader = if (isAllFuels) "Spend" else FuelTypeCatalog.efficiencyLabel(activeUnit)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Bus", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            Text("Distance", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End)
                            Text(effHeader, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End)
                            Text("₹ / KM", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End)
                            Text("Refills", modifier = Modifier.weight(0.7f), fontWeight = FontWeight.Bold, fontSize = 11.sp, textAlign = TextAlign.End)
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        comparativeMetrics.forEach { metric ->
                            val midCell = if (isAllFuels) {
                                "₹${String.format(Locale.US, "%,.0f", metric.totalSpend)}"
                            } else if (metric.avgMileage > 0) {
                                "${String.format(Locale.US, "%.2f", metric.avgMileage)}"
                            } else {
                                "N/A"
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(metric.busNumber, modifier = Modifier.weight(1f), fontSize = 12.sp)
                                Text("${metric.totalDistance.toInt()} KM", modifier = Modifier.weight(1f), fontSize = 12.sp, textAlign = TextAlign.End)
                                Text(midCell, modifier = Modifier.weight(1f), fontSize = 12.sp, textAlign = TextAlign.End)
                                Text("₹${String.format(Locale.US, "%.1f", metric.avgCostPerKm)}", modifier = Modifier.weight(1f), fontSize = 12.sp, textAlign = TextAlign.End)
                                Text("${metric.refills}", modifier = Modifier.weight(0.7f), fontSize = 12.sp, textAlign = TextAlign.End)
                            }
                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                        }
                        if (isAllFuels) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                "Tip: Pick a single fuel type above to compare exact efficiency (${FuelTypeCatalog.efficiencyLabel("L")}, ${FuelTypeCatalog.efficiencyLabel("kg")}, ${FuelTypeCatalog.efficiencyLabel("kWh")}).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

data class BusCompMetric(
    val busNumber: String,
    val totalQuantity: Double,
    val totalSpend: Double,
    val totalDistance: Double,
    val avgMileage: Double,
    val avgCostPerKm: Double,
    val refills: Int
)

// --- 9. REPORTS SCREEN ---
@Composable
fun ReportsScreen(
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val entriesList by viewModel.entries.collectAsState()
    val customFuelTypes by viewModel.customFuelTypes.collectAsState()
    val calculationsMap = remember(entriesList, customFuelTypes) {
        viewModel.getCalculationsList(entriesList, customFuelTypes)
    }
    val context = LocalContext.current

    var filterBus by remember { mutableStateOf("All Buses") }
    var filterPump by remember { mutableStateOf("All Stations") }
    var filterFuelType by remember { mutableStateOf("All Fuel Types") }
    var reportType by remember { mutableStateOf("Monthly Report") } // "Monthly Report", "Exception Report"

    val pumps = remember(entriesList) {
        listOf("All Stations") + entriesList.map { it.petrolPumpName }.distinct()
    }
    val buses = remember(viewModel.buses.collectAsState().value) {
        listOf("All Buses") + viewModel.buses.value.map { it.busNumber }
    }
    val fuelTypes = remember(entriesList, customFuelTypes) {
        val usedTypes = entriesList.map { it.effectiveFuelType }.distinct()
        val optionTypes = FuelTypeCatalog.allOptions(customFuelTypes).map { it.name }
        listOf("All Fuel Types") + (optionTypes + usedTypes).distinct()
    }

    // Filtered lists for report compilation
    val filteredReports = remember(filterBus, filterPump, filterFuelType, reportType, entriesList, calculationsMap) {
        entriesList.filter { entry ->
            val matchesBus = filterBus == "All Buses" || entry.busNumber == filterBus
            val matchesPump = filterPump == "All Stations" || entry.petrolPumpName == filterPump
            val matchesFuel = filterFuelType == "All Fuel Types" ||
                entry.effectiveFuelType.equals(filterFuelType, ignoreCase = true)
            val matchesType = when (reportType) {
                "Exception Report" -> {
                    val calcs = calculationsMap[entry.id]
                    calcs != null &&
                        calcs.hasPrevious &&
                        FuelTypeCatalog.isLiquidFuel(calcs.unit) &&
                        calcs.mileage < 4.0
                }
                else -> true
            }
            matchesBus && matchesPump && matchesFuel && matchesType
        }
    }

    val filteredBreakdown = remember(filteredReports, calculationsMap, customFuelTypes) {
        viewModel.getFuelBreakdown(filteredReports, calculationsMap, customFuelTypes)
    }
    val filteredSpend = filteredReports.sumOf { it.amountPaid }
    val filteredDistance = filteredReports.mapNotNull { calculationsMap[it.id] }
        .filter { it.hasPrevious }
        .sumOf { it.distanceTravelled }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Generate Operational Reports") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Filters Card
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Report Parameters", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)

                    // Report Type Tab Selector
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Monthly Report", "Exception Report").forEach { type ->
                            ElevatedButton(
                                onClick = { reportType = type },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.elevatedButtonColors(
                                    containerColor = if (reportType == type) Color(0xFFF9A825) else MaterialTheme.colorScheme.surface
                                )
                            ) {
                                Text(
                                    type,
                                    fontSize = 11.sp,
                                    color = if (reportType == type) Color.White else Color.Unspecified
                                )
                            }
                        }
                    }

                    // Fuel Type filter dropdown
                    var expandedFuel by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = filterFuelType,
                            onValueChange = {},
                            label = { Text("Fuel Type Filter") },
                            readOnly = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reports_fuel_type_filter"),
                            trailingIcon = {
                                IconButton(onClick = { expandedFuel = true }) {
                                    Icon(Icons.Filled.ArrowDropDown, contentDescription = "Select Fuel Type")
                                }
                            }
                        )
                        DropdownMenu(expanded = expandedFuel, onDismissRequest = { expandedFuel = false }, modifier = Modifier.fillMaxWidth()) {
                            fuelTypes.forEach { fuel ->
                                DropdownMenuItem(text = { Text(fuel) }, onClick = { filterFuelType = fuel; expandedFuel = false })
                            }
                        }
                    }

                    // Bus selection dropdown
                    var expandedBus by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = filterBus,
                            onValueChange = {},
                            label = { Text("Bus Filter") },
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                IconButton(onClick = { expandedBus = true }) {
                                    Icon(Icons.Filled.ArrowDropDown, contentDescription = "Select Bus")
                                }
                            }
                        )
                        DropdownMenu(expanded = expandedBus, onDismissRequest = { expandedBus = false }, modifier = Modifier.fillMaxWidth()) {
                            buses.forEach { bus ->
                                DropdownMenuItem(text = { Text(bus) }, onClick = { filterBus = bus; expandedBus = false })
                            }
                        }
                    }

                    // Station selection dropdown
                    var expandedPump by remember { mutableStateOf(false) }
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = filterPump,
                            onValueChange = {},
                            label = { Text("Fuel Station / Pump Filter") },
                            readOnly = true,
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                IconButton(onClick = { expandedPump = true }) {
                                    Icon(Icons.Filled.ArrowDropDown, contentDescription = "Select Fuel Station")
                                }
                            }
                        )
                        DropdownMenu(expanded = expandedPump, onDismissRequest = { expandedPump = false }, modifier = Modifier.fillMaxWidth()) {
                            pumps.forEach { pump ->
                                DropdownMenuItem(text = { Text(pump) }, onClick = { filterPump = pump; expandedPump = false })
                            }
                        }
                    }
                }
            }

            // Summary: Combined + Per Fuel Type
            FuelBreakdownSection(
                summaries = filteredBreakdown,
                totalSpend = filteredSpend,
                totalRefills = filteredReports.size,
                totalDistance = filteredDistance,
                title = "Summary (Combined & Per Fuel Type)"
            )

            // Export Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        Toast.makeText(context, "Exporting report to Excel...\nSaved in /Downloads/FuelReport.xlsx", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E824C))
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export Excel")
                }
                Button(
                    onClick = {
                        Toast.makeText(context, "Exporting report to PDF...\nSaved in /Downloads/FuelReport.pdf", Toast.LENGTH_LONG).show()
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC0392B))
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Export PDF")
                }
            }

            Text(
                "Report Outputs (${filteredReports.size} items compiled)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            // Dynamic Report List Table
            if (filteredReports.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No records match your selected report query.")
                }
            } else {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        filteredReports.forEach { entry ->
                            val calcs = calculationsMap[entry.id] ?: EntryCalculations(0.0, 0.0, 0.0, false)
                            val entryFuel = entry.effectiveFuelType
                            val entryUnit = entry.effectiveUnit(customFuelTypes)
                            val effLabel = FuelTypeCatalog.efficiencyLabel(entryUnit)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1.5f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(entry.busNumber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        FuelTypeBadge(fuelType = entryFuel)
                                    }
                                    Text("Bill: ${entry.billNumber} | Date: ${entry.entryDate}", fontSize = 11.sp, color = Color.Gray)
                                    Text("Station: ${entry.petrolPumpName}", fontSize = 11.sp, color = Color.Gray)
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.End
                                ) {
                                    Text("₹${String.format(Locale.US, "%,.1f", entry.amountPaid)}", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("${entry.dieselFilled} $entryUnit @ ₹${entry.dieselRate}/$entryUnit", fontSize = 11.sp, color = Color.Gray)
                                    if (calcs.hasPrevious) {
                                        val isLowLiquid = FuelTypeCatalog.isLiquidFuel(entryUnit) && calcs.mileage < 4.0
                                        Text(
                                            "Eff: ${String.format(Locale.US, "%.2f", calcs.mileage)} $effLabel",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isLowLiquid) Color.Red else Color(0xFF00796B)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }
        }
    }
}

// --- 10. AUDIT LOGS SCREEN ---
@Composable
fun AuditLogsScreen(
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val logsList by viewModel.auditLogs.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Permanent Audit Trails") },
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
                .padding(16.dp)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "Information Integrity System",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "Every single revision to the entries is logged here. Logged items cannot be deleted or altered.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (logsList.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("No audit log records recorded yet.")
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(logsList) { log ->
                        val logDate = SimpleDateFormat("dd-MMM-yyyy HH:mm:ss", Locale.US).format(Date(log.timestamp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, Color.Red.copy(alpha = 0.15f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        "Modified By: ${log.editedBy}",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        logDate,
                                        fontSize = 11.sp,
                                        color = Color.Gray
                                    )
                                }
                                Text("Device: ${log.device}", fontSize = 11.sp, color = Color.Gray)
                                Text("Linked Entry ID: #${log.entryId.take(8)}", fontSize = 11.sp, fontWeight = FontWeight.Bold)

                                Spacer(modifier = Modifier.height(8.dp))

                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Original Log", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = Color.Gray)
                                        Text(log.previousValues, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Revised Log", fontWeight = FontWeight.Bold, fontSize = 11.sp, color = Color(0xFF00796B))
                                        Text(log.newValues, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                    "Reason for revision: \"${log.reason}\"",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFC0392B)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- 11. FLEET MANAGER / BUS MASTER SCREEN ---
@Composable
fun BusMasterListScreen(
    viewModel: DieselViewModel,
    onNavigate: (Screen) -> Unit,
    onBack: () -> Unit
) {
    val buses by viewModel.buses.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Fleet Bus Master") },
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
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigate(Screen.AddEditBus(null)) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add Bus")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(buses) { bus ->
                    Card(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(bus.busNumber, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                Text("Registration: ${bus.registrationNumber}", style = MaterialTheme.typography.bodySmall)
                                Text("Driver: ${bus.driverName} (${bus.driverMobile})", style = MaterialTheme.typography.bodySmall)
                                Text("Route: ${bus.route}", style = MaterialTheme.typography.bodySmall)
                                Text("Capacity: ${bus.capacity} Students", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { onNavigate(Screen.AddEditBus(bus)) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit Bus", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { onNavigate(Screen.UsersMasterList) },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(Icons.Filled.People, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Manage Operator User Accounts")
            }
        }
    }
}

// --- 12. ADD / EDIT BUS SCREEN ---
@Composable
fun AddEditBusScreen(
    busToEdit: Bus?,
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var busNumber by remember { mutableStateOf(busToEdit?.busNumber ?: "") }
    var regNumber by remember { mutableStateOf(busToEdit?.registrationNumber ?: "") }
    var route by remember { mutableStateOf(busToEdit?.route ?: "") }
    var driverName by remember { mutableStateOf(busToEdit?.driverName ?: "") }
    var driverMobile by remember { mutableStateOf(busToEdit?.driverMobile ?: "") }
    var capacityStr by remember { mutableStateOf(busToEdit?.capacity?.toString() ?: "40") }
    var isActive by remember { mutableStateOf(busToEdit?.isActive ?: true) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (busToEdit == null) "Add School Bus" else "Edit School Bus") },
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            OutlinedTextField(
                value = busNumber,
                onValueChange = { busNumber = it },
                label = { Text("Bus Identifier (e.g. Bus 05)") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = regNumber,
                onValueChange = { regNumber = it },
                label = { Text("Registration Number") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = route,
                onValueChange = { route = it },
                label = { Text("Operational Route Details") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = driverName,
                onValueChange = { driverName = it },
                label = { Text("Assigned Driver Name") },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = driverMobile,
                onValueChange = { driverMobile = it },
                label = { Text("Driver Phone Number") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = capacityStr,
                onValueChange = { capacityStr = it },
                label = { Text("Seating Capacity") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Fleet Operational Status", fontWeight = FontWeight.Bold)
                Switch(checked = isActive, onCheckedChange = { isActive = it })
            }

            Spacer(modifier = Modifier.weight(1f))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                    Text("Cancel")
                }
                Button(
                    onClick = {
                        if (busNumber.isBlank() || regNumber.isBlank()) {
                            Toast.makeText(context, "Identifier & Registration details required.", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        val cap = capacityStr.toIntOrNull() ?: 40
                        val bus = Bus(
                            id = busToEdit?.id ?: "",
                            schoolId = busToEdit?.schoolId ?: viewModel.currentUser.value?.schoolId.orEmpty(),
                            companyCode = busToEdit?.companyCode ?: viewModel.currentUser.value?.effectiveCompanyCode,
                            busNumber = busNumber,
                            registrationNumber = regNumber,
                            route = route,
                            driverName = driverName,
                            driverMobile = driverMobile,
                            capacity = cap,
                            isActive = isActive
                        )
                        if (busToEdit == null) {
                            viewModel.addBus(bus)
                        } else {
                            viewModel.updateBus(bus)
                        }
                        Toast.makeText(context, "Bus registered successfully!", Toast.LENGTH_SHORT).show()
                        onBack()
                    },
                    modifier = Modifier.weight(1.5f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text("Save Bus details")
                }
            }
        }
    }
}

// --- 13. USERS MASTER LIST SCREEN ---
@Composable
fun UsersMasterListScreen(
    viewModel: DieselViewModel,
    onNavigate: (Screen) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val rawUsers by viewModel.users.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val users = remember(rawUsers, currentUser) {
        rawUsers.filter {
            it.schoolId == currentUser?.schoolId &&
                it.effectiveCompanyCode == currentUser?.effectiveCompanyCode
        }
    }
    val isLoading by viewModel.isLoading.collectAsState()
    var userPendingDelete by remember { mutableStateOf<User?>(null) }
    var userPendingReset by remember { mutableStateOf<User?>(null) }
    var tempCredentialsResult by remember { mutableStateOf<OperatorResetResult?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Logbook Operators Accounts") },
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
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigate(Screen.AddEditUser(null)) },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add User")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
        ) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(users, key = { it.id.ifBlank { it.email } }) { u ->
                    val roleLabel = AuthUtils.displayRole(u.role)
                    val isOwner = AuthUtils.isOwnerRole(u.role)
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(u.userName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                    Text("Login ID: ${u.loginId.ifBlank { AuthUtils.emailToLoginId(u.email) }}", style = MaterialTheme.typography.bodySmall)
                                    Text("Phone: ${u.mobileNumber}", style = MaterialTheme.typography.bodySmall)
                                    if (!u.employeeId.isNullOrBlank()) {
                                        Text("Employee ID: ${u.employeeId}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "Role: $roleLabel",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isOwner) Color(0xFF7B1FA2) else Color(0xFF00796B)
                                        )
                                        Text(
                                            text = if (u.isActive) "Active" else "Inactive",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                            color = if (u.isActive) Color(0xFF2E7D32) else Color(0xFFC62828)
                                        )
                                    }
                                    if (u.mustChangePassword && u.isActive && !isOwner) {
                                        Text(
                                            text = "Password change required on first login",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFE65100)
                                        )
                                    }
                                    if (!u.replacedByUid.isNullOrBlank() && !isOwner) {
                                        Text(
                                            text = "Replaced via access reset (past entries preserved)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onNavigate(Screen.AddEditUser(u)) }) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit User", tint = MaterialTheme.colorScheme.primary)
                                    }
                                    if (!isOwner && u.id != currentUser?.id) {
                                        IconButton(onClick = { userPendingDelete = u }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete Operator", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                            if (!isOwner && u.id != currentUser?.id) {
                                OutlinedButton(
                                    onClick = { userPendingReset = u },
                                    enabled = !isLoading,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reset_operator_access_button_${u.loginId}")
                                ) {
                                    Icon(Icons.Filled.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Reset Operator access")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    userPendingReset?.let { target ->
        ResetOperatorConfirmDialog(
            targetOperator = target,
            isLoading = isLoading,
            onDismiss = { userPendingReset = null },
            onConfirm = { newLoginId ->
                viewModel.resetOperatorAccess(
                    oldOperator = target,
                    newLoginId = newLoginId,
                    onSuccess = { resetResult ->
                        userPendingReset = null
                        tempCredentialsResult = resetResult
                    },
                    onError = { err ->
                        Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                    }
                )
            }
        )
    }

    tempCredentialsResult?.let { result ->
        OneTimeTempCredentialsDialog(
            result = result,
            companyCode = currentUser?.effectiveCompanyCode,
            onDone = {
                // Clear temporary password from memory immediately after dismissal
                tempCredentialsResult = null
            }
        )
    }

    userPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { userPendingDelete = null },
            title = { Text("Remove Operator?") },
            text = {
                Text(
                    "Removing ${target.userName} (${target.loginId}) will immediately revoke their access to log in and sync data on all devices.\n\nNote: To also remove the underlying email credential, delete it in Firebase Console → Authentication."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteUser(target) { err ->
                            if (err != null) {
                                Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Operator removed successfully.", Toast.LENGTH_SHORT).show()
                            }
                        }
                        userPendingDelete = null
                    }
                ) {
                    Text("Remove", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { userPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// --- 14. ADD / EDIT USER SCREEN ---
@Composable
fun AddEditUserScreen(
    userToEdit: User?,
    viewModel: DieselViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val currentUser by viewModel.currentUser.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val isEditing = userToEdit != null

    var userName by remember { mutableStateOf(userToEdit?.userName ?: "") }
    var mobileNumber by remember { mutableStateOf(userToEdit?.mobileNumber ?: "") }
    var loginId by remember {
        mutableStateOf(
            userToEdit?.loginId?.ifBlank { AuthUtils.emailToLoginId(userToEdit.email) } ?: ""
        )
    }
    var password by remember { mutableStateOf("") }
    var isActive by remember { mutableStateOf(userToEdit?.isActive ?: true) }
    var employeeId by remember { mutableStateOf(userToEdit?.employeeId ?: "") }

    // Error states
    var nameError by remember { mutableStateOf<String?>(null) }
    var loginIdError by remember { mutableStateOf<String?>(null) }
    var phoneError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var generalError by remember { mutableStateOf<String?>(null) }

    // Success state for subsequent creation
    var isSavedSuccessfully by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (!isEditing) "Create Operator Account" else "Edit User Account") },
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
            if (isSavedSuccessfully) {
                Card(
                    modifier = Modifier.fillMaxWidth().testTag("add_user_success_card"),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFFE8F5E9)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Color(0xFF81C784))
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = "Success",
                            tint = Color(0xFF2E7D32),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Operator account created successfully.",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1B5E20)
                        )
                        val codeHint = currentUser?.effectiveCompanyCode?.let {
                            if (it == CompanyDefaults.DEFAULT_COMPANY_CODE) "leave Company Code blank" else "Company Code '$it'"
                        } ?: "their Company Code"
                        Text(
                            text = "This Operator can now sign in from any device using $codeHint, their Login ID, and password.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF2E7D32),
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        userName = ""
                        mobileNumber = ""
                        loginId = ""
                        password = ""
                        isActive = true
                        employeeId = ""
                        nameError = null
                        loginIdError = null
                        phoneError = null
                        passwordError = null
                        generalError = null
                        isSavedSuccessfully = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("add_user_create_another_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Create Another Operator")
                }

                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("add_user_return_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Return to Operator List")
                }
            } else {
                if (generalError != null) {
                    Text(
                        text = generalError ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Start).testTag("add_user_general_error")
                    )
                }

                OutlinedTextField(
                    value = userName,
                    onValueChange = {
                        userName = it
                        if (nameError != null) nameError = null
                    },
                    label = { Text("Display Name (Full Name)") },
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                    modifier = Modifier.fillMaxWidth().testTag("add_user_name_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                OutlinedTextField(
                    value = loginId,
                    onValueChange = {
                        loginId = it
                        if (loginIdError != null) loginIdError = null
                    },
                    label = { Text("Login ID (e.g. op1)") },
                    readOnly = isEditing,
                    enabled = !isLoading && !isEditing,
                    isError = loginIdError != null,
                    supportingText = {
                        val preview = AuthUtils.loginIdToEmail(
                            loginId.ifBlank { "op1" },
                            currentUser?.effectiveCompanyCode
                        )
                        Text(loginIdError ?: "Firebase Auth ID: $preview")
                    },
                    modifier = Modifier.fillMaxWidth().testTag("add_user_email_input"),
                    singleLine = true
                )

                OutlinedTextField(
                    value = mobileNumber,
                    onValueChange = {
                        mobileNumber = it
                        if (phoneError != null) phoneError = null
                    },
                    label = { Text("Phone Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    isError = phoneError != null,
                    supportingText = phoneError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                    modifier = Modifier.fillMaxWidth().testTag("add_user_phone_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                if (!isEditing) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                if (passwordError != null) passwordError = null
                            },
                            label = { Text("Password (min 6 chars)") },
                            visualTransformation = PasswordVisualTransformation(),
                            isError = passwordError != null,
                            supportingText = passwordError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                            modifier = Modifier.weight(1f).testTag("add_user_password_input"),
                            singleLine = true,
                            enabled = !isLoading
                        )
                        Button(
                            onClick = {
                                val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
                                password = (1..8).map { chars.random() }.joinToString("")
                                passwordError = null
                            },
                            modifier = Modifier.height(56.dp),
                            enabled = !isLoading
                        ) {
                            Text("Generate", fontSize = 12.sp)
                        }
                    }
                } else {
                    Text(
                        text = "Passwords are managed securely by Firebase Authentication and are never stored in the database.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Start)
                    )
                }

                OutlinedTextField(
                    value = AuthUtils.displayRole(userToEdit?.role ?: User.ROLE_OPERATOR),
                    onValueChange = {},
                    label = { Text("System Role") },
                    readOnly = true,
                    enabled = false,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = employeeId,
                    onValueChange = { employeeId = it },
                    label = { Text("Employee ID (Optional)") },
                    modifier = Modifier.fillMaxWidth().testTag("add_user_empid_input"),
                    singleLine = true,
                    enabled = !isLoading
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Account Enabled", fontWeight = FontWeight.Bold)
                    Switch(
                        checked = isActive,
                        onCheckedChange = { isActive = it },
                        enabled = !isLoading && !(isEditing && AuthUtils.isOwnerRole(userToEdit?.role)),
                        modifier = Modifier.testTag("add_user_active_switch")
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onBack,
                        enabled = !isLoading,
                        modifier = Modifier.weight(1f).testTag("add_user_cancel_button")
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            nameError = if (userName.isBlank()) "Display Name is required" else null
                            loginIdError = if (!isEditing) AuthUtils.validateLoginId(loginId) else null
                            phoneError = when {
                                mobileNumber.isBlank() -> "Phone Number is required"
                                mobileNumber.trim().length < 10 -> "Enter a valid 10-digit phone number"
                                else -> null
                            }
                            passwordError = if (!isEditing) {
                                when {
                                    password.isBlank() -> "Password is required"
                                    password.length < AuthUtils.MIN_PASSWORD_LENGTH ->
                                        "Password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters"
                                    else -> null
                                }
                            } else null

                            if (nameError != null || loginIdError != null || phoneError != null || passwordError != null) {
                                generalError = "Please correct the highlighted errors."
                                return@Button
                            }

                            if (!isEditing) {
                                viewModel.createOperator(
                                    userName = userName.trim(),
                                    mobileNumber = mobileNumber.trim(),
                                    loginId = loginId.trim(),
                                    password = password,
                                    employeeId = employeeId.trim().ifBlank { null },
                                    isActive = isActive,
                                    onSuccess = {
                                        isSavedSuccessfully = true
                                        generalError = null
                                        Toast.makeText(context, "Operator account created successfully.", Toast.LENGTH_SHORT).show()
                                    },
                                    onError = { err ->
                                        generalError = err
                                    }
                                )
                            } else {
                                val updated = userToEdit!!.copy(
                                    userName = userName.trim(),
                                    mobileNumber = mobileNumber.trim(),
                                    isActive = isActive,
                                    employeeId = employeeId.trim().ifBlank { null }
                                )
                                viewModel.updateUser(updated) { err ->
                                    if (err != null) {
                                        generalError = err
                                    } else {
                                        Toast.makeText(context, "Account updated successfully!", Toast.LENGTH_SHORT).show()
                                        onBack()
                                    }
                                }
                            }
                        },
                        enabled = !isLoading,
                        modifier = Modifier.weight(1.5f).testTag("add_user_submit_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(if (!isEditing) "Create Operator" else "Save Changes")
                        }
                    }
                }
            }
        }
    }
}

// --- 15. CUSTOM CHARTS DRAWINGS ---
@Composable
fun DonutChart(data: List<Pair<String, Double>>, modifier: Modifier = Modifier) {
    val total = data.sumOf { it.second }
    if (total == 0.0) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("No Data", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    val colors = listOf(
        Color(0xFF6750A4), Color(0xFF625B71), Color(0xFF7D5260),
        Color(0xFFB3261E), Color(0xFFE91E63), Color(0xFF9C27B0),
        Color(0xFF00BCD4), Color(0xFF4CAF50), Color(0xFFE91E63)
    )

    Canvas(modifier = modifier) {
        var startAngle = -90f
        val strokeWidth = size.minDimension * 0.18f

        data.forEachIndexed { index, pair ->
            val sweepAngle = ((pair.second / total) * 360f).toFloat()
            val color = colors[index % colors.size]
            drawArc(
                color = color,
                startAngle = startAngle,
                sweepAngle = sweepAngle,
                useCenter = false,
                style = Stroke(width = strokeWidth)
            )
            startAngle += sweepAngle
        }
    }
}

@Composable
fun TrendLineChart(points: List<Double>, labels: List<String>, modifier: Modifier = Modifier) {
    if (points.isEmpty()) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("No Trend Lines", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    val maxVal = points.maxOrNull() ?: 1.0
    val minVal = points.minOrNull() ?: 0.0
    val range = if (maxVal - minVal == 0.0) 1.0 else maxVal - minVal

    val primaryColor = Color(0xFFF9A825)
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.12f)

    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val padding = 40f
        val chartWidth = width - padding * 2
        val chartHeight = height - padding * 2

        // Draw horizontal grid lines
        for (i in 0..4) {
            val y = padding + chartHeight * (i / 4f)
            drawLine(
                color = gridColor,
                start = Offset(padding, y),
                end = Offset(width - padding, y),
                strokeWidth = 2f
            )
        }

        // Draw trend path
        val stepX = if (points.size > 1) chartWidth / (points.size - 1) else chartWidth
        val coordinates = points.mapIndexed { index, value ->
            val x = padding + index * stepX
            val normY = (value - minVal) / range
            val y = padding + chartHeight - (normY * chartHeight).toFloat()
            Offset(x, y)
        }

        val path = Path().apply {
            if (coordinates.isNotEmpty()) {
                moveTo(coordinates.first().x, coordinates.first().y)
                for (i in 1 until coordinates.size) {
                    lineTo(coordinates[i].x, coordinates[i].y)
                }
            }
        }

        drawPath(
            path = path,
            color = primaryColor,
            style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Draw points
        coordinates.forEach { pt ->
            drawCircle(
                color = primaryColor,
                radius = 10f,
                center = pt
            )
            drawCircle(
                color = Color.White,
                radius = 5f,
                center = pt
            )
        }
    }
}

// FlowRow support for chips in compare screen
@Composable
fun FlowRow(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable () -> Unit
) {
    androidx.compose.foundation.layout.FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement
    ) {
        content()
    }
}

@Composable
fun OnboardingCreateOperatorScreen(
    viewModel: DieselViewModel,
    onLogout: () -> Unit,
    onContinueToDashboard: () -> Unit
) {
    val context = LocalContext.current
    val currentUser by viewModel.currentUser.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    var operatorName by remember { mutableStateOf("") }
    var mobileNumber by remember { mutableStateOf("") }
    var emailOptional by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var employeeIdOptional by remember { mutableStateOf("") }

    // Error states
    var nameError by remember { mutableStateOf<String?>(null) }
    var phoneError by remember { mutableStateOf<String?>(null) }
    var usernameError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var generalError by remember { mutableStateOf<String?>(null) }

    // Success state
    var isCreatedSuccessfully by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Set Up Operator Account") },
                actions = {
                    TextButton(onClick = onLogout, modifier = Modifier.testTag("onb_operator_logout_button")) {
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
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isCreatedSuccessfully) {
                    Card(
                        modifier = Modifier.fillMaxWidth().testTag("onb_success_card"),
                        colors = CardDefaults.cardColors(
                            containerColor = Color(0xFFE8F5E9)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFF81C784))
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Filled.CheckCircle,
                                contentDescription = "Success",
                                tint = Color(0xFF2E7D32),
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "Operator account created successfully.",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF1B5E20)
                            )
                            Text(
                                text = "Your first operator account is ready. You can now access the full application dashboard or add more operator accounts if needed.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFF2E7D32),
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = onContinueToDashboard,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onb_continue_dashboard_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Continue to Dashboard")
                    }

                    OutlinedButton(
                        onClick = {
                            operatorName = ""
                            mobileNumber = ""
                            emailOptional = ""
                            username = ""
                            password = ""
                            employeeIdOptional = ""
                            nameError = null
                            phoneError = null
                            usernameError = null
                            passwordError = null
                            generalError = null
                            isCreatedSuccessfully = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onb_create_another_operator_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Create Another Operator")
                    }
                } else {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        ),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Welcome!",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Welcome! Before you begin, please create your first Operator account. This Operator will be responsible for entering the daily fuel consumption details for your school's buses. You can add more Operators later from the User Management section.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f))
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text("Company Code: ${currentUser?.effectiveCompanyCode ?: CompanyDefaults.DEFAULT_COMPANY_CODE}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            Text("School ID: ${currentUser?.schoolId ?: "Pending"}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                            Text("Owner ID: ${currentUser?.ownerId ?: "Pending"}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    if (generalError != null) {
                        Text(
                            text = generalError ?: "",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("onb_general_error")
                        )
                    }

                    OutlinedTextField(
                        value = operatorName,
                        onValueChange = {
                            operatorName = it
                            if (nameError != null) nameError = null
                        },
                        label = { Text("Operator Full Name") },
                        leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                        isError = nameError != null,
                        supportingText = nameError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                        modifier = Modifier.fillMaxWidth().testTag("onb_operator_name_input"),
                        singleLine = true,
                        enabled = !isLoading
                    )

                    OutlinedTextField(
                        value = mobileNumber,
                        onValueChange = {
                            mobileNumber = it
                            if (phoneError != null) phoneError = null
                        },
                        label = { Text("Mobile Number") },
                        leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
                        isError = phoneError != null,
                        supportingText = phoneError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                        modifier = Modifier.fillMaxWidth().testTag("onb_operator_phone_input"),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        enabled = !isLoading
                    )

                    OutlinedTextField(
                        value = emailOptional,
                        onValueChange = { emailOptional = it },
                        label = { Text("Email (Optional)") },
                        leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth().testTag("onb_operator_email_input"),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        enabled = !isLoading
                    )

                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            username = it
                            if (usernameError != null) usernameError = null
                        },
                        label = { Text("Login ID (e.g. op1)") },
                        leadingIcon = { Icon(Icons.Filled.Badge, contentDescription = null) },
                        isError = usernameError != null,
                        supportingText = {
                            val preview = AuthUtils.loginIdToEmail(
                                username.ifBlank { "op1" },
                                currentUser?.effectiveCompanyCode
                            )
                            Text(usernameError ?: "Firebase Auth ID: $preview")
                        },
                        modifier = Modifier.fillMaxWidth().testTag("onb_operator_username_input"),
                        singleLine = true,
                        enabled = !isLoading
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                if (passwordError != null) passwordError = null
                            },
                            label = { Text("Password (min 6 chars)") },
                            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                            isError = passwordError != null,
                            supportingText = passwordError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                            modifier = Modifier.weight(1f).testTag("onb_operator_password_input"),
                            singleLine = true,
                            enabled = !isLoading
                        )
                        Button(
                            onClick = {
                                val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
                                password = (1..8).map { chars.random() }.joinToString("")
                                passwordError = null
                            },
                            modifier = Modifier.height(56.dp).testTag("onb_operator_gen_pass_button"),
                            enabled = !isLoading
                        ) {
                            Text("Generate", fontSize = 12.sp)
                        }
                    }

                    OutlinedTextField(
                        value = employeeIdOptional,
                        onValueChange = { employeeIdOptional = it },
                        label = { Text("Employee ID (Optional)") },
                        leadingIcon = { Icon(Icons.Filled.Fingerprint, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth().testTag("onb_operator_empid_input"),
                        singleLine = true,
                        enabled = !isLoading
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            nameError = if (operatorName.isBlank()) "Operator Name is required" else null
                            phoneError = if (mobileNumber.isBlank()) "Mobile Number is required" else if (mobileNumber.trim().length < 10) "Enter a valid 10-digit mobile number" else null
                            usernameError = AuthUtils.validateLoginId(username)
                            passwordError = when {
                                password.isBlank() -> "Password is required"
                                password.trim().length < AuthUtils.MIN_PASSWORD_LENGTH ->
                                    "Password must be at least ${AuthUtils.MIN_PASSWORD_LENGTH} characters"
                                else -> null
                            }

                            if (nameError != null || phoneError != null || usernameError != null || passwordError != null) {
                                generalError = "Please correct the highlighted errors."
                                return@Button
                            }

                            viewModel.createOperator(
                                userName = operatorName.trim(),
                                mobileNumber = mobileNumber.trim(),
                                loginId = username.trim(),
                                password = password.trim(),
                                employeeId = employeeIdOptional.trim().ifBlank { null },
                                isActive = true,
                                onSuccess = {
                                    isCreatedSuccessfully = true
                                    generalError = null
                                    Toast.makeText(context, "Operator account created successfully.", Toast.LENGTH_LONG).show()
                                },
                                onError = { err ->
                                    generalError = err
                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onb_operator_submit_button"),
                        shape = RoundedCornerShape(12.dp),
                        enabled = !isLoading
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Creating Operator...")
                        } else {
                            Text("Create Operator")
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            operatorName = ""
                            mobileNumber = ""
                            emailOptional = ""
                            username = ""
                            password = ""
                            employeeIdOptional = ""
                            nameError = null
                            phoneError = null
                            usernameError = null
                            passwordError = null
                            generalError = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onb_operator_reset_button"),
                        shape = RoundedCornerShape(12.dp),
                        enabled = !isLoading
                    ) {
                        Text("Reset/Clear Form")
                    }

                    OutlinedButton(
                        onClick = onLogout,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("onb_operator_cancel_button"),
                        shape = RoundedCornerShape(12.dp),
                        enabled = !isLoading
                    ) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}
