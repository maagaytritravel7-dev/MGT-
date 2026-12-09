package com.example.ui.bookings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.*
import com.example.google.GoogleServiceType
import com.example.google.rememberGoogleOAuthLauncher
import com.example.maps.GeocodingAndRoutingService
import com.example.maps.MapPickerDialog
import com.example.maps.MapPickerMode
import com.example.ui.components.CarSideVectorIllustration
import com.example.ui.components.StatusPill
import com.example.ui.google.GmailComposerDialog
import com.example.ui.theme.*
import com.example.utils.ExcelGenerator
import com.example.utils.FormatUtils
import com.example.utils.IntentHelper
import com.example.utils.ReportGenerator
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun BookingsScreen(
    viewModel: MainViewModel,
    selectedBookingId: String?,
    onSelectBooking: (String?) -> Unit,
    openCreateTrigger: Boolean = false,
    onConsumeCreateTrigger: () -> Unit = {}
) {
    val bookings by viewModel.bookings.collectAsState()
    val vehicles by viewModel.vehicles.collectAsState()
    val drivers by viewModel.drivers.collectAsState()
    val payments by viewModel.payments.collectAsState()
    val statusHistory by viewModel.statusHistory.collectAsState()
    val isDriveConnected by viewModel.driveConnected.collectAsState()
    val isCalendarConnected by viewModel.calendarConnected.collectAsState()
    val googleBusy by viewModel.googleBusy.collectAsState()
    val context = LocalContext.current

    val launchGoogleOAuth = rememberGoogleOAuthLauncher(viewModel)

    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("All") }
    var showFormDialog by remember { mutableStateOf(false) }
    var editingBooking by remember { mutableStateOf<BookingEntity?>(null) }

    LaunchedEffect(openCreateTrigger) {
        if (openCreateTrigger) {
            editingBooking = null
            showFormDialog = true
            onConsumeCreateTrigger()
        }
    }

    val selectedBooking = bookings.firstOrNull { it.id == selectedBookingId }

    if (selectedBooking != null) {
        BackHandler { onSelectBooking(null) }
        val detailPayments = payments.filter { it.bookingId == selectedBooking.id }
        BookingDetailScreen(
            viewModel = viewModel,
            booking = selectedBooking,
            bookingPayments = detailPayments,
            statusHistory = statusHistory.filter { it.bookingId == selectedBooking.id },
            dayBookings = bookings.filter { it.journeyDate == selectedBooking.journeyDate },
            isDriveConnected = isDriveConnected,
            isCalendarConnected = isCalendarConnected,
            googleBusy = googleBusy,
            onConnectServices = { services -> launchGoogleOAuth(services) },
            onSyncCalendar = { viewModel.syncBookingToGoogleCalendar(selectedBooking) },
            onSavePdfToDrive = { file ->
                viewModel.uploadExportToDrive("Booking Receipts", file, "application/pdf")
            },
            onUploadDailyExcel = {
                viewModel.uploadDailyExcelToDrive(selectedBooking.journeyDate)
            },
            onBack = { onSelectBooking(null) },
            onEdit = {
                editingBooking = selectedBooking
                showFormDialog = true
            },
            onStatusChange = { newStatus -> viewModel.updateBookingStatus(selectedBooking, newStatus) },
            onAddPayment = { amt, method, note -> viewModel.addPaymentToBooking(selectedBooking, amt, method, note) },
            onDelete = {
                viewModel.deleteBooking(selectedBooking.id)
                onSelectBooking(null)
            }
        )
    } else {
        val filtered = bookings.filter { b ->
            val matchesQuery = searchQuery.isBlank() ||
                b.id.contains(searchQuery, ignoreCase = true) ||
                b.customerName.contains(searchQuery, ignoreCase = true) ||
                b.customerPhone.contains(searchQuery, ignoreCase = true) ||
                b.vehicleNumber.contains(searchQuery, ignoreCase = true) ||
                b.driverName.contains(searchQuery, ignoreCase = true)
            val matchesStatus = when (statusFilter) {
                "All" -> true
                "Pending Pay" -> b.remainingPayment > 0 && b.bookingStatus != "Cancelled"
                else -> b.bookingStatus == statusFilter
            }
            matchesQuery && matchesStatus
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
                    placeholder = { Text("Search ID, customer, phone, car...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = TextMuted) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_bookings_input"),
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
                        editingBooking = null
                        showFormDialog = true
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(BrandBlue)
                        .testTag("add_booking_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New Booking", tint = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("All", "Confirmed", "In Progress", "Completed", "Pending", "Pending Pay", "Cancelled").forEach { chip ->
                    FilterChip(
                        selected = statusFilter == chip,
                        onClick = { statusFilter = chip },
                        label = { Text(chip, fontSize = 12.sp, maxLines = 1) },
                        shape = RoundedCornerShape(50)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.EventBusy, contentDescription = null, tint = TextMuted, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("No matching bookings found", color = TextMuted)
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(filtered, key = { it.id }) { booking ->
                        BookingListCard(
                            booking = booking,
                            onClick = { onSelectBooking(booking.id) }
                        )
                    }
                }
            }
        }
    }

    if (showFormDialog) {
        BookingFormDialog(
            viewModel = viewModel,
            existing = editingBooking,
            vehicles = vehicles,
            drivers = drivers,
            onDismiss = { showFormDialog = false }
        )
    }
}

@Composable
private fun BookingListCard(
    booking: BookingEntity,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = booking.id,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        color = BrandBlue
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill(status = booking.bookingStatus)
                }
                Text(
                    text = FormatUtils.formatInr(booking.totalCharge),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = TextDark
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${booking.customerName} • ${booking.customerPhone}",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        color = TextDark
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${booking.pickupLocation} → ${booking.destination}",
                        fontSize = 13.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${FormatUtils.formatDateDisplay(booking.journeyDate)} • ${booking.pickupTime} • ${booking.vehicleName.ifBlank { booking.vehicleId }}",
                        fontSize = 12.sp,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                CarSideVectorIllustration(
                    modifier = Modifier
                        .width(68.dp)
                        .height(42.dp)
                )
            }

            if (booking.remainingPayment > 0 && booking.bookingStatus != "Cancelled") {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = AmberSoft,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Balance Due: ${FormatUtils.formatInr(booking.remainingPayment)} (Paid ${FormatUtils.formatInr(booking.totalPaid)})",
                        color = AmberOrange,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun BookingDetailScreen(
    viewModel: MainViewModel,
    booking: BookingEntity,
    bookingPayments: List<PaymentEntity>,
    statusHistory: List<BookingStatusHistoryEntity>,
    dayBookings: List<BookingEntity>,
    isDriveConnected: Boolean,
    isCalendarConnected: Boolean,
    googleBusy: Boolean,
    onConnectServices: (List<GoogleServiceType>) -> Unit,
    onSyncCalendar: () -> Unit,
    onSavePdfToDrive: (File) -> Unit,
    onUploadDailyExcel: () -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onStatusChange: (String) -> Unit,
    onAddPayment: (Double, String, String) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    var showPaymentModal by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showGmailDialog by remember { mutableStateOf(false) }
    var showPdfOptionsDialog by remember { mutableStateOf(false) }
    var showCalendarOptionsDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLight),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header bar matching bottom-left reference
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextDark)
                    }
                    Text(
                        text = "Booking Details",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextDark
                    )
                }
                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit Booking", tint = BrandBlue)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Booking", tint = CrimsonRed)
                    }
                }
            }
        }

        // Hero Booking ID + Status + Car Illustration Card (exact reference layout)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(status = booking.journeyType)
                            StatusPill(status = booking.bookingStatus)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = booking.id,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = TextDark
                        )
                        Text(
                            text = "${FormatUtils.formatDateDisplay(booking.journeyDate)} • ${booking.pickupTime}",
                            fontSize = 13.sp,
                            color = TextMuted
                        )
                    }
                    CarSideVectorIllustration(
                        modifier = Modifier
                            .width(120.dp)
                            .height(74.dp)
                    )
                }
            }
        }

        // 2x2 Info Grid Card (Customer, Driver, Vehicle, Trip, Pickup, Drop, Total, Paid)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailInfoTile(
                            icon = Icons.Default.Person,
                            iconBg = CobaltSoft,
                            iconTint = BrandBlue,
                            label = "Customer",
                            primary = booking.customerName,
                            secondary = booking.customerPhone,
                            modifier = Modifier.weight(1f)
                        )
                        DetailInfoTile(
                            icon = Icons.Default.Badge,
                            iconBg = VioletSoft,
                            iconTint = VioletPurple,
                            label = "Driver",
                            primary = booking.driverName.ifBlank { booking.driverId },
                            secondary = booking.driverPhone,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailInfoTile(
                            icon = Icons.Default.DirectionsCar,
                            iconBg = IndigoSoft,
                            iconTint = IndigoAccent,
                            label = "Vehicle",
                            primary = booking.vehicleName.ifBlank { booking.vehicleId },
                            secondary = booking.vehicleNumber,
                            modifier = Modifier.weight(1f)
                        )
                        val durationSuffix = if (booking.estimatedDurationMinutes > 0) " • ~${booking.estimatedDurationMinutes} min" else ""
                        DetailInfoTile(
                            icon = Icons.Default.Route,
                            iconBg = AmberSoft,
                            iconTint = AmberOrange,
                            label = "Trip Type",
                            primary = booking.journeyType,
                            secondary = "${String.format(Locale.US, "%.1f", booking.distance)} km$durationSuffix",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(color = CardBorder)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val pickupCoordText = if (booking.pickupLat != null && booking.pickupLng != null) {
                            String.format(Locale.US, "%.4f, %.4f", booking.pickupLat, booking.pickupLng)
                        } else booking.customerAddress
                        val dropCoordText = if (booking.dropLat != null && booking.dropLng != null) {
                            String.format(Locale.US, "%.4f, %.4f • %s", booking.dropLat, booking.dropLng, booking.pickupTime)
                        } else booking.pickupTime

                        DetailInfoTile(
                            icon = Icons.Default.LocationOn,
                            iconBg = EmeraldSoft,
                            iconTint = EmeraldGreen,
                            label = "Pickup Address",
                            primary = booking.pickupLocation,
                            secondary = pickupCoordText,
                            modifier = Modifier.weight(1f)
                        )
                        DetailInfoTile(
                            icon = Icons.Default.Flag,
                            iconBg = CrimsonSoft,
                            iconTint = CrimsonRed,
                            label = "Drop Address",
                            primary = booking.destination,
                            secondary = dropCoordText,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    HorizontalDivider(color = CardBorder)

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailInfoTile(
                            icon = Icons.Default.CurrencyRupee,
                            iconBg = CobaltSoft,
                            iconTint = BrandBlue,
                            label = "Total Amount",
                            primary = FormatUtils.formatInr(booking.totalCharge),
                            secondary = "Status: ${booking.paymentStatus}",
                            modifier = Modifier.weight(1f)
                        )
                        DetailInfoTile(
                            icon = Icons.Default.AccountBalanceWallet,
                            iconBg = EmeraldSoft,
                            iconTint = EmeraldGreen,
                            label = "Paid / Remaining",
                            primary = FormatUtils.formatInr(booking.totalPaid),
                            secondary = "Due: ${FormatUtils.formatInr(booking.remainingPayment)}",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    if (booking.notes.isNotBlank()) {
                        Surface(color = MutedSurface, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Notes: ${booking.notes}",
                                fontSize = 12.sp,
                                color = TextBody,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Dual WhatsApp Green Buttons (Exact match to bottom-left reference!)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        val msg = "MG TRAVELS Trip Assignment (${booking.id}):\n" +
                            "Customer: ${booking.customerName} (${booking.customerPhone})\n" +
                            "Date: ${booking.journeyDate} at ${booking.pickupTime}\n" +
                            "Pickup: ${booking.pickupLocation}\n" +
                            "Drop: ${booking.destination}\n" +
                            "Balance to Collect: ${FormatUtils.formatInr(booking.remainingPayment)}"
                        IntentHelper.openWhatsApp(context, booking.driverPhone, msg)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Customer\nto Driver", fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp)
                }

                Button(
                    onClick = {
                        val msg = "Namaste ${booking.customerName}, your MG TRAVELS booking ${booking.id} is ${booking.bookingStatus}.\n" +
                            "Driver: ${booking.driverName} (${booking.driverPhone})\n" +
                            "Vehicle: ${booking.vehicleName} (${booking.vehicleNumber})\n" +
                            "Pickup: ${booking.pickupLocation} on ${booking.journeyDate} at ${booking.pickupTime}."
                        IntentHelper.openWhatsApp(context, booking.customerPhone, msg)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = WhatsAppGreen),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Send Driver\nto Customer", fontSize = 12.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp)
                }
            }
        }

        // Utility Actions: Receive Payment, PDF Receipt, Google Maps (Route & Navigation), Gmail, Calendar
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (googleBusy) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { showPaymentModal = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.AddCard, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Payment", fontSize = 11.sp, maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = { showPdfOptionsDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("PDF Receipt", fontSize = 11.sp, maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                if (isDriveConnected) {
                                    onUploadDailyExcel()
                                } else {
                                    val xlsx = ExcelGenerator.generateDailyBookingsXlsx(context, booking.journeyDate, dayBookings)
                                    IntentHelper.shareFile(
                                        context,
                                        xlsx,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "Share Daily Excel Sheet"
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.TableView, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isDriveConnected) "Sync .xlsx" else "Excel .xlsx", fontSize = 11.sp, maxLines = 1)
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                IntentHelper.openMapsRoute(
                                    context,
                                    booking.pickupLocation,
                                    booking.destination,
                                    booking.pickupLat,
                                    booking.pickupLng,
                                    booking.dropLat,
                                    booking.dropLng
                                )
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.Map, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Route", fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                IntentHelper.openMapsNavigation(
                                    context,
                                    booking.destination,
                                    booking.dropLat,
                                    booking.dropLng
                                )
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Navigate", fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showGmailDialog = true },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp)
                        ) {
                            Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Gmail", fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                if (isCalendarConnected) onSyncCalendar() else showCalendarOptionsDialog = true
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp),
                            colors = if (booking.googleCalendarEventId.isNotBlank()) {
                                ButtonDefaults.outlinedButtonColors(contentColor = EmeraldGreen)
                            } else ButtonDefaults.outlinedButtonColors()
                        ) {
                            Icon(
                                if (booking.googleCalendarEventId.isNotBlank()) Icons.Default.EventAvailable else Icons.Default.Event,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(if (booking.googleCalendarEventId.isNotBlank()) "Synced" else "Calendar", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Booking Status Update Pills
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                border = BorderStroke(1.dp, CardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Update Booking Status", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("Pending", "Confirmed", "In Progress", "Completed", "Cancelled").forEach { st ->
                            FilterChip(
                                selected = booking.bookingStatus == st,
                                onClick = { onStatusChange(st) },
                                label = { Text(st, fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }

        // Payment Ledger & Status History
        if (bookingPayments.isNotEmpty() || statusHistory.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardSurface),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (bookingPayments.isNotEmpty()) {
                            Text("Payment Ledger", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            bookingPayments.forEach { p ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${p.paymentDate} • ${p.paymentMethod} (${p.notes})", fontSize = 12.sp, color = TextMuted, modifier = Modifier.weight(1f))
                                    Text(FormatUtils.formatInr(p.amount), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = EmeraldGreen)
                                }
                            }
                        }
                        if (statusHistory.isNotEmpty()) {
                            HorizontalDivider(color = CardBorder)
                            Text("Status History", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextDark)
                            statusHistory.take(4).forEach { h ->
                                Text("• ${h.oldStatus} → ${h.newStatus} (${h.note})", fontSize = 12.sp, color = TextMuted)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPaymentModal) {
        var amountStr by remember { mutableStateOf(booking.remainingPayment.toInt().coerceAtLeast(0).toString()) }
        var method by remember { mutableStateOf("UPI") }
        var note by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showPaymentModal = false },
            title = { Text("Record Payment • ${booking.id}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Remaining Balance: ${FormatUtils.formatInr(booking.remainingPayment)}", fontWeight = FontWeight.SemiBold, color = BrandBlue)
                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it },
                        label = { Text("Amount (₹)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("UPI", "Cash", "Bank Transfer", "Other").forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m, fontSize = 12.sp) })
                        }
                    }
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Payment Notes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amountStr.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        onAddPayment(amt, method, note)
                        showPaymentModal = false
                    }
                }) { Text("Save Payment") }
            },
            dismissButton = {
                TextButton(onClick = { showPaymentModal = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Booking ${booking.id}?") },
            text = { Text("This will remove the booking record permanently. Are you sure?") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CrimsonRed)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showPdfOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showPdfOptionsDialog = false },
            title = { Text("PDF Receipt • ${booking.id}") },
            text = {
                Text("Share the generated PDF receipt via WhatsApp/email or save directly to Google Drive (MG TRAVELS/Booking Receipts).")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPdfOptionsDialog = false
                        if (isDriveConnected) {
                            val file = ReportGenerator.generateBookingPdfReceipt(context, booking, bookingPayments)
                            onSavePdfToDrive(file)
                        } else {
                            onConnectServices(listOf(GoogleServiceType.DRIVE))
                        }
                    }
                ) {
                    Text(if (isDriveConnected) "Save to Drive" else "Connect Drive")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showPdfOptionsDialog = false }) { Text("Cancel") }
                    OutlinedButton(onClick = {
                        showPdfOptionsDialog = false
                        val file = ReportGenerator.generateBookingPdfReceipt(context, booking, bookingPayments)
                        IntentHelper.shareFile(context, file, "application/pdf", "Share PDF Receipt")
                    }) { Text("Share PDF") }
                }
            }
        )
    }

    if (showGmailDialog) {
        GmailComposerDialog(
            viewModel = viewModel,
            booking = booking,
            bookingPayments = bookingPayments,
            initialTemplate = "Booking Confirmation",
            initialAttachExcel = false,
            onDismiss = { showGmailDialog = false }
        )
    }

    if (showCalendarOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showCalendarOptionsDialog = false },
            title = { Text("Google Calendar Sync") },
            text = {
                Text("Connect Google Calendar API to create & update booking events with custom reminders, or add via your device calendar app.")
            },
            confirmButton = {
                Button(onClick = {
                    showCalendarOptionsDialog = false
                    onConnectServices(listOf(GoogleServiceType.CALENDAR))
                }) { Text("Connect Calendar") }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { showCalendarOptionsDialog = false }) { Text("Cancel") }
                    OutlinedButton(onClick = {
                        showCalendarOptionsDialog = false
                        IntentHelper.addToCalendar(context, booking)
                    }) { Text("Device Calendar") }
                }
            }
        )
    }
}

@Composable
private fun DetailInfoTile(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    label: String,
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(text = label, fontSize = 11.sp, color = TextMuted)
            Text(text = primary, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (secondary.isNotBlank()) {
                Text(text = secondary, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun BookingFormDialog(
    viewModel: MainViewModel,
    existing: BookingEntity?,
    vehicles: List<VehicleEntity>,
    drivers: List<DriverEntity>,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var customerName by remember { mutableStateOf(existing?.customerName ?: "") }
    var customerPhone by remember { mutableStateOf(existing?.customerPhone ?: "") }
    var customerAddress by remember { mutableStateOf(existing?.customerAddress ?: "") }
    var pickupLocation by remember { mutableStateOf(existing?.pickupLocation ?: "") }
    var destination by remember { mutableStateOf(existing?.destination ?: "") }
    var pickupLat by remember { mutableStateOf(existing?.pickupLat) }
    var pickupLng by remember { mutableStateOf(existing?.pickupLng) }
    var dropLat by remember { mutableStateOf(existing?.dropLat) }
    var dropLng by remember { mutableStateOf(existing?.dropLng) }
    var estimatedDurationMinutes by remember { mutableIntStateOf(existing?.estimatedDurationMinutes ?: 0) }
    var locationSelectedAt by remember { mutableLongStateOf(existing?.locationSelectedAt ?: 0L) }

    var journeyDate by remember { mutableStateOf(existing?.journeyDate ?: FormatUtils.todayIso()) }
    var pickupTime by remember { mutableStateOf(existing?.pickupTime ?: "10:00 AM") }
    var journeyType by remember { mutableStateOf(existing?.journeyType ?: "Round Trip") }
    var distanceStr by remember { mutableStateOf(existing?.distance?.takeIf { it > 0 }?.toString() ?: "") }
    var totalChargeStr by remember { mutableStateOf(existing?.totalCharge?.takeIf { it > 0 }?.toInt()?.toString() ?: "") }
    var advanceStr by remember { mutableStateOf(existing?.advancePayment?.takeIf { it > 0 }?.toInt()?.toString() ?: "") }
    var paymentMethod by remember { mutableStateOf(existing?.paymentMethod ?: "UPI") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }

    var selectedVehicle by remember {
        mutableStateOf(vehicles.firstOrNull { it.id == existing?.vehicleId } ?: vehicles.firstOrNull())
    }
    var selectedDriver by remember {
        mutableStateOf(drivers.firstOrNull { it.id == existing?.driverId } ?: drivers.firstOrNull())
    }
    var conflictError by remember { mutableStateOf<String?>(null) }
    var activeMapPicker by remember { mutableStateOf<Pair<MapPickerMode, Boolean>?>(null) }
    var routingLoading by remember { mutableStateOf(false) }
    var routeBanner by remember { mutableStateOf<String?>(null) }

    fun calculateOsrmRouteIfReady() {
        val pLat = pickupLat
        val pLng = pickupLng
        val dLat = dropLat
        val dLng = dropLng
        if (pLat == null || pLng == null || dLat == null || dLng == null) return
        scope.launch {
            routingLoading = true
            routeBanner = null
            val res = GeocodingAndRoutingService.calculateRoute(pLat, pLng, dLat, dLng)
            routingLoading = false
            res.onSuccess { route ->
                distanceStr = route.distanceKm.toString()
                estimatedDurationMinutes = route.durationMinutes
                routeBanner = "Road route: ${route.distanceKm} km • ~${route.durationMinutes} min (OSRM)"
            }.onFailure { err ->
                routeBanner = err.localizedMessage ?: "Route preview unavailable; enter distance manually."
            }
        }
    }

    LaunchedEffect(pickupLat, pickupLng, dropLat, dropLng) {
        if (pickupLat != null && pickupLng != null && dropLat != null && dropLng != null) {
            calculateOsrmRouteIfReady()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Create New Booking" else "Edit ${existing.id}") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 460.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (conflictError != null) {
                    item {
                        Surface(color = CrimsonSoft, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(conflictError!!, color = CrimsonRed, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                        }
                    }
                }
                item {
                    OutlinedTextField(value = customerName, onValueChange = { customerName = it }, label = { Text("Customer Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    OutlinedTextField(value = customerPhone, onValueChange = { customerPhone = it }, label = { Text("Customer Phone *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    OutlinedTextField(value = customerAddress, onValueChange = { customerAddress = it }, label = { Text("Customer Address") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = journeyDate, onValueChange = { journeyDate = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = pickupTime, onValueChange = { pickupTime = it }, label = { Text("Time") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }

                // Pickup Location + Current Location + Select on Map (Green Marker)
                item {
                    OutlinedTextField(
                        value = pickupLocation,
                        onValueChange = { pickupLocation = it },
                        label = { Text("Pickup Location *") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pickup_location_input")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = { activeMapPicker = MapPickerMode.PICKUP to true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("use_current_location_button"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.MyLocation, contentDescription = "Use Current Location", tint = EmeraldGreen, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Use Current Location", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { activeMapPicker = MapPickerMode.PICKUP to false },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                                .testTag("select_pickup_map_button"),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.AddLocationAlt, contentDescription = "Select Pickup on Map", tint = EmeraldGreen, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Select on Map", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (pickupLat != null && pickupLng != null) {
                        Text(
                            text = "Pickup GPS: ${String.format(Locale.US, "%.5f, %.5f", pickupLat, pickupLng)}",
                            fontSize = 11.sp,
                            color = EmeraldGreen,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                // Drop Location + Search/Select on Map (Red Marker)
                item {
                    OutlinedTextField(
                        value = destination,
                        onValueChange = { destination = it },
                        label = { Text("Drop Location *") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("drop_location_input")
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { activeMapPicker = MapPickerMode.DROP to false },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .testTag("select_drop_map_button"),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(Icons.Default.Place, contentDescription = "Search or Select Drop on Map", tint = CrimsonRed, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Search & Select Drop Location on Map", fontSize = 12.sp)
                    }
                    if (dropLat != null && dropLng != null) {
                        Text(
                            text = "Drop GPS: ${String.format(Locale.US, "%.5f, %.5f", dropLat, dropLng)}",
                            fontSize = 11.sp,
                            color = CrimsonRed,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                if (routingLoading || routeBanner != null) {
                    item {
                        Surface(color = CobaltSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (routingLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Calculating road distance & ETA...", fontSize = 11.sp, color = BrandBlue)
                                } else {
                                    Text(routeBanner.orEmpty(), fontSize = 11.sp, color = BrandBlue, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { calculateOsrmRouteIfReady() }) {
                                        Text("Recalc", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text("Trip Type", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Round Trip", "One Way", "Local").forEach { t ->
                            FilterChip(selected = journeyType == t, onClick = { journeyType = t }, label = { Text(t, fontSize = 11.sp) })
                        }
                    }
                }
                item {
                    Text("Select Vehicle", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                    if (vehicles.isEmpty()) {
                        Text("No vehicles registered yet (optional).", fontSize = 11.sp, color = TextMuted)
                    } else {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            vehicles.forEach { v ->
                                FilterChip(
                                    selected = selectedVehicle?.id == v.id,
                                    onClick = { selectedVehicle = v },
                                    label = { Text("${v.name} (${v.registrationNumber})", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
                item {
                    Text("Select Driver", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                    if (drivers.isEmpty()) {
                        Text("No drivers registered yet (optional).", fontSize = 11.sp, color = TextMuted)
                    } else {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            drivers.forEach { d ->
                                FilterChip(
                                    selected = selectedDriver?.id == d.id,
                                    onClick = { selectedDriver = d },
                                    label = { Text("${d.name} (${d.availability})", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = distanceStr,
                            onValueChange = { distanceStr = it },
                            label = { Text("Distance (km)") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = totalChargeStr,
                            onValueChange = { totalChargeStr = it },
                            label = { Text("Total ₹") },
                            placeholder = { Text("0") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = advanceStr,
                        onValueChange = { advanceStr = it },
                        label = { Text("Advance Payment (₹)") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (customerName.isBlank() || customerPhone.isBlank() || pickupLocation.isBlank() || destination.isBlank()) {
                    conflictError = "Please fill customer name, phone, pickup, and destination."
                    return@Button
                }
                val vId = selectedVehicle?.id ?: ""
                val dId = selectedDriver?.id ?: ""
                val overlap = viewModel.findScheduleConflict(journeyDate, pickupTime, vId, dId, existing?.id)
                if (overlap != null) {
                    conflictError = overlap
                    return@Button
                }
                val charge = totalChargeStr.toDoubleOrNull() ?: 0.0
                val advance = advanceStr.toDoubleOrNull() ?: 0.0
                val dist = distanceStr.toDoubleOrNull() ?: 0.0
                val paid = if (existing == null) advance else existing.totalPaid
                val rem = (charge - paid).coerceAtLeast(0.0)
                val pStatus = when {
                    rem <= 0.0 && charge > 0.0 -> "Paid"
                    paid > 0.0 -> "Partial"
                    else -> "Pending"
                }

                val entity = (existing ?: BookingEntity(
                    customerName = customerName,
                    customerPhone = customerPhone,
                    customerAddress = customerAddress,
                    journeyDate = journeyDate,
                    pickupTime = pickupTime,
                    pickupLocation = pickupLocation,
                    destination = destination,
                    vehicleId = vId,
                    driverId = dId,
                    journeyType = journeyType,
                    distance = dist,
                    totalCharge = charge,
                    advancePayment = advance,
                    totalPaid = paid,
                    remainingPayment = rem,
                    paymentStatus = pStatus,
                    bookingStatus = "Confirmed",
                    paymentMethod = paymentMethod,
                    notes = notes
                )).copy(
                    customerName = customerName,
                    customerPhone = customerPhone,
                    customerAddress = customerAddress,
                    journeyDate = journeyDate,
                    pickupTime = pickupTime,
                    pickupLocation = pickupLocation,
                    destination = destination,
                    vehicleId = vId,
                    vehicleName = selectedVehicle?.name ?: "",
                    vehicleNumber = selectedVehicle?.registrationNumber ?: "",
                    driverId = dId,
                    driverName = selectedDriver?.name ?: "",
                    driverPhone = selectedDriver?.phone ?: "",
                    journeyType = journeyType,
                    distance = dist,
                    totalCharge = charge,
                    advancePayment = advance,
                    totalPaid = paid,
                    remainingPayment = rem,
                    paymentStatus = pStatus,
                    paymentMethod = paymentMethod,
                    notes = notes,
                    pickupLat = pickupLat,
                    pickupLng = pickupLng,
                    dropLat = dropLat,
                    dropLng = dropLng,
                    estimatedDurationMinutes = estimatedDurationMinutes,
                    locationSelectedAt = locationSelectedAt
                )
                if (existing == null) viewModel.addBooking(entity) else viewModel.updateBooking(entity)
                onDismiss()
            }) { Text(if (existing == null) "Create Booking" else "Save Changes") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )

    activeMapPicker?.let { (mode, autoFetchGps) ->
        val opposite = if (mode == MapPickerMode.DROP && pickupLat != null && pickupLng != null) {
            pickupLat!! to pickupLng!!
        } else if (mode == MapPickerMode.PICKUP && dropLat != null && dropLng != null) {
            dropLat!! to dropLng!!
        } else null

        MapPickerDialog(
            mode = mode,
            initialAddress = if (mode == MapPickerMode.PICKUP) pickupLocation else destination,
            initialLat = if (mode == MapPickerMode.PICKUP) pickupLat else dropLat,
            initialLng = if (mode == MapPickerMode.PICKUP) pickupLng else dropLng,
            otherPoint = opposite,
            autoFetchGpsOnOpen = autoFetchGps,
            onConfirm = { picked ->
                if (mode == MapPickerMode.PICKUP) {
                    pickupLocation = picked.address
                    pickupLat = picked.lat
                    pickupLng = picked.lng
                } else {
                    destination = picked.address
                    dropLat = picked.lat
                    dropLng = picked.lng
                }
                locationSelectedAt = System.currentTimeMillis()
                activeMapPicker = null
            },
            onDismiss = { activeMapPicker = null }
        )
    }
}
