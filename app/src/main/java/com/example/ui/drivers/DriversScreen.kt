package com.example.ui.drivers

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DriverEntity
import com.example.ui.components.DriverAvatarBadge
import com.example.ui.components.StatusPill
import com.example.ui.theme.*
import com.example.utils.IntentHelper
import com.example.viewmodel.MainViewModel

@Composable
fun DriversScreen(
    viewModel: MainViewModel,
    openCreateTrigger: Boolean = false,
    onConsumeCreateTrigger: () -> Unit = {}
) {
    val drivers by viewModel.drivers.collectAsState()
    val bookings by viewModel.bookings.collectAsState()
    val context = LocalContext.current

    var searchQuery by remember { mutableStateOf("") }
    var showFormDialog by remember { mutableStateOf(false) }
    var editingDriver by remember { mutableStateOf<DriverEntity?>(null) }

    LaunchedEffect(openCreateTrigger) {
        if (openCreateTrigger) {
            editingDriver = null
            showFormDialog = true
            onConsumeCreateTrigger()
        }
    }

    val filtered = drivers.filter {
        searchQuery.isBlank() ||
            it.name.contains(searchQuery, ignoreCase = true) ||
            it.phone.contains(searchQuery, ignoreCase = true) ||
            it.licenceNumber.contains(searchQuery, ignoreCase = true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLight)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Search + Circular Blue Add Button (exact match to 3rd bottom reference card)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search drivers...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("search_drivers_input"),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = CardSurface,
                    unfocusedContainerColor = CardSurface,
                    unfocusedBorderColor = CardBorder
                )
            )
            IconButton(
                onClick = {
                    editingDriver = null
                    showFormDialog = true
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(BrandBlue)
                    .testTag("add_driver_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Driver", tint = Color.White)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.PersonAddAlt1, contentDescription = null, tint = TextMuted, modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("No drivers added yet. Tap + to add a driver.", color = TextMuted)
                }
            }
        } else {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            itemsIndexed(filtered, key = { _, d -> d.id }) { idx, driver ->
                val assignedTrips = bookings.count { it.driverId == driver.id && it.bookingStatus != "Cancelled" && it.bookingStatus != "Completed" }
                val licenceAlert = driver.licenceExpiry <= "2027-01-31"

                Card(
                    onClick = {
                        editingDriver = driver
                        showFormDialog = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardSurface),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DriverAvatarBadge(name = driver.name, size = 48.dp, index = idx)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = driver.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                color = TextDark,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = driver.phone,
                                fontSize = 13.sp,
                                color = TextMuted
                            )
                            Text(
                                text = "DL: ${driver.licenceNumber} • Exp ${driver.licenceExpiry}",
                                fontSize = 11.sp,
                                color = if (licenceAlert) AmberOrange else TextMuted,
                                fontWeight = if (licenceAlert) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(status = driver.availability)
                                if (assignedTrips > 0) {
                                    Text("$assignedTrips active trip(s)", fontSize = 11.sp, color = BrandBlue, fontWeight = FontWeight.Medium)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // Call & WhatsApp circular action buttons matching reference
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = { IntentHelper.dialPhone(context, driver.phone) },
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(BrandBlue)
                            ) {
                                Icon(Icons.Default.Call, contentDescription = "Call Driver", tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                            IconButton(
                                onClick = {
                                    IntentHelper.openWhatsApp(context, driver.phone, "Namaste ${driver.name}, MG Travels update:")
                                },
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(WhatsAppGreen)
                            ) {
                                Icon(Icons.Default.Chat, contentDescription = "WhatsApp Driver", tint = Color.White, modifier = Modifier.size(19.dp))
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (showFormDialog) {
        DriverFormDialog(
            existing = editingDriver,
            onDismiss = { showFormDialog = false },
            onSave = { driver ->
                if (editingDriver == null) viewModel.addDriver(driver) else viewModel.updateDriver(driver)
                showFormDialog = false
            }
        )
    }
}

@Composable
fun DriverFormDialog(
    existing: DriverEntity?,
    onDismiss: () -> Unit,
    onSave: (DriverEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var licenceNumber by remember { mutableStateOf(existing?.licenceNumber ?: "") }
    var licenceExpiry by remember { mutableStateOf(existing?.licenceExpiry ?: "2028-01-01") }
    var address by remember { mutableStateOf(existing?.address ?: "") }
    var availability by remember { mutableStateOf(existing?.availability ?: "Available") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Driver" else "Edit Driver") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Driver Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = licenceNumber, onValueChange = { licenceNumber = it }, label = { Text("Driving Licence No. *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = licenceExpiry, onValueChange = { licenceExpiry = it }, label = { Text("Licence Expiry (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Available", "Busy", "On Leave").forEach { st ->
                        FilterChip(selected = availability == st, onClick = { availability = st }, label = { Text(st, fontSize = 11.sp) })
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank() && phone.isNotBlank()) {
                    onSave(
                        (existing ?: DriverEntity(name = name, phone = phone, licenceNumber = licenceNumber, licenceExpiry = licenceExpiry, address = address)).copy(
                            name = name,
                            phone = phone,
                            licenceNumber = licenceNumber,
                            licenceExpiry = licenceExpiry,
                            address = address,
                            availability = availability,
                            notes = notes
                        )
                    )
                }
            }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
