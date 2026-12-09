package com.example.utils

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.BookingEntity
import com.example.data.ExpenseEntity
import com.example.data.PaymentEntity
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {
    private val indianFormat: NumberFormat = NumberFormat.getNumberInstance(Locale("en", "IN")).apply {
        maximumFractionDigits = 0
    }

    fun formatInr(amount: Double): String {
        val sign = if (amount < 0) "-" else ""
        return "${sign}₹${indianFormat.format(kotlin.math.abs(amount).toLong())}"
    }

    fun formatDateDisplay(isoDate: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val formatter = SimpleDateFormat("dd MMM yyyy", Locale.US)
            val d = parser.parse(isoDate)
            if (d != null) formatter.format(d) else isoDate
        } catch (_: Exception) {
            isoDate
        }
    }

    fun todayIso(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun sanitizeCsvCell(value: String): String {
        val trimmed = value.replace("\"", "\"\"")
        val safe = if (trimmed.startsWith("=") || trimmed.startsWith("+") ||
            trimmed.startsWith("-") || trimmed.startsWith("@")
        ) "'$trimmed" else trimmed
        return "\"$safe\""
    }
}

object IntentHelper {
    fun dialPhone(context: Context, phone: String) {
        val cleaned = phone.replace(Regex("[^+0-9]"), "")
        if (cleaned.isBlank()) return
        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned"))
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Unable to open dialer", Toast.LENGTH_SHORT).show()
        }
    }

    fun openWhatsApp(context: Context, phone: String, message: String) {
        val digits = phone.replace(Regex("[^0-9]"), "")
        val normalized = if (digits.length == 10) "91$digits" else digits
        val encoded = URLEncoder.encode(message, "UTF-8")
        val url = if (normalized.isNotBlank()) {
            "https://wa.me/$normalized?text=$encoded"
        } else {
            "https://wa.me/?text=$encoded"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
        }
    }

    fun buildOsmDirectionsUrl(
        pickup: String,
        destination: String,
        pickupLat: Double? = null,
        pickupLng: Double? = null,
        dropLat: Double? = null,
        dropLng: Double? = null
    ): String {
        return if (pickupLat != null && pickupLng != null && dropLat != null && dropLng != null &&
            com.example.maps.GeocodingAndRoutingService.isValidLatLng(pickupLat, pickupLng) &&
            com.example.maps.GeocodingAndRoutingService.isValidLatLng(dropLat, dropLng)
        ) {
            "https://www.openstreetmap.org/directions?engine=fossgis_osrm_car&route=$pickupLat%2C$pickupLng%3B$dropLat%2C$dropLng"
        } else {
            val query = URLEncoder.encode(destination.ifBlank { pickup }.ifBlank { "India" }, "UTF-8")
            "https://www.openstreetmap.org/search?query=$query"
        }
    }

    fun buildGeoNavigationUri(
        destination: String,
        lat: Double? = null,
        lng: Double? = null
    ): Uri {
        val label = URLEncoder.encode(destination.ifBlank { "Destination" }, "UTF-8")
        return if (lat != null && lng != null && com.example.maps.GeocodingAndRoutingService.isValidLatLng(lat, lng)) {
            Uri.parse("geo:$lat,$lng?q=$lat,$lng($label)")
        } else {
            Uri.parse("geo:0,0?q=$label")
        }
    }

    fun openMapsRoute(
        context: Context,
        pickup: String,
        destination: String,
        pickupLat: Double? = null,
        pickupLng: Double? = null,
        dropLat: Double? = null,
        dropLng: Double? = null
    ) {
        val url = buildOsmDirectionsUrl(pickup, destination, pickupLat, pickupLng, dropLat, dropLng)
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Unable to open route map", Toast.LENGTH_SHORT).show()
        }
    }

    fun openMapsNavigation(
        context: Context,
        destination: String,
        lat: Double? = null,
        lng: Double? = null
    ) {
        val geoIntent = Intent(Intent.ACTION_VIEW, buildGeoNavigationUri(destination, lat, lng))
        runCatching {
            context.startActivity(Intent.createChooser(geoIntent, "Navigate with Map App"))
        }.onFailure {
            val fallbackUrl = if (lat != null && lng != null && com.example.maps.GeocodingAndRoutingService.isValidLatLng(lat, lng)) {
                "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=16/$lat/$lng"
            } else {
                val q = URLEncoder.encode(destination.ifBlank { "India" }, "UTF-8")
                "https://www.openstreetmap.org/search?query=$q"
            }
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl))
            runCatching { context.startActivity(webIntent) }.onFailure {
                Toast.makeText(context, "No external map app or browser available", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun searchLocationOnMaps(context: Context, query: String) {
        val clean = query.ifBlank { "New Delhi" }
        val geoIntent = Intent(Intent.ACTION_VIEW, buildGeoNavigationUri(clean))
        runCatching { context.startActivity(geoIntent) }.onFailure {
            val q = URLEncoder.encode(clean, "UTF-8")
            val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/search?query=$q"))
            runCatching { context.startActivity(webIntent) }.onFailure {
                Toast.makeText(context, "Unable to open map search", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun sendEmail(context: Context, to: String, subject: String, body: String) {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:")
            if (to.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "No email app found", Toast.LENGTH_SHORT).show()
        }
    }

    fun addToCalendar(context: Context, booking: BookingEntity) {
        val intent = Intent(Intent.ACTION_EDIT).apply {
            type = "vnd.android.cursor.item/event"
            putExtra("title", "MG Travels: ${booking.id} - ${booking.customerName}")
            putExtra("description", "Route: ${booking.pickupLocation} to ${booking.destination}\nVehicle: ${booking.vehicleName.ifBlank { booking.vehicleId }}\nDriver: ${booking.driverName.ifBlank { booking.driverId }}")
            putExtra("eventLocation", booking.pickupLocation)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "No calendar app available", Toast.LENGTH_SHORT).show()
        }
    }

    fun shareFile(context: Context, file: File, mimeType: String, chooserTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }
}

object ReportGenerator {
    fun generateBookingPdfReceipt(
        context: Context,
        booking: BookingEntity,
        payments: List<PaymentEntity>
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportDir, "MG_Travels_Receipt_${booking.id}.pdf")
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas: Canvas = page.canvas

        val headerPaint = Paint().apply { color = Color.parseColor("#1D63DC") }
        canvas.drawRect(0f, 0f, 595f, 110f, headerPaint)

        // Draw Logo if available
        val logoBitmap = BitmapFactory.decodeResource(context.resources, R.drawable.mg_travels_logo)
        if (logoBitmap != null) {
            val scaled = Bitmap.createScaledBitmap(logoBitmap, 72, 72, true)
            canvas.drawBitmap(scaled, null, Rect(32, 19, 104, 91), null)
        }

        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = Paint().apply {
            color = Color.parseColor("#DBEAFE")
            textSize = 13f
        }
        canvas.drawText("MG TRAVELS", 122f, 50f, titlePaint)
        canvas.drawText("Official Booking & Payment Receipt", 122f, 72f, subPaint)
        canvas.drawText("Booking ID: ${booking.id}", 410f, 50f, titlePaint.apply { textSize = 16f })
        canvas.drawText("Date: ${FormatUtils.formatDateDisplay(booking.journeyDate)}", 410f, 72f, subPaint)

        val labelPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 12f }
        val valuePaint = Paint().apply {
            color = Color.parseColor("#0F172A")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val linePaint = Paint().apply { color = Color.parseColor("#E2E8F0"); strokeWidth = 1.5f }

        var y = 150f
        fun drawField(label: String, value: String) {
            canvas.drawText(label, 40f, y, labelPaint)
            canvas.drawText(value, 210f, y, valuePaint)
            y += 28f
        }

        drawField("Customer Name", booking.customerName)
        drawField("Customer Phone", booking.customerPhone)
        drawField("Customer Address", booking.customerAddress.ifBlank { "-" })
        canvas.drawLine(40f, y - 8f, 555f, y - 8f, linePaint)
        y += 14f

        drawField("Pickup Location", "${booking.pickupLocation} (${booking.pickupTime})")
        drawField("Destination", booking.destination)
        drawField("Trip Type", "${booking.journeyType} • ${booking.distance.toInt()} km")
        drawField("Vehicle", "${booking.vehicleName.ifBlank { booking.vehicleId }} (${booking.vehicleNumber})")
        drawField("Driver", "${booking.driverName.ifBlank { booking.driverId }} (${booking.driverPhone})")
        canvas.drawLine(40f, y - 8f, 555f, y - 8f, linePaint)
        y += 14f

        drawField("Total Charge", FormatUtils.formatInr(booking.totalCharge))
        drawField("Advance Payment", FormatUtils.formatInr(booking.advancePayment))
        drawField("Total Paid", FormatUtils.formatInr(booking.totalPaid))
        drawField("Remaining Balance", FormatUtils.formatInr(booking.remainingPayment))
        drawField("Payment Status", booking.paymentStatus)
        drawField("Booking Status", booking.bookingStatus)

        if (payments.isNotEmpty()) {
            canvas.drawLine(40f, y - 8f, 555f, y - 8f, linePaint)
            y += 18f
            canvas.drawText("Payment Ledger", 40f, y, valuePaint)
            y += 22f
            payments.take(6).forEach { p ->
                canvas.drawText("• ${p.paymentDate}  |  ${p.paymentMethod}  |  ${FormatUtils.formatInr(p.amount)}", 50f, y, labelPaint.apply { textSize = 12f })
                y += 20f
            }
        }

        val footerPaint = Paint().apply { color = Color.parseColor("#64748B"); textSize = 11f }
        canvas.drawText("Generated by MG Travels • ${SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US).format(Date())}", 40f, 795f, footerPaint)

        doc.finishPage(page)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun generateBookingsCsvReport(
        context: Context,
        bookings: List<BookingEntity>,
        expenses: List<ExpenseEntity>,
        isExcelCompatible: Boolean
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val ext = if (isExcelCompatible) "xls.csv" else "csv"
        val file = File(exportDir, "MG_Travels_Report_${FormatUtils.todayIso()}.$ext")
        val sb = StringBuilder()
        sb.appendLine("Booking ID,Customer Name,Customer Phone,Journey Date,Pickup Time,Pickup Location,Destination,Vehicle,Driver,Trip Type,Distance (km),Total Charge (INR),Advance Paid (INR),Total Paid (INR),Remaining (INR),Payment Status,Booking Status,Payment Method,Notes")
        bookings.forEach { b ->
            val cols = listOf(
                b.id, b.customerName, b.customerPhone, b.journeyDate, b.pickupTime,
                b.pickupLocation, b.destination, b.vehicleName.ifBlank { b.vehicleId },
                b.driverName.ifBlank { b.driverId }, b.journeyType, b.distance.toString(),
                b.totalCharge.toString(), b.advancePayment.toString(), b.totalPaid.toString(),
                b.remainingPayment.toString(), b.paymentStatus, b.bookingStatus, b.paymentMethod, b.notes
            ).joinToString(",") { FormatUtils.sanitizeCsvCell(it) }
            sb.appendLine(cols)
        }
        sb.appendLine()
        sb.appendLine("Expense ID,Category,Amount (INR),Date,Vehicle,Description,Payment Method")
        expenses.forEach { e ->
            val cols = listOf(
                e.id, e.category, e.amount.toString(), e.date, e.vehicleId, e.description, e.paymentMethod
            ).joinToString(",") { FormatUtils.sanitizeCsvCell(it) }
            sb.appendLine(cols)
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }
}
