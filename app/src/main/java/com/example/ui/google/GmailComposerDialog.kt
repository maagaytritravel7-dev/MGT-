package com.example.ui.google

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.BookingEntity
import com.example.data.PaymentEntity
import com.example.google.GoogleServiceType
import com.example.google.rememberGoogleOAuthLauncher
import com.example.ui.theme.*
import com.example.utils.ExcelGenerator
import com.example.utils.FormatUtils
import com.example.utils.IntentHelper
import com.example.utils.ReportGenerator
import com.example.viewmodel.MainViewModel
import java.io.File
import java.util.UUID

@Composable
fun GmailComposerDialog(
    viewModel: MainViewModel,
    booking: BookingEntity? = null,
    bookingPayments: List<PaymentEntity> = emptyList(),
    initialTemplate: String = if (booking != null) "Booking Confirmation" else "Daily Report",
    initialAttachExcel: Boolean = booking == null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val bookings by viewModel.bookings.collectAsState()
    val gmailConnected by viewModel.gmailConnected.collectAsState()
    val googleBusy by viewModel.googleBusy.collectAsState()
    val emailStatus by viewModel.emailStatus.collectAsState()
    val lastError by viewModel.lastEmailError.collectAsState()
    val launchOAuth = rememberGoogleOAuthLauncher(viewModel)

    var templateType by remember { mutableStateOf(initialTemplate) }
    var toEmail by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var attachmentChoice by remember {
        mutableStateOf(
            when {
                initialAttachExcel && booking == null -> "Full Excel (.xlsx)"
                initialAttachExcel -> "Daily Excel (.xlsx)"
                booking != null -> "PDF Receipt"
                else -> "None"
            }
        )
    }
    var showPreview by remember { mutableStateOf(false) }
    var draftingAi by remember { mutableStateOf(false) }
    var idempotencyKey by remember { mutableStateOf(UUID.randomUUID().toString()) }

    fun loadDraft(type: String) {
        draftingAi = true
        viewModel.resetEmailStatus()
        idempotencyKey = UUID.randomUUID().toString()
        viewModel.draftEmailWithAkku(type, booking) { s, b ->
            subject = s
            body = b
            draftingAi = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.resetEmailStatus()
        loadDraft(initialTemplate)
    }

    fun buildAttachmentFile(): File? {
        return when (attachmentChoice) {
            "PDF Receipt" -> booking?.let { ReportGenerator.generateBookingPdfReceipt(context, it, bookingPayments) }
            "Daily Excel (.xlsx)" -> {
                val dateIso = booking?.journeyDate ?: FormatUtils.todayIso()
                val dayBookings = bookings.filter { it.journeyDate == dateIso }
                ExcelGenerator.generateDailyBookingsXlsx(context, dateIso, dayBookings)
            }
            "Full Excel (.xlsx)" -> ExcelGenerator.generateMultiDateBookingsWorkbookXlsx(context, bookings)
            else -> null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = CardSurface)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BrandNavy)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Email, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Gmail Business Composer", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(
                            text = if (gmailConnected) "Gmail API Ready • Status: $emailStatus" else "Gmail Disconnected",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 11.sp
                        )
                    }
                    TextButton(onClick = { showPreview = !showPreview }) {
                        Text(if (showPreview) "Edit" else "Preview", color = AmberGold, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close Composer", tint = Color.White)
                    }
                }

                if (googleBusy || draftingAi) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = BrandBlue)
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Email Status Banner + Retry
                    item {
                        val (bg, fg, statusMsg) = when (emailStatus) {
                            "Sent" -> Triple(EmeraldSoft, EmeraldGreen, "Email sent successfully via Gmail API.")
                            "Failed" -> Triple(CrimsonSoft, CrimsonRed, lastError ?: "Sending failed.")
                            "Sending" -> Triple(CobaltSoft, BrandBlue, "Sending email via Gmail API...")
                            else -> Triple(MutedSurface, TextMuted, "Email prepared. Review before sending.")
                        }
                        Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(statusMsg, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                if (emailStatus == "Failed" && toEmail.contains("@")) {
                                    TextButton(onClick = {
                                        viewModel.sendBookingEmailViaGmail(
                                            toEmail = toEmail.trim(),
                                            subject = subject.trim(),
                                            bodyText = body,
                                            attachmentFile = buildAttachmentFile(),
                                            idempotencyKey = idempotencyKey
                                        )
                                    }) {
                                        Text("Retry", color = CrimsonRed, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    if (showPreview) {
                        item {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = CanvasLight),
                                border = BorderStroke(1.dp, CardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("EMAIL PREVIEW", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = BrandBlue)
                                    Text("To: ${toEmail.ifBlank { "(Enter recipient)" }}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDark)
                                    Text("Subject: $subject", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextDark)
                                    if (attachmentChoice != "None") {
                                        Surface(color = EmeraldSoft, shape = RoundedCornerShape(8.dp)) {
                                            Text("Attachment: $attachmentChoice", color = EmeraldGreen, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                                        }
                                    }
                                    HorizontalDivider(color = CardBorder)
                                    Text(body, fontSize = 13.sp, color = TextBody, lineHeight = 19.sp)
                                }
                            }
                        }
                    } else {
                        // Template Type Chips + Ask AKKU Draft Button
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Email Purpose", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                                FilledTonalButton(
                                    onClick = { loadDraft(templateType) },
                                    enabled = !draftingAi,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("AKKU Draft", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    "Booking Confirmation",
                                    "Booking Details",
                                    "Invoice / Receipt",
                                    "Daily Report",
                                    "Payment Reminder",
                                    "Custom Email"
                                ).forEach { t ->
                                    FilterChip(
                                        selected = templateType == t,
                                        onClick = {
                                            templateType = t
                                            loadDraft(t)
                                        },
                                        label = { Text(t, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        item {
                            OutlinedTextField(
                                value = toEmail,
                                onValueChange = {
                                    toEmail = it
                                    idempotencyKey = UUID.randomUUID().toString()
                                },
                                label = { Text("Recipient Email *") },
                                placeholder = { Text("customer@gmail.com") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gmail_to_input")
                            )
                        }

                        item {
                            OutlinedTextField(
                                value = subject,
                                onValueChange = {
                                    subject = it
                                    idempotencyKey = UUID.randomUUID().toString()
                                },
                                label = { Text("Subject *") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gmail_subject_input")
                            )
                        }

                        item {
                            OutlinedTextField(
                                value = body,
                                onValueChange = {
                                    body = it
                                    idempotencyKey = UUID.randomUUID().toString()
                                },
                                label = { Text("Message *") },
                                minLines = 5,
                                maxLines = 10,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("gmail_body_input")
                            )
                        }

                        item {
                            Text("Attachment", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextMuted)
                            Spacer(modifier = Modifier.height(4.dp))
                            val options = buildList {
                                add("None")
                                if (booking != null) add("PDF Receipt")
                                add("Daily Excel (.xlsx)")
                                add("Full Excel (.xlsx)")
                            }
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                options.forEach { opt ->
                                    FilterChip(
                                        selected = attachmentChoice == opt,
                                        onClick = { attachmentChoice = opt },
                                        label = { Text(opt, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Footer Buttons
                HorizontalDivider(color = CardBorder)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            IntentHelper.sendEmail(context, toEmail.trim(), subject.trim(), body)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Email App", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            if (!gmailConnected) {
                                launchOAuth(listOf(GoogleServiceType.GMAIL))
                            } else if (toEmail.contains("@") && subject.isNotBlank() && body.isNotBlank()) {
                                viewModel.sendBookingEmailViaGmail(
                                    toEmail = toEmail.trim(),
                                    subject = subject.trim(),
                                    bodyText = body,
                                    attachmentFile = buildAttachmentFile(),
                                    idempotencyKey = idempotencyKey
                                )
                            }
                        },
                        enabled = !googleBusy && (!gmailConnected || (toEmail.contains("@") && subject.isNotBlank())),
                        modifier = Modifier
                            .weight(1.5f)
                            .testTag("gmail_send_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandBlue)
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (gmailConnected) "Send via Gmail" else "Connect Gmail", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
