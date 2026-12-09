package com.example.ui.reports

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ExpenseEntity
import com.example.google.GoogleServiceType
import com.example.google.rememberGoogleOAuthLauncher
import com.example.ui.components.EarningsAreaLineChart
import com.example.ui.components.ProfitBarChart
import com.example.ui.components.StatusPill
import com.example.ui.google.GmailComposerDialog
import com.example.ui.theme.*
import com.example.utils.ExcelGenerator
import com.example.utils.FormatUtils
import com.example.utils.IntentHelper
import com.example.utils.ReportGenerator
import com.example.viewmodel.MainViewModel
import java.io.File

@Composable
fun ReportsScreen(
    viewModel: MainViewModel,
    openExpenseTrigger: Boolean = false,
    onConsumeExpenseTrigger: () -> Unit = {}
) {
    val bookings by viewModel.bookings.collectAsState()
    val expenses by viewModel.expenses.collectAsState()
    val vehicles by viewModel.vehicles.collectAsState()
    val isDriveConnected by viewModel.driveConnected.collectAsState()
    val googleBusy by viewModel.googleBusy.collectAsState()
    val context = LocalContext.current

    val launchGoogleOAuth = rememberGoogleOAuthLauncher(viewModel)

    var selectedTab by remember { mutableStateOf("Income") }
    var selectedPeriod by remember { mutableStateOf("This Month") }
    var showPeriodMenu by remember { mutableStateOf(false) }
    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var showEmailReportDialog by remember { mutableStateOf(false) }
    var pendingExportChoice by remember { mutableStateOf<Triple<File, String, String>?>(null) }

    LaunchedEffect(openExpenseTrigger) {
        if (openExpenseTrigger) {
            selectedTab = "Expense"
            showAddExpenseDialog = true
            onConsumeExpenseTrigger()
        }
    }

    val totalRevenue = bookings.sumOf { it.totalPaid }
    val totalPending = bookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingPayment }
    val totalExpense = expenses.sumOf { it.amount }
    val netProfit = totalRevenue - totalExpense

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLight)
    ) {
        // Segmented top tabs matching 4th bottom card of reference: Booking | Income | Expense | Profit
        Surface(color = CardSurface, shadowElevation = 1.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                listOf("Booking", "Income", "Expense", "Profit").forEach { tab ->
                    val isSelected = selectedTab == tab
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
                    ) {
                        TextButton(
                            onClick = { selectedTab = tab },
                            contentPadding = PaddingValues(vertical = 4.dp)
                        ) {
                            Text(
                                text = tab,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) BrandBlue else TextMuted
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .height(3.dp)
                                .background(
                                    if (isSelected) BrandBlue else Color.Transparent,
                                    RoundedCornerShape(2.dp)
                                )
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Period Selector Row
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Surface(
                            onClick = { showPeriodMenu = true },
                            shape = RoundedCornerShape(10.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, CardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(selectedPeriod, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        DropdownMenu(expanded = showPeriodMenu, onDismissRequest = { showPeriodMenu = false }) {
                            listOf("Daily", "This Week", "This Month", "This Year").forEach { p ->
                                DropdownMenuItem(text = { Text(p) }, onClick = { selectedPeriod = p; showPeriodMenu = false })
                            }
                        }
                    }

                    if (selectedTab == "Expense") {
                        Button(
                            onClick = { showAddExpenseDialog = true },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Expense", fontSize = 12.sp)
                        }
                    }
                }
            }

            // Hero Analytics Card matching reference ("Total Earnings ₹1,42,000 ↑ 12%" + blue line chart)
            item {
                val (heroLabel, heroValue) = when (selectedTab) {
                    "Booking" -> "Total Bookings Value" to FormatUtils.formatInr(bookings.sumOf { it.totalCharge })
                    "Expense" -> "Total Business Expenses" to FormatUtils.formatInr(totalExpense)
                    "Profit" -> "Net Business Profit" to FormatUtils.formatInr(netProfit)
                    else -> "Total Earnings" to FormatUtils.formatInr(totalRevenue)
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = CardSurface),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = heroLabel, fontSize = 13.sp, color = TextMuted)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = heroValue,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextDark
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Surface(color = if (bookings.isNotEmpty()) EmeraldSoft else MutedSurface, shape = RoundedCornerShape(50)) {
                                Text(
                                    text = "${bookings.size} trip(s)",
                                    color = if (bookings.isNotEmpty()) EmeraldGreen else TextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        val base = totalRevenue.toFloat()
                        val chartSeries = if (base <= 0f) {
                            listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f)
                        } else {
                            val recent = bookings.takeLast(7).map { it.totalPaid.toFloat() }
                            if (recent.size >= 2) List(7 - recent.size) { 0f } + recent
                            else listOf(0f, 0f, 0f, 0f, 0f, base * 0.4f, base)
                        }
                        EarningsAreaLineChart(
                            values = chartSeries,
                            labels = listOf("W1", "W2", "W3", "W4", "W5", "W6", "Now"),
                            peakLabel = heroValue
                        )
                    }
                }
            }

            // Export Row: Red PDF | Green Excel (.xlsx) | Blue CSV | Indigo Email
            item {
                if (googleBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ExportPillButton(
                            label = "PDF",
                            icon = Icons.Default.PictureAsPdf,
                            bg = CrimsonSoft,
                            fg = CrimsonRed,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_pdf_button"),
                            onClick = {
                                val firstBooking = bookings.firstOrNull()
                                if (firstBooking != null) {
                                    val file = ReportGenerator.generateBookingPdfReceipt(context, firstBooking, emptyList())
                                    pendingExportChoice = Triple(file, "application/pdf", "Booking Receipts")
                                } else {
                                    viewModel.reportStatusBanner("Create a booking first to generate a PDF receipt")
                                }
                            }
                        )
                        ExportPillButton(
                            label = "Excel (.xlsx)",
                            icon = Icons.Default.TableView,
                            bg = EmeraldSoft,
                            fg = EmeraldGreen,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_excel_button"),
                            onClick = {
                                val file = ExcelGenerator.generateMultiDateBookingsWorkbookXlsx(context, bookings)
                                pendingExportChoice = Triple(
                                    file,
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "Reports"
                                )
                            }
                        )
                        ExportPillButton(
                            label = "CSV",
                            icon = Icons.Default.Description,
                            bg = CobaltSoft,
                            fg = BrandBlue,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_csv_button"),
                            onClick = {
                                val file = ReportGenerator.generateBookingsCsvReport(context, bookings, expenses, isExcelCompatible = false)
                                pendingExportChoice = Triple(file, "text/csv", "Reports")
                            }
                        )
                    }
                    ExportPillButton(
                        label = "Email Report via Gmail (Attach .xlsx)",
                        icon = Icons.Default.Email,
                        bg = IndigoSoft,
                        fg = IndigoAccent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("email_report_button"),
                        onClick = { showEmailReportDialog = true }
                    )
                }
            }

            // Profit Summary Card with green vertical bar chart (Exact match to reference!)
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
                            Text("Profit Summary", fontSize = 13.sp, color = TextMuted)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = FormatUtils.formatInr(netProfit),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextDark
                            )
                            Text(
                                text = "Pending Receivables: ${FormatUtils.formatInr(totalPending)}",
                                fontSize = 11.sp,
                                color = AmberOrange,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        val profitBars = if (bookings.isEmpty()) {
                            List(8) { 0.05f }
                        } else {
                            val recent = bookings.takeLast(8).map { it.totalPaid.toFloat().coerceAtLeast(0.1f) }
                            List(8 - recent.size) { 0.05f } + recent
                        }
                        ProfitBarChart(
                            values = profitBars,
                            modifier = Modifier
                                .width(130.dp)
                                .height(64.dp)
                        )
                    }
                }
            }

            // Expense List (shown prominently under Expense tab or summary below)
            if (selectedTab == "Expense" || expenses.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recorded Business Expenses (${expenses.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = TextDark
                        )
                        TextButton(onClick = { showAddExpenseDialog = true }) {
                            Text("+ Add", fontWeight = FontWeight.Bold, color = BrandBlue)
                        }
                    }
                }
                items(expenses, key = { it.id }) { exp ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = CardSurface),
                        border = BorderStroke(1.dp, CardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    StatusPill(status = exp.category)
                                    Text(exp.date, fontSize = 11.sp, color = TextMuted)
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(exp.description, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                if (exp.vehicleId.isNotBlank()) {
                                    Text("Vehicle: ${exp.vehicleId} • ${exp.paymentMethod}", fontSize = 11.sp, color = TextMuted)
                                }
                            }
                            Text(
                                text = FormatUtils.formatInr(exp.amount),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = CrimsonRed
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddExpenseDialog) {
        var category by remember { mutableStateOf("Fuel") }
        var amountStr by remember { mutableStateOf("") }
        var date by remember { mutableStateOf(FormatUtils.todayIso()) }
        var vehicle by remember { mutableStateOf(vehicles.firstOrNull()?.name ?: "") }
        var desc by remember { mutableStateOf("") }
        var method by remember { mutableStateOf("UPI") }

        AlertDialog(
            onDismissRequest = { showAddExpenseDialog = false },
            title = { Text("Add Business Expense") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Fuel", "Maintenance", "Driver Payment", "Toll", "Parking", "Repair", "Other").forEach { c ->
                            FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c, fontSize = 11.sp) })
                        }
                    }
                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it },
                        label = { Text("Amount (₹) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = date, onValueChange = { date = it }, label = { Text("Date (YYYY-MM-DD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = vehicle, onValueChange = { vehicle = it }, label = { Text("Related Vehicle") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("Cash", "UPI", "Bank Transfer").forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m, fontSize = 11.sp) })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amountStr.toDoubleOrNull() ?: 0.0
                    if (amt > 0 && desc.isNotBlank()) {
                        viewModel.addExpense(
                            ExpenseEntity(
                                category = category,
                                amount = amt,
                                date = date,
                                vehicleId = vehicle,
                                description = desc,
                                paymentMethod = method
                            )
                        )
                        showAddExpenseDialog = false
                    }
                }) { Text("Save Expense") }
            },
            dismissButton = {
                TextButton(onClick = { showAddExpenseDialog = false }) { Text("Cancel") }
            }
        )
    }

    pendingExportChoice?.let { (file, mime, driveFolder) ->
        AlertDialog(
            onDismissRequest = { pendingExportChoice = null },
            title = { Text("Export ${file.name}") },
            text = {
                Text("Share this report via Android apps or save it directly to Google Drive (MG TRAVELS/$driveFolder/).")
            },
            confirmButton = {
                Button(onClick = {
                    pendingExportChoice = null
                    if (isDriveConnected) {
                        viewModel.uploadExportToDrive(driveFolder, file, mime)
                    } else {
                        launchGoogleOAuth(listOf(GoogleServiceType.DRIVE))
                    }
                }) {
                    Text(if (isDriveConnected) "Save to Drive" else "Connect Drive")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { pendingExportChoice = null }) { Text("Cancel") }
                    OutlinedButton(onClick = {
                        pendingExportChoice = null
                        IntentHelper.shareFile(context, file, mime, "Export MG Travels Report")
                    }) { Text("Share File") }
                }
            }
        )
    }

    if (showEmailReportDialog) {
        GmailComposerDialog(
            viewModel = viewModel,
            initialTemplate = "Daily Report",
            initialAttachExcel = true,
            onDismiss = { showEmailReportDialog = false }
        )
    }
}

@Composable
private fun ExportPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        shape = RoundedCornerShape(12.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(text = label, color = fg, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}
