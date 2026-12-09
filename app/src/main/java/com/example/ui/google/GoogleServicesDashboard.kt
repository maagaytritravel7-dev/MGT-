package com.example.ui.google

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.google.GoogleAuthRuntime
import com.example.google.GoogleServiceType
import com.example.google.rememberGoogleOAuthLauncher
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun GoogleServicesDashboardSection(
    viewModel: MainViewModel,
    onOpenGmailComposer: (initialTemplate: String, attachExcel: Boolean) -> Unit
) {
    val context = LocalContext.current
    val googleEmail by viewModel.connectedGoogleEmail.collectAsState()
    val driveConnected by viewModel.driveConnected.collectAsState()
    val gmailConnected by viewModel.gmailConnected.collectAsState()
    val calendarConnected by viewModel.calendarConnected.collectAsState()
    val driveEnabled by viewModel.driveEnabled.collectAsState()
    val gmailEnabled by viewModel.gmailEnabled.collectAsState()
    val calendarEnabled by viewModel.calendarEnabled.collectAsState()
    val serviceErrors by viewModel.serviceErrors.collectAsState()
    val lastBackupTime by viewModel.lastBackupTime.collectAsState()
    val lastExcelTime by viewModel.lastExcelUploadTime.collectAsState()
    val lastCalendarTime by viewModel.lastCalendarSyncTime.collectAsState()
    val reminderMinutes by viewModel.calendarReminderMinutes.collectAsState()
    val deleteOnCancel by viewModel.calendarDeleteOnCancel.collectAsState()
    val syncQueue by viewModel.syncQueue.collectAsState()
    val syncLogs by viewModel.syncLogs.collectAsState()
    val googleBusy by viewModel.googleBusy.collectAsState()

    val launchOAuth = rememberGoogleOAuthLauncher(viewModel)
    var backupTier by remember { mutableStateOf("Daily") }
    var showSetupGuideDialog by remember { mutableStateOf(false) }

    val anyConnected = driveConnected || gmailConnected || calendarConnected

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Master Account Connection Header
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = CardSurface),
            border = BorderStroke(1.dp, CardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (anyConnected) CobaltSoft else AmberSoft),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (anyConnected) Icons.Default.VerifiedUser else Icons.Default.CloudQueue,
                            contentDescription = "Google Services",
                            tint = if (anyConnected) BrandBlue else AmberOrange
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Google Services Hub", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = TextDark)
                        Text(
                            text = when {
                                anyConnected && googleEmail.isNotBlank() -> "Connected: $googleEmail"
                                anyConnected -> "Connected (verifying account email...)"
                                else -> "Connect Drive, Gmail & Calendar independently"
                            },
                            fontSize = 12.sp,
                            color = TextMuted
                        )
                    }
                    IconButton(onClick = { showSetupGuideDialog = true }) {
                        Icon(Icons.Default.HelpOutline, contentDescription = "OAuth & Cloud Setup Guide", tint = BrandBlue)
                    }
                }

                if (googleBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = BrandBlue)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { launchOAuth(GoogleServiceType.entries.toList()) },
                        enabled = !googleBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("connect_all_google_button"),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                    ) {
                        Text(if (anyConnected) "Reconnect All" else "Connect Google", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    if (anyConnected) {
                        OutlinedButton(
                            onClick = { viewModel.disconnectGoogleWorkspace() },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, CrimsonRed)
                        ) {
                            Text("Disconnect All", color = CrimsonRed, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // CARD 1: GOOGLE DRIVE CARD
        ServiceIntegrationCard(
            title = "Google Drive",
            subtitle = "Account: ${if (driveConnected) googleEmail.ifBlank { "Authorized" } else "Not connected"}",
            icon = Icons.Default.CloudDone,
            iconTint = BrandBlue,
            iconBg = CobaltSoft,
            connected = driveConnected,
            enabled = driveConnected && driveEnabled,
            errorMessage = serviceErrors[GoogleServiceType.DRIVE],
            onToggleEnabled = { requested ->
                if (!driveConnected && requested) {
                    launchOAuth(listOf(GoogleServiceType.DRIVE))
                } else {
                    viewModel.setServiceEnabled(GoogleServiceType.DRIVE, requested)
                }
            },
            onConnectOrDisconnect = {
                if (driveConnected) viewModel.disconnectService(GoogleServiceType.DRIVE)
                else launchOAuth(listOf(GoogleServiceType.DRIVE))
            },
            onReconnect = { launchOAuth(listOf(GoogleServiceType.DRIVE)) }
        ) {
            Text(
                text = "Last Backup: ${formatTs(lastBackupTime)} • Last Excel: ${formatTs(lastExcelTime)}",
                fontSize = 12.sp,
                color = TextMuted
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Daily", "Weekly", "Monthly").forEach { tier ->
                    FilterChip(
                        selected = backupTier == tier,
                        onClick = { backupTier = tier },
                        label = { Text("$tier Backup", fontSize = 11.sp) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { viewModel.performManualBackup(backupTier) },
                    enabled = !googleBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_backup_now_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text("Backup Now", fontSize = 11.sp, maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { viewModel.uploadDailyExcelToDrive() },
                    enabled = !googleBusy && driveConnected,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_save_excel_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text("Save Excel", fontSize = 11.sp, maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { viewModel.syncAllDriveRecordsNow() },
                    enabled = !googleBusy && driveConnected,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("drive_sync_now_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text("Sync All", fontSize = 11.sp, maxLines = 1)
                }
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    onClick = { openExternalUrl(context, "https://drive.google.com") },
                    contentPadding = PaddingValues(horizontal = 4.dp)
                ) {
                    Text("Open Google Drive", fontSize = 12.sp, color = BrandBlue)
                }
            }
        }

        // CARD 2: GMAIL CARD
        ServiceIntegrationCard(
            title = "Gmail",
            subtitle = "Account: ${if (gmailConnected) googleEmail.ifBlank { "Authorized" } else "Not connected"}",
            icon = Icons.Default.Email,
            iconTint = CrimsonRed,
            iconBg = CrimsonSoft,
            connected = gmailConnected,
            enabled = gmailConnected && gmailEnabled,
            errorMessage = serviceErrors[GoogleServiceType.GMAIL],
            onToggleEnabled = { requested ->
                if (!gmailConnected && requested) {
                    launchOAuth(listOf(GoogleServiceType.GMAIL))
                } else {
                    viewModel.setServiceEnabled(GoogleServiceType.GMAIL, requested)
                }
            },
            onConnectOrDisconnect = {
                if (gmailConnected) viewModel.disconnectService(GoogleServiceType.GMAIL)
                else launchOAuth(listOf(GoogleServiceType.GMAIL))
            },
            onReconnect = { launchOAuth(listOf(GoogleServiceType.GMAIL)) }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onOpenGmailComposer("Custom Email", false) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("gmail_compose_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Compose Email", fontSize = 12.sp)
                }
                FilledTonalButton(
                    onClick = { onOpenGmailComposer("Daily Report", true) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("gmail_send_report_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Report", fontSize = 12.sp)
                }
            }
        }

        // CARD 3: GOOGLE CALENDAR CARD
        ServiceIntegrationCard(
            title = "Google Calendar",
            subtitle = if (calendarConnected) {
                "Account: ${googleEmail.ifBlank { "Authorized" }} • Last Sync: ${formatTs(lastCalendarTime)}"
            } else {
                "Last Sync: ${formatTs(lastCalendarTime)}"
            },
            icon = Icons.Default.EventAvailable,
            iconTint = EmeraldGreen,
            iconBg = EmeraldSoft,
            connected = calendarConnected,
            enabled = calendarConnected && calendarEnabled,
            errorMessage = serviceErrors[GoogleServiceType.CALENDAR],
            onToggleEnabled = { requested ->
                if (!calendarConnected && requested) {
                    launchOAuth(listOf(GoogleServiceType.CALENDAR))
                } else {
                    viewModel.setServiceEnabled(GoogleServiceType.CALENDAR, requested)
                }
            },
            onConnectOrDisconnect = {
                if (calendarConnected) viewModel.disconnectService(GoogleServiceType.CALENDAR)
                else launchOAuth(listOf(GoogleServiceType.CALENDAR))
            },
            onReconnect = { launchOAuth(listOf(GoogleServiceType.CALENDAR)) }
        ) {
            Text("Booking Reminders", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(1440 to "1 day", 720 to "12 hours", 120 to "2 hours", 30 to "30 mins").forEach { (mins, label) ->
                    FilterChip(
                        selected = mins in reminderMinutes,
                        onClick = { viewModel.toggleCalendarReminder(mins) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Delete event when booking cancelled", fontSize = 12.sp, color = TextBody)
                Switch(checked = deleteOnCancel, onCheckedChange = { viewModel.setCalendarDeleteOnCancel(it) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { viewModel.syncAllCalendarEventsNow() },
                    enabled = !googleBusy && calendarConnected,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("calendar_sync_now_button"),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                ) {
                    Text("Sync Now", fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = { openExternalUrl(context, "https://calendar.google.com") },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Open Calendar", fontSize = 12.sp)
                }
            }
        }

        // SYNC QUEUE & HISTORY CARD
        if (syncQueue.isNotEmpty() || syncLogs.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Sync History & Queue (${syncQueue.size} pending)",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = TextDark
                        )
                        if (syncQueue.isNotEmpty()) {
                            TextButton(onClick = { viewModel.retryPendingSyncQueue() }) {
                                Text("Retry Failed", color = BrandBlue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                    syncLogs.take(5).forEach { log ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${log.service} • ${log.action}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                Text(log.message, fontSize = 11.sp, color = TextMuted)
                            }
                            Text(
                                text = log.status,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (log.status == "Success") EmeraldGreen else CrimsonRed
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSetupGuideDialog) {
        val runtimeSha1 = remember(context) { GoogleAuthRuntime.getAppSigningSha1(context) }
        val resolvedWebClientId = remember(context) {
            GoogleAuthRuntime.resolveWebClientId(context) ?: "Missing / Invalid default_web_client_id"
        }
        AlertDialog(
            onDismissRequest = { showSetupGuideDialog = false },
            title = { Text("Google Cloud & OAuth Diagnostics") },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Surface(
                            color = CobaltSoft,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Runtime App Identity", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = BrandBlue)
                                Text("Package: ${context.packageName}", fontSize = 11.sp, color = TextDark)
                                Text("APK Signing SHA-1:\n$runtimeSha1", fontSize = 11.sp, color = TextDark)
                                Text("Web Client ID:\n$resolvedWebClientId", fontSize = 11.sp, color = TextDark)
                            }
                        }
                    }
                    item {
                        Text(
                            "1. Google Cloud Project: Enable Google Drive API v3, Gmail API, and Google Calendar API v3.\n\n" +
                                "2. Android OAuth Client: Register package ${context.packageName} and the exact SHA-1 shown above (required whenever APK is rebuilt with a new keystore).\n\n" +
                                "3. OAuth Consent Screen & Scopes: Add drive.file, gmail.send, and calendar.events. While in Testing mode, add your Gmail address under Test Users.\n\n" +
                                "4. Web Client ID: Ensure the Web Application OAuth client belongs to the same Cloud project as default_web_client_id.",
                            fontSize = 12.sp,
                            color = TextBody
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showSetupGuideDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ServiceIntegrationCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    connected: Boolean,
    enabled: Boolean,
    errorMessage: String?,
    onToggleEnabled: (Boolean) -> Unit,
    onConnectOrDisconnect: () -> Unit,
    onReconnect: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = title, tint = iconTint, modifier = Modifier.size(22.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                        Surface(
                            color = if (connected) EmeraldSoft else MutedSurface,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (connected) "Connected" else "Disconnected",
                                color = if (connected) EmeraldGreen else TextMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(subtitle, fontSize = 11.sp, color = TextMuted)
                }
                Switch(checked = enabled, onCheckedChange = onToggleEnabled)
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(color = CrimsonSoft, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(errorMessage, color = CrimsonRed, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = onReconnect) {
                            Text("Reconnect", color = CrimsonRed, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                        }
                    }
                }
            }

            content()

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (connected) {
                    TextButton(onClick = onReconnect) {
                        Text("Reconnect", color = BrandBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                TextButton(onClick = onConnectOrDisconnect) {
                    Text(
                        text = if (connected) "Disconnect $title" else "Connect $title",
                        color = if (connected) CrimsonRed else BrandBlue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun formatTs(ts: Long): String {
    if (ts <= 0L) return "Never"
    return SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(ts))
}

private fun openExternalUrl(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
