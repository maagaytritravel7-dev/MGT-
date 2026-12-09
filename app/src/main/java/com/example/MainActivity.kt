package com.example

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.ai.AkkuAssistantDialog
import com.example.ui.auth.LoginScreen
import com.example.ui.bookings.BookingsScreen
import com.example.ui.components.BrandLogoAvatar
import com.example.ui.dashboard.DashboardScreen
import com.example.ui.drivers.DriversScreen
import com.example.ui.reports.ReportsScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.*
import com.example.ui.vehicles.VehiclesScreen
import com.example.viewmodel.MainViewModel
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import org.maplibre.android.MapLibre

private const val APP_CHECK_TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) {
            Log.w(APP_CHECK_TAG, "FirebaseApp not configured yet; skipping AppCheck installation.")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(APP_CHECK_TAG, "App Check debug secret configured successfully.")
            }
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
        } else {
            val resId = context.resources.getIdentifier(RECAPTCHA_SITE_KEY_RES, "string", context.packageName)
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                }
            }
        }
    } catch (e: Exception) {
        Log.e(APP_CHECK_TAG, "Failed to initialize Firebase App Check", e)
    }
}

private data class NavTabItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val APP_TABS = listOf(
    NavTabItem("dashboard", "Dashboard", Icons.Default.Dashboard),
    NavTabItem("bookings", "Bookings", Icons.Default.EventNote),
    NavTabItem("drivers", "Drivers", Icons.Default.Badge),
    NavTabItem("vehicles", "Vehicles", Icons.Default.DirectionsCar),
    NavTabItem("reports", "Reports", Icons.Default.BarChart),
    NavTabItem("settings", "Settings", Icons.Default.Settings)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        MapLibre.getInstance(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureAppCheck(this, intent)

        setContent {
            MGTravelsTheme {
                val viewModel: MainViewModel = viewModel()
                val currentUser by viewModel.currentUser.collectAsState()
                val statusBanner by viewModel.statusBanner.collectAsState()

                var currentTab by remember { mutableStateOf("dashboard") }
                var selectedBookingId by remember { mutableStateOf<String?>(null) }
                var showAkkuDialog by remember { mutableStateOf(false) }
                var showRemindersDialog by remember { mutableStateOf(false) }

                var triggerNewBooking by remember { mutableStateOf(false) }
                var triggerNewDriver by remember { mutableStateOf(false) }
                var triggerNewVehicle by remember { mutableStateOf(false) }
                var triggerNewExpense by remember { mutableStateOf(false) }

                val snackbarHostState = remember { SnackbarHostState() }
                LaunchedEffect(statusBanner) {
                    statusBanner?.let { msg ->
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearBanner()
                    }
                }

                if (currentUser == null) {
                    LoginScreen(viewModel = viewModel)
                } else {
                    val reminders = viewModel.getActiveReminders()

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val isWide = maxWidth >= 720.dp

                        if (isWide) {
                            // DESKTOP / TABLET LAYOUT WITH DARK NAVY SIDEBAR (exact match to wide reference!)
                            Row(modifier = Modifier.fillMaxSize()) {
                                DesktopSidebar(
                                    currentTab = currentTab,
                                    userName = currentUser?.fullName ?: "Administrator",
                                    onSelectTab = { tab ->
                                        selectedBookingId = null
                                        currentTab = tab
                                    },
                                    onOpenAkku = { showAkkuDialog = true }
                                )

                                Scaffold(
                                    modifier = Modifier.weight(1f),
                                    containerColor = CanvasLight,
                                    snackbarHost = { SnackbarHost(snackbarHostState) },
                                    topBar = {
                                        ReferenceTopHeader(
                                            showLogo = false,
                                            title = APP_TABS.firstOrNull { it.route == currentTab }?.label ?: "Dashboard",
                                            subtitle = "MG Travels Management",
                                            reminderCount = reminders.size,
                                            onOpenAkku = { showAkkuDialog = true },
                                            onOpenReminders = { showRemindersDialog = true }
                                        )
                                    }
                                ) { innerPadding ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(innerPadding)
                                    ) {
                                        MainScreenContent(
                                            currentTab = currentTab,
                                            viewModel = viewModel,
                                            selectedBookingId = selectedBookingId,
                                            onSelectBooking = { id -> selectedBookingId = id },
                                            onNavigate = { tab ->
                                                selectedBookingId = null
                                                currentTab = tab
                                            },
                                            triggerNewBooking = triggerNewBooking,
                                            onConsumeNewBooking = { triggerNewBooking = false },
                                            triggerNewDriver = triggerNewDriver,
                                            onConsumeNewDriver = { triggerNewDriver = false },
                                            triggerNewVehicle = triggerNewVehicle,
                                            onConsumeNewVehicle = { triggerNewVehicle = false },
                                            triggerNewExpense = triggerNewExpense,
                                            onConsumeNewExpense = { triggerNewExpense = false },
                                            onOpenNewBooking = {
                                                selectedBookingId = null
                                                currentTab = "bookings"
                                                triggerNewBooking = true
                                            },
                                            onOpenAddDriver = {
                                                currentTab = "drivers"
                                                triggerNewDriver = true
                                            },
                                            onOpenAddVehicle = {
                                                currentTab = "vehicles"
                                                triggerNewVehicle = true
                                            },
                                            onOpenReceivePayment = {
                                                currentTab = "bookings"
                                            },
                                            onOpenAddExpense = {
                                                currentTab = "reports"
                                                triggerNewExpense = true
                                            },
                                            onOpenAkku = { showAkkuDialog = true }
                                        )
                                    }
                                }
                            }
                        } else {
                            // COMPACT MOBILE LAYOUT (Reference top header + 6-tab bottom bar)
                            Scaffold(
                                modifier = Modifier.fillMaxSize(),
                                containerColor = CanvasLight,
                                snackbarHost = { SnackbarHost(snackbarHostState) },
                                topBar = {
                                    ReferenceTopHeader(
                                        showLogo = true,
                                        title = "MG TRAVELS",
                                        subtitle = "Car Booking Management",
                                        reminderCount = reminders.size,
                                        onOpenAkku = { showAkkuDialog = true },
                                        onOpenReminders = { showRemindersDialog = true }
                                    )
                                },
                                bottomBar = {
                                    ReferenceBottomNavBar(
                                        currentTab = currentTab,
                                        onSelectTab = { tab ->
                                            selectedBookingId = null
                                            currentTab = tab
                                        }
                                    )
                                }
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                ) {
                                    MainScreenContent(
                                        currentTab = currentTab,
                                        viewModel = viewModel,
                                        selectedBookingId = selectedBookingId,
                                        onSelectBooking = { id -> selectedBookingId = id },
                                        onNavigate = { tab ->
                                            selectedBookingId = null
                                            currentTab = tab
                                        },
                                        triggerNewBooking = triggerNewBooking,
                                        onConsumeNewBooking = { triggerNewBooking = false },
                                        triggerNewDriver = triggerNewDriver,
                                        onConsumeNewDriver = { triggerNewDriver = false },
                                        triggerNewVehicle = triggerNewVehicle,
                                        onConsumeNewVehicle = { triggerNewVehicle = false },
                                        triggerNewExpense = triggerNewExpense,
                                        onConsumeNewExpense = { triggerNewExpense = false },
                                        onOpenNewBooking = {
                                            selectedBookingId = null
                                            currentTab = "bookings"
                                            triggerNewBooking = true
                                        },
                                        onOpenAddDriver = {
                                            currentTab = "drivers"
                                            triggerNewDriver = true
                                        },
                                        onOpenAddVehicle = {
                                            currentTab = "vehicles"
                                            triggerNewVehicle = true
                                        },
                                        onOpenReceivePayment = {
                                            currentTab = "bookings"
                                        },
                                        onOpenAddExpense = {
                                            currentTab = "reports"
                                            triggerNewExpense = true
                                        },
                                        onOpenAkku = { showAkkuDialog = true }
                                    )
                                }
                            }
                        }
                    }

                    if (showAkkuDialog) {
                        AkkuAssistantDialog(
                            viewModel = viewModel,
                            onDismiss = { showAkkuDialog = false }
                        )
                    }

                    if (showRemindersDialog) {
                        AlertDialog(
                            onDismissRequest = { showRemindersDialog = false },
                            title = { Text("Reminders & Expiry Alerts (${reminders.size})") },
                            text = {
                                if (reminders.isEmpty()) {
                                    Text("All journeys, payments, and vehicle/driver documents are up to date!")
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.heightIn(max = 320.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        items(reminders) { (title, body) ->
                                            Surface(
                                                color = AmberSoft,
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(10.dp)) {
                                                    Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AmberOrange)
                                                    Text(body, fontSize = 12.sp, color = TextDark)
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                Button(onClick = { showRemindersDialog = false }) { Text("Close") }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReferenceTopHeader(
    showLogo: Boolean,
    title: String,
    subtitle: String,
    reminderCount: Int,
    onOpenAkku: () -> Unit,
    onOpenReminders: () -> Unit
) {
    Surface(
        color = CardSurface,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showLogo) {
                BrandLogoAvatar(size = 40.dp)
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = BrandNavy,
                    maxLines = 1
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = TextMuted,
                    maxLines = 1
                )
            }

            // AKKU AI quick pill
            Surface(
                onClick = onOpenAkku,
                shape = RoundedCornerShape(50),
                color = CobaltSoft,
                modifier = Modifier.testTag("header_akku_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "AKKU", tint = BrandBlue, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("AKKU", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(
                onClick = onOpenReminders,
                modifier = Modifier.size(48.dp)
            ) {
                BadgedBox(
                    badge = {
                        if (reminderCount > 0) {
                            Badge(containerColor = CrimsonRed) {
                                Text(reminderCount.toString(), fontSize = 10.sp)
                            }
                        }
                    }
                ) {
                    Icon(Icons.Default.NotificationsNone, contentDescription = "Reminders", tint = TextDark)
                }
            }
        }
    }
}

@Composable
private fun ReferenceBottomNavBar(
    currentTab: String,
    onSelectTab: (String) -> Unit
) {
    Surface(
        color = CardSurface,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .height(64.dp)
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            APP_TABS.forEach { tab ->
                val selected = currentTab == tab.route
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onSelectTab(tab.route) }
                        .testTag("nav_${tab.route}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) CobaltSoft else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = if (selected) BrandBlue else TextMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = tab.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) BrandBlue else TextMuted,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopSidebar(
    currentTab: String,
    userName: String,
    onSelectTab: (String) -> Unit,
    onOpenAkku: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(230.dp)
            .fillMaxHeight()
            .background(
                Brush.verticalGradient(listOf(BrandNavy, BrandNavyLight))
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandLogoAvatar(size = 44.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text("MG TRAVELS", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Text("Management System", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        APP_TABS.forEach { tab ->
            val selected = currentTab == tab.route
            Surface(
                onClick = { onSelectTab(tab.route) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .height(46.dp),
                shape = RoundedCornerShape(12.dp),
                color = if (selected) BrandBlue else Color.Transparent
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) Color.White else Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = tab.label,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            onClick = onOpenAkku,
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp),
            shape = RoundedCornerShape(12.dp),
            color = AmberGold.copy(alpha = 0.18f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "AKKU", tint = AmberGold, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(12.dp))
                Text("Ask AKKU AI", color = AmberGold, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
        Spacer(modifier = Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(BrandBlue),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Text(userName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("v1.0.0 • Synced", color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun MainScreenContent(
    currentTab: String,
    viewModel: MainViewModel,
    selectedBookingId: String?,
    onSelectBooking: (String?) -> Unit,
    onNavigate: (String) -> Unit,
    triggerNewBooking: Boolean,
    onConsumeNewBooking: () -> Unit,
    triggerNewDriver: Boolean,
    onConsumeNewDriver: () -> Unit,
    triggerNewVehicle: Boolean,
    onConsumeNewVehicle: () -> Unit,
    triggerNewExpense: Boolean,
    onConsumeNewExpense: () -> Unit,
    onOpenNewBooking: () -> Unit,
    onOpenAddDriver: () -> Unit,
    onOpenAddVehicle: () -> Unit,
    onOpenReceivePayment: () -> Unit,
    onOpenAddExpense: () -> Unit,
    onOpenAkku: () -> Unit
) {
    when (currentTab) {
        "dashboard" -> DashboardScreen(
            viewModel = viewModel,
            onNavigate = onNavigate,
            onOpenBookingDetail = { booking ->
                onSelectBooking(booking.id)
                onNavigate("bookings")
            },
            onOpenNewBooking = onOpenNewBooking,
            onOpenAddDriver = onOpenAddDriver,
            onOpenAddVehicle = onOpenAddVehicle,
            onOpenReceivePayment = onOpenReceivePayment,
            onOpenAddExpense = onOpenAddExpense,
            onOpenAkku = onOpenAkku
        )
        "bookings" -> BookingsScreen(
            viewModel = viewModel,
            selectedBookingId = selectedBookingId,
            onSelectBooking = onSelectBooking,
            openCreateTrigger = triggerNewBooking,
            onConsumeCreateTrigger = onConsumeNewBooking
        )
        "drivers" -> DriversScreen(
            viewModel = viewModel,
            openCreateTrigger = triggerNewDriver,
            onConsumeCreateTrigger = onConsumeNewDriver
        )
        "vehicles" -> VehiclesScreen(
            viewModel = viewModel,
            openCreateTrigger = triggerNewVehicle,
            onConsumeCreateTrigger = onConsumeNewVehicle
        )
        "reports" -> ReportsScreen(
            viewModel = viewModel,
            openExpenseTrigger = triggerNewExpense,
            onConsumeExpenseTrigger = onConsumeNewExpense
        )
        "settings" -> SettingsScreen(viewModel = viewModel)
    }
}
