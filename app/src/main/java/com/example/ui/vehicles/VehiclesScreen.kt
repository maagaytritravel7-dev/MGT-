package com.example.ui.vehicles

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.VehicleEntity
import com.example.ui.components.CarSideVectorIllustration
import com.example.ui.components.StatusPill
import com.example.ui.theme.*
import com.example.viewmodel.MainViewModel

@Composable
fun VehiclesScreen(
    viewModel: MainViewModel,
    openCreateTrigger: Boolean = false,
    onConsumeCreateTrigger: () -> Unit = {}
) {
    val vehicles by viewModel.vehicles.collectAsState()
    val bookings by viewModel.bookings.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var showFormDialog by remember { mutableStateOf(false) }
    var editingVehicle by remember { mutableStateOf<VehicleEntity?>(null) }

    LaunchedEffect(openCreateTrigger) {
        if (openCreateTrigger) {
            editingVehicle = null
            showFormDialog = true
            onConsumeCreateTrigger()
        }
    }

    val filtered = vehicles.filter {
        searchQuery.isBlank() ||
            it.name.contains(searchQuery, ignoreCase = true) ||
            it.registrationNumber.contains(searchQuery, ignoreCase = true) ||
            it.type.contains(searchQuery, ignoreCase = true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLight)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search vehicle or reg no...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("search_vehicles_input"),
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
                    editingVehicle = null
                    showFormDialog = true
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(BrandBlue)
                    .testTag("add_vehicle_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Vehicle", tint = Color.White)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.DirectionsCar, contentDescription = null, tint = TextMuted, modifier = Modifier.size(48.dp))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("No vehicles added yet. Tap + to add a vehicle.", color = TextMuted)
                }
            }
        } else {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            items(filtered, key = { it.id }) { vehicle ->
                val activeCount = bookings.count { it.vehicleId == vehicle.id && it.bookingStatus !in listOf("Cancelled", "Completed") }
                Card(
                    onClick = {
                        editingVehicle = vehicle
                        showFormDialog = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardSurface),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CarSideVectorIllustration(
                                modifier = Modifier
                                    .width(70.dp)
                                    .height(44.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = vehicle.name,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = TextDark,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(color = CobaltSoft, shape = RoundedCornerShape(6.dp)) {
                                        Text(
                                            text = vehicle.registrationNumber,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = BrandBlue,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(text = vehicle.type, fontSize = 12.sp, color = TextMuted)
                                }
                            }
                            StatusPill(status = vehicle.availability)
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ExpiryBadge("Ins", vehicle.insuranceExpiry)
                            ExpiryBadge("Permit", vehicle.permitExpiry)
                            ExpiryBadge("Fitness", vehicle.fitnessExpiry)
                            ExpiryBadge("PUC", vehicle.pucExpiry)
                        }

                        if (activeCount > 0) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "$activeCount upcoming/active booking(s)",
                                fontSize = 11.sp,
                                color = BrandBlue,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
        }
    }

    if (showFormDialog) {
        VehicleFormDialog(
            existing = editingVehicle,
            onDismiss = { showFormDialog = false },
            onSave = { v ->
                if (editingVehicle == null) viewModel.addVehicle(v) else viewModel.updateVehicle(v)
                showFormDialog = false
            }
        )
    }
}

@Composable
private fun ExpiryBadge(label: String, date: String) {
    val isSoon = date <= "2027-01-31"
    Surface(
        color = if (isSoon) AmberSoft else MutedSurface,
        shape = RoundedCornerShape(8.dp)
    ) {
        Text(
            text = "$label: $date",
            fontSize = 11.sp,
            color = if (isSoon) AmberOrange else TextBody,
            fontWeight = if (isSoon) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun VehicleFormDialog(
    existing: VehicleEntity?,
    onDismiss: () -> Unit,
    onSave: (VehicleEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var regNo by remember { mutableStateOf(existing?.registrationNumber ?: "") }
    var type by remember { mutableStateOf(existing?.type ?: "SUV") }
    var insExp by remember { mutableStateOf(existing?.insuranceExpiry ?: "2027-06-01") }
    var permitExp by remember { mutableStateOf(existing?.permitExpiry ?: "2028-01-01") }
    var fitnessExp by remember { mutableStateOf(existing?.fitnessExpiry ?: "2027-08-01") }
    var pucExp by remember { mutableStateOf(existing?.pucExpiry ?: "2027-03-01") }
    var availability by remember { mutableStateOf(existing?.availability ?: "Available") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Add New Vehicle" else "Edit Vehicle") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Vehicle Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = regNo, onValueChange = { regNo = it }, label = { Text("Registration Number *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("SUV", "Sedan", "Hatchback", "Luxury", "Tempo Traveller").forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t, fontSize = 11.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = insExp, onValueChange = { insExp = it }, label = { Text("Insurance Exp") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = permitExp, onValueChange = { permitExp = it }, label = { Text("Permit Exp") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fitnessExp, onValueChange = { fitnessExp = it }, label = { Text("Fitness Exp") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = pucExp, onValueChange = { pucExp = it }, label = { Text("PUC Exp") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Available", "On Trip", "Maintenance").forEach { st ->
                        FilterChip(selected = availability == st, onClick = { availability = st }, label = { Text(st, fontSize = 11.sp) })
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Maintenance Notes") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isNotBlank() && regNo.isNotBlank()) {
                    onSave(
                        (existing ?: VehicleEntity(
                            name = name,
                            registrationNumber = regNo,
                            type = type,
                            insuranceExpiry = insExp,
                            permitExpiry = permitExp,
                            fitnessExpiry = fitnessExp,
                            pucExpiry = pucExp
                        )).copy(
                            name = name,
                            registrationNumber = regNo,
                            type = type,
                            insuranceExpiry = insExp,
                            permitExpiry = permitExp,
                            fitnessExpiry = fitnessExp,
                            pucExpiry = pucExp,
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
