package com.example.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BookingEntity
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.utils.FormatUtils
import com.example.viewmodel.MainViewModel

@Composable
fun DashboardScreen(
    viewModel: MainViewModel,
    onNavigate: (String) -> Unit,
    onOpenBookingDetail: (BookingEntity) -> Unit,
    onOpenNewBooking: () -> Unit,
    onOpenAddDriver: () -> Unit,
    onOpenAddVehicle: () -> Unit,
    onOpenReceivePayment: () -> Unit,
    onOpenAddExpense: () -> Unit,
    onOpenAkku: () -> Unit
) {
    val bookings by viewModel.bookings.collectAsState()
    val drivers by viewModel.drivers.collectAsState()
    val vehicles by viewModel.vehicles.collectAsState()
    val expenses by viewModel.expenses.collectAsState()

    var selectedPeriod by remember { mutableStateOf("This Month") }
    var showPeriodMenu by remember { mutableStateOf(false) }

    val todayIso = remember { FormatUtils.todayIso() }
    val totalBookings = bookings.size
    val todayBookings = bookings.count { it.journeyDate == todayIso }
    val upcomingBookings = bookings.count { it.bookingStatus == "Confirmed" || it.bookingStatus == "Pending" || it.bookingStatus == "In Progress" }
    val completedBookings = bookings.count { it.bookingStatus == "Completed" }
    val cancelledBookings = bookings.count { it.bookingStatus == "Cancelled" }
    val totalEarnings = bookings.sumOf { it.totalPaid }
    val totalExpenses = expenses.sumOf { it.amount }
    val netProfit = totalEarnings - totalExpenses

    val chartPoints = remember(bookings, selectedPeriod, totalEarnings) {
        val base = totalEarnings.toFloat()
        if (base <= 0f) {
            listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f)
        } else {
            val sortedTotals = bookings.takeLast(7).map { it.totalPaid.toFloat() }
            if (sortedTotals.size >= 2) {
                List(7 - sortedTotals.size) { 0f } + sortedTotals
            } else {
                listOf(0f, 0f, 0f, 0f, 0f, base * 0.4f, base)
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CanvasLight)
    ) {
        val isWide = maxWidth >= 720.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (!isWide) {
                // MOBILE HERO GRADIENT CARDS (Exact match to top of mobile reference)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HeroBlueGradientCard(
                            title = "Total Bookings",
                            value = totalBookings.toString(),
                            icon = Icons.Default.DirectionsCar,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hero_total_bookings"),
                            onClick = { onNavigate("bookings") }
                        )
                        HeroBlueGradientCard(
                            title = "Total Earnings",
                            value = FormatUtils.formatInr(totalEarnings),
                            icon = Icons.Default.CurrencyRupee,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("hero_total_earnings"),
                            onClick = { onNavigate("reports") }
                        )
                    }
                }

                // 3 MINI STATUS CARDS (Today / Upcoming / Completed)
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MiniStatusCard(
                            count = todayBookings.toString(),
                            label = "Today",
                            icon = Icons.Default.CalendarToday,
                            iconBg = CobaltSoft,
                            iconTint = BrandBlue,
                            modifier = Modifier.weight(1f)
                        )
                        MiniStatusCard(
                            count = upcomingBookings.toString(),
                            label = "Upcoming",
                            icon = Icons.Default.Schedule,
                            iconBg = AmberSoft,
                            iconTint = AmberOrange,
                            modifier = Modifier.weight(1f)
                        )
                        MiniStatusCard(
                            count = completedBookings.toString(),
                            label = "Completed",
                            icon = Icons.Default.CheckCircle,
                            iconBg = EmeraldSoft,
                            iconTint = EmeraldGreen,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                // DESKTOP / TABLET KPI GRID (4 columns x 2 rows)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DesktopKpiCard("Total Bookings", totalBookings.toString(), Icons.Default.EventNote, CobaltSoft, BrandBlue, Modifier.weight(1f))
                            DesktopKpiCard("Completed", completedBookings.toString(), Icons.Default.CheckCircle, EmeraldSoft, EmeraldGreen, Modifier.weight(1f))
                            DesktopKpiCard("Upcoming", upcomingBookings.toString(), Icons.Default.Schedule, AmberSoft, AmberOrange, Modifier.weight(1f))
                            DesktopKpiCard("Cancelled", cancelledBookings.toString(), Icons.Default.Cancel, CrimsonSoft, CrimsonRed, Modifier.weight(1f))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DesktopKpiCard("Available Drivers", "${drivers.count { it.availability == "Available" }}/${drivers.size}", Icons.Default.Badge, VioletSoft, VioletPurple, Modifier.weight(1f))
                            DesktopKpiCard("Available Vehicles", "${vehicles.count { it.availability == "Available" }}/${vehicles.size}", Icons.Default.DirectionsCar, IndigoSoft, IndigoAccent, Modifier.weight(1f))
                            DesktopKpiCard("Total Earnings", FormatUtils.formatInr(totalEarnings), Icons.Default.CurrencyRupee, EmeraldSoft, EmeraldGreen, Modifier.weight(1f))
                            DesktopKpiCard("Net Profit", FormatUtils.formatInr(netProfit), Icons.Default.TrendingUp, CobaltSoft, BrandBlue, Modifier.weight(1f))
                        }
                    }
                }
            }

            // EARNINGS OVERVIEW + QUICK ACTIONS (Side-by-side on wide, stacked on mobile)
            item {
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        EarningsChartCard(
                            selectedPeriod = selectedPeriod,
                            onSelectPeriod = { selectedPeriod = it },
                            showPeriodMenu = showPeriodMenu,
                            onToggleMenu = { showPeriodMenu = it },
                            totalEarnings = totalEarnings,
                            totalExpenses = totalExpenses,
                            chartPoints = chartPoints,
                            useBarChart = true,
                            modifier = Modifier.weight(1.25f)
                        )
                        QuickActionsCard(
                            onOpenNewBooking = onOpenNewBooking,
                            onOpenReceivePayment = onOpenReceivePayment,
                            onOpenAddDriver = onOpenAddDriver,
                            onOpenAddVehicle = onOpenAddVehicle,
                            onOpenAddExpense = onOpenAddExpense,
                            onOpenAkku = onOpenAkku,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        EarningsChartCard(
                            selectedPeriod = selectedPeriod,
                            onSelectPeriod = { selectedPeriod = it },
                            showPeriodMenu = showPeriodMenu,
                            onToggleMenu = { showPeriodMenu = it },
                            totalEarnings = totalEarnings,
                            totalExpenses = totalExpenses,
                            chartPoints = chartPoints,
                            useBarChart = false,
                            modifier = Modifier.fillMaxWidth()
                        )
                        QuickActionsCard(
                            onOpenNewBooking = onOpenNewBooking,
                            onOpenReceivePayment = onOpenReceivePayment,
                            onOpenAddDriver = onOpenAddDriver,
                            onOpenAddVehicle = onOpenAddVehicle,
                            onOpenAddExpense = onOpenAddExpense,
                            onOpenAkku = onOpenAkku,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // RECENT BOOKINGS CARD (Matching reference list with View All ->)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = CardSurface),
                    border = BorderStroke(1.dp, CardBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Bookings",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextDark
                            )
                            TextButton(onClick = { onNavigate("bookings") }) {
                                Text("View All", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = BrandBlue)
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "View all bookings",
                                    tint = BrandBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        if (bookings.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("No bookings yet. Tap New Booking to get started.", color = TextMuted, fontSize = 13.sp)
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                bookings.take(4).forEach { booking ->
                                    RecentBookingRow(
                                        booking = booking,
                                        onClick = { onOpenBookingDetail(booking) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBlueGradientCard(
    title: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(92.dp),
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 4.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF2676FA), BrandBlue, BrandBlueDark)
                    )
                )
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = value,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = title,
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniStatusCard(
    count: String,
    label: String,
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = iconTint, modifier = Modifier.size(18.dp))
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = count,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextDark
            )
            Text(
                text = label,
                fontSize = 11.sp,
                color = TextMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DesktopKpiCard(
    title: String,
    value: String,
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = iconTint, modifier = Modifier.size(22.dp))
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = TextDark, maxLines = 1)
                Text(text = title, fontSize = 12.sp, color = TextMuted, maxLines = 1)
            }
        }
    }
}

@Composable
private fun EarningsChartCard(
    selectedPeriod: String,
    onSelectPeriod: (String) -> Unit,
    showPeriodMenu: Boolean,
    onToggleMenu: (Boolean) -> Unit,
    totalEarnings: Double,
    totalExpenses: Double,
    chartPoints: List<Float>,
    useBarChart: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Earnings Overview",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextDark
                )

                Box {
                    Surface(
                        onClick = { onToggleMenu(true) },
                        shape = RoundedCornerShape(8.dp),
                        color = MutedSurface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = selectedPeriod, fontSize = 12.sp, color = TextBody, fontWeight = FontWeight.Medium)
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Select period", tint = TextMuted, modifier = Modifier.size(16.dp))
                        }
                    }
                    DropdownMenu(
                        expanded = showPeriodMenu,
                        onDismissRequest = { onToggleMenu(false) }
                    ) {
                        listOf("This Week", "This Month", "This Year").forEach { p ->
                            DropdownMenuItem(
                                text = { Text(p) },
                                onClick = {
                                    onSelectPeriod(p)
                                    onToggleMenu(false)
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (useBarChart) {
                val baseInc = totalEarnings.toFloat()
                val baseExp = totalExpenses.toFloat()
                val incSeries = if (baseInc <= 0f) List(6) { 0f } else listOf(0f, 0f, 0f, 0f, baseInc * 0.5f, baseInc)
                val expSeries = if (baseExp <= 0f) List(6) { 0f } else listOf(0f, 0f, 0f, 0f, baseExp * 0.5f, baseExp)
                GroupedIncomeExpenseBarChart(
                    incomeValues = incSeries,
                    expenseValues = expSeries,
                    labels = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun")
                )
            } else {
                EarningsAreaLineChart(
                    values = chartPoints,
                    labels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"),
                    peakLabel = FormatUtils.formatInr(totalEarnings)
                )
            }
        }
    }
}

@Composable
private fun QuickActionsCard(
    onOpenNewBooking: () -> Unit,
    onOpenReceivePayment: () -> Unit,
    onOpenAddDriver: () -> Unit,
    onOpenAddVehicle: () -> Unit,
    onOpenAddExpense: () -> Unit,
    onOpenAkku: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CardSurface),
        border = BorderStroke(1.dp, CardBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Quick Actions",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextDark
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PastelActionTile("New Booking", Icons.Default.EventAvailable, CobaltSoft, BrandBlue, Modifier.weight(1f), onOpenNewBooking)
                PastelActionTile("Receive Pay", Icons.Default.Payments, EmeraldSoft, EmeraldGreen, Modifier.weight(1f), onOpenReceivePayment)
                PastelActionTile("Add Driver", Icons.Default.PersonAddAlt1, VioletSoft, VioletPurple, Modifier.weight(1f), onOpenAddDriver)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PastelActionTile("Add Vehicle", Icons.Default.DirectionsCar, IndigoSoft, IndigoAccent, Modifier.weight(1f), onOpenAddVehicle)
                PastelActionTile("Add Expense", Icons.Default.ReceiptLong, CrimsonSoft, CrimsonRed, Modifier.weight(1f), onOpenAddExpense)
                PastelActionTile("Ask AKKU", Icons.Default.AutoAwesome, AmberSoft, AmberOrange, Modifier.weight(1f), onOpenAkku)
            }
        }
    }
}

@Composable
private fun PastelActionTile(
    label: String,
    icon: ImageVector,
    bgColor: Color,
    tintColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(78.dp),
        shape = RoundedCornerShape(14.dp),
        color = bgColor
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tintColor,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextDark,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentBookingRow(
    booking: BookingEntity,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        color = CanvasLight,
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CarSideVectorIllustration(
                modifier = Modifier
                    .width(50.dp)
                    .height(34.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = booking.id,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = TextDark
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill(status = booking.bookingStatus)
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${booking.customerName} • ${booking.pickupLocation} → ${booking.destination}",
                    fontSize = 12.sp,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = FormatUtils.formatInr(booking.totalCharge),
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = BrandBlue
                )
                Text(
                    text = booking.pickupTime,
                    fontSize = 11.sp,
                    color = TextMuted
                )
            }
        }
    }
}
