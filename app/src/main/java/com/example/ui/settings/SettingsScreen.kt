package com.example.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BackupHistoryEntity
import com.example.ui.components.BrandLogoAvatar
import com.example.ui.google.GmailComposerDialog
import com.example.ui.google.GoogleServicesDashboardSection
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val currentUser by viewModel.currentUser.collectAsState()
    val backups by viewModel.backups.collectAsState()
    val devices by viewModel.devices.collectAsState()
    val autoBackup by viewModel.autoBackupEnabled.collectAsState()
    val autoSync by viewModel.autoSyncEnabled.collectAsState()
    val reminders by viewModel.remindersEnabled.collectAsState()

    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showRestoreConfirmDialog by remember { mutableStateOf(false) }
    var selectedRestoreBackup by remember { mutableStateOf<BackupHistoryEntity?>(null) }
    var showGmailComposer by remember { mutableStateOf(false) }
    var gmailInitialTemplate by remember { mutableStateOf("Custom Email") }
    var gmailInitialAttachExcel by remember { mutableStateOf(false) }

    val latestBackup = backups.firstOrNull()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLight),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Dedicated Google Services Hub (Drive, Gmail, Calendar + Sync Logs)
        item {
            GoogleServicesDashboardSection(
                viewModel = viewModel,
                onOpenGmailComposer = { template, attachExcel ->
                    gmailInitialTemplate = template
                    gmailInitialAttachExcel = attachExcel
                    showGmailComposer = true
                }
            )
        }

        // Backup History & Recovery Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Backup History & Recovery", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                            Text(
                                text = if (backups.isEmpty()) "No encrypted snapshots yet"
                                else "${backups.size} verified snapshot(s) • AES-256-GCM + SHA-256",
                                fontSize = 12.sp,
                                color = TextMuted
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                selectedRestoreBackup = latestBackup
                                showRestoreConfirmDialog = true
                            },
                            enabled = backups.isNotEmpty(),
                            modifier = Modifier.testTag("restore_data_button"),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, BrandBlue)
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Restore", color = BrandBlue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    backups.take(5).forEach { snap ->
                        val formattedTime = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(snap.timestamp))
                        Surface(
                            onClick = {
                                selectedRestoreBackup = snap
                                showRestoreConfirmDialog = true
                            },
                            color = CanvasLight,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${snap.tier} • ${snap.fileName}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                    Text("$formattedTime • ${snap.recordCount} records • ${snap.status}", fontSize = 11.sp, color = TextMuted)
                                }
                                Text("Restore", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                            }
                        }
                    }
                }
            }
        }

        // Sync & Reminder Toggles
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Backup & Notification Preferences", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                    SettingSwitchRow("Automatic Daily Backup", autoBackup) { viewModel.setAutoBackup(it) }
                    SettingSwitchRow("Automatic Cloud Sync", autoSync) { viewModel.setAutoSync(it) }
                    SettingSwitchRow("Expiry & Journey Reminders", reminders) { viewModel.setRemindersEnabled(it) }
                }
            }
        }

        // Account & Security Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BrandLogoAvatar(size = 44.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(currentUser?.fullName?.ifBlank { currentUser?.username ?: "Account" } ?: "Account", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
                            Text("@${currentUser?.username ?: ""} • ${currentUser?.phone ?: ""}", fontSize = 12.sp, color = TextMuted)
                        }
                        OutlinedButton(onClick = { showChangePasswordDialog = true }, shape = RoundedCornerShape(10.dp)) {
                            Text("Password", fontSize = 12.sp)
                        }
                    }

                    HorizontalDivider(color = CardBorder)
                    Text("Active Devices (${devices.size})", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = TextDark)
                    devices.forEach { dev ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(dev.deviceName, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextDark)
                                Text("${dev.platform} • ${if (dev.isCurrent) "This device" else "Synced"}", fontSize = 11.sp, color = EmeraldGreen)
                            }
                            if (!dev.isCurrent) {
                                TextButton(onClick = { viewModel.logoutDevice(dev.id) }) {
                                    Text("Revoke", color = CrimsonRed, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Logout Button
        item {
            Button(
                onClick = { viewModel.logout() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("logout_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CrimsonRed)
            ) {
                Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Logout from Account", fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showGmailComposer) {
        GmailComposerDialog(
            viewModel = viewModel,
            initialTemplate = gmailInitialTemplate,
            initialAttachExcel = gmailInitialAttachExcel,
            onDismiss = { showGmailComposer = false }
        )
    }

    if (showChangePasswordDialog) {
        var oldPass by remember { mutableStateOf("") }
        var newPass by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showChangePasswordDialog = false },
            title = { Text("Change Password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = oldPass,
                        onValueChange = { oldPass = it },
                        label = { Text("Current Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPass,
                        onValueChange = { newPass = it },
                        label = { Text("New Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.changePassword(oldPass, newPass)
                    showChangePasswordDialog = false
                }) { Text("Update") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePasswordDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showRestoreConfirmDialog) {
        val target = selectedRestoreBackup ?: latestBackup
        AlertDialog(
            onDismissRequest = { showRestoreConfirmDialog = false },
            title = { Text("Restore Verified Backup?") },
            text = {
                Text(
                    "Snapshot: ${target?.fileName ?: "None"} (${target?.tier ?: "Daily"})\n" +
                        "SHA-256: ${target?.checksumSha256?.take(18) ?: "-"}...\n\n" +
                        "This will verify backup integrity before restoring records safely."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.verifyAndRestoreLatestBackup(target)
                    showRestoreConfirmDialog = false
                }) { Text("Verify & Restore") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 13.sp, color = TextBody)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
