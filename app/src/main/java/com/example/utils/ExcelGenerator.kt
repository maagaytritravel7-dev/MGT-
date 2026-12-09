package com.example.utils

import android.content.Context
import com.example.data.BookingEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates genuine Office Open XML (.xlsx) spreadsheets with zero heavy third-party dependencies.
 * Opens natively in Microsoft Excel, Google Sheets, LibreOffice, and Android viewers.
 */
object ExcelGenerator {

    val BOOKING_COLUMNS = listOf(
        "Booking ID",
        "Booking Date",
        "Customer Name",
        "Customer Phone Number",
        "Pickup Address",
        "Drop Address",
        "Journey Date",
        "Journey Time",
        "Vehicle Details",
        "Driver Details",
        "Total Fare (INR)",
        "Advance Payment (INR)",
        "Remaining Payment (INR)",
        "Payment Status",
        "Booking Status",
        "Additional Notes"
    )

    data class DailyDriveLocation(
        val year: String,
        val monthName: String,
        val fileName: String,
        val sheetName: String
    )

    fun resolveDailyLocation(journeyDateIso: String): DailyDriveLocation {
        val clean = journeyDateIso.trim()
        val parsed = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(clean)
        }.getOrNull() ?: Date()

        val year = SimpleDateFormat("yyyy", Locale.US).format(parsed)
        val monthName = SimpleDateFormat("MMMM", Locale.US).format(parsed)
        val ddmmyyyy = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(parsed)
        return DailyDriveLocation(
            year = year,
            monthName = monthName,
            fileName = "$ddmmyyyy.xlsx",
            sheetName = ddmmyyyy
        )
    }

    /**
     * Generates a daily .xlsx file (e.g. 09-12-2026.xlsx) containing all bookings for [journeyDateIso].
     */
    fun generateDailyBookingsXlsx(
        context: Context,
        journeyDateIso: String,
        bookingsForDate: List<BookingEntity>
    ): File {
        val loc = resolveDailyLocation(journeyDateIso)
        val exportDir = File(context.cacheDir, "excel_exports").apply { mkdirs() }
        val file = File(exportDir, loc.fileName)
        val sheets = listOf(loc.sheetName to bookingsToRows(bookingsForDate))
        writeWorkbook(file, sheets)
        return file
    }

    /**
     * Generates a complete .xlsx report with a separate sheet tab for each booking date plus Summary.
     */
    fun generateMultiDateBookingsWorkbookXlsx(
        context: Context,
        allBookings: List<BookingEntity>,
        fileName: String = "MG_Travels_Bookings_${FormatUtils.todayIso()}.xlsx"
    ): File {
        val exportDir = File(context.cacheDir, "excel_exports").apply { mkdirs() }
        val file = File(exportDir, fileName)

        val summaryRows = mutableListOf<List<CellValue>>()
        summaryRows += listOf(
            CellValue.Text("MG TRAVELS - BOOKING SUMMARY"),
            CellValue.Text("Generated: ${SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.US).format(Date())}")
        )
        summaryRows += listOf(
            CellValue.Text("Total Bookings"),
            CellValue.Number(allBookings.size.toDouble()),
            CellValue.Text("Total Fare (INR)"),
            CellValue.Number(allBookings.sumOf { it.totalCharge }),
            CellValue.Text("Total Advance / Paid (INR)"),
            CellValue.Number(allBookings.sumOf { it.totalPaid }),
            CellValue.Text("Remaining Due (INR)"),
            CellValue.Number(allBookings.filter { it.bookingStatus != "Cancelled" }.sumOf { it.remainingPayment })
        )
        summaryRows.add(emptyList())
        summaryRows.add(BOOKING_COLUMNS.map { CellValue.Text(it) })
        summaryRows.addAll(allBookings.map { bookingToRow(it) })

        val dateSheets = allBookings
            .groupBy { it.journeyDate }
            .toSortedMap(compareByDescending { it })
            .map { (dateIso, list) ->
                val loc = resolveDailyLocation(dateIso)
                loc.sheetName to (listOf(BOOKING_COLUMNS.map { CellValue.Text(it) }) + list.map { bookingToRow(it) })
            }

        val allSheets = listOf("All Bookings" to summaryRows) + dateSheets
        writeWorkbook(file, allSheets)
        return file
    }

    private fun bookingsToRows(bookings: List<BookingEntity>): List<List<CellValue>> {
        val header = BOOKING_COLUMNS.map { CellValue.Text(it) }
        return listOf(header) + bookings.map { bookingToRow(it) }
    }

    private fun bookingToRow(b: BookingEntity): List<CellValue> {
        val bookingDate = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date(b.createdAt))
        val journeyDisplay = resolveDailyLocation(b.journeyDate).sheetName
        val vehicleDetails = listOf(b.vehicleName.ifBlank { b.vehicleId }, b.vehicleNumber)
            .filter { it.isNotBlank() }
            .joinToString(" - ")
        val driverDetails = listOf(b.driverName.ifBlank { b.driverId }, b.driverPhone)
            .filter { it.isNotBlank() }
            .joinToString(" - ")

        return listOf(
            CellValue.Text(b.id),
            CellValue.Text(bookingDate),
            CellValue.Text(b.customerName),
            CellValue.Text(b.customerPhone),
            CellValue.Text(b.pickupLocation),
            CellValue.Text(b.destination),
            CellValue.Text(journeyDisplay),
            CellValue.Text(b.pickupTime),
            CellValue.Text(vehicleDetails),
            CellValue.Text(driverDetails),
            CellValue.Number(b.totalCharge),
            CellValue.Number(b.advancePayment),
            CellValue.Number(b.remainingPayment),
            CellValue.Text(b.paymentStatus),
            CellValue.Text(b.bookingStatus),
            CellValue.Text(b.notes)
        )
    }

    private sealed class CellValue {
        data class Text(val value: String) : CellValue()
        data class Number(val value: Double) : CellValue()
    }

    private fun writeWorkbook(outputFile: File, rawSheets: List<Pair<String, List<List<CellValue>>>>) {
        val sheets = if (rawSheets.isEmpty()) {
            listOf("Bookings" to listOf(BOOKING_COLUMNS.map { CellValue.Text(it) }))
        } else {
            val usedNames = mutableSetOf<String>()
            rawSheets.mapIndexed { idx, (name, rows) ->
                val sanitized = sanitizeSheetName(name, usedNames, idx + 1)
                sanitized to rows
            }
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putTextEntry("[Content_Types].xml", buildContentTypesXml(sheets.size))
            zip.putTextEntry("_rels/.rels", ROOT_RELS_XML)
            zip.putTextEntry("xl/workbook.xml", buildWorkbookXml(sheets.map { it.first }))
            zip.putTextEntry("xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
            zip.putTextEntry("xl/styles.xml", STYLES_XML)
            sheets.forEachIndexed { index, (_, rows) ->
                zip.putTextEntry("xl/worksheets/sheet${index + 1}.xml", buildWorksheetXml(rows))
            }
        }
        FileOutputStream(outputFile).use { it.write(baos.toByteArray()) }
    }

    private fun sanitizeSheetName(raw: String, used: MutableSet<String>, fallbackIndex: Int): String {
        val cleaned = raw.replace(Regex("[\\\\/*?:\\[\\]]"), "-").trim().take(31).ifBlank { "Sheet$fallbackIndex" }
        var candidate = cleaned
        var counter = 2
        while (!used.add(candidate)) {
            val suffix = "_$counter"
            candidate = cleaned.take(31 - suffix.length) + suffix
            counter++
        }
        return candidate
    }

    private fun ZipOutputStream.putTextEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun buildContentTypesXml(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
        append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
        for (i in 1..sheetCount) {
            append("""<Override PartName="/xl/worksheets/sheet$i.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
        }
        append("""</Types>""")
    }

    private fun buildWorkbookXml(sheetNames: List<String>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        append("""<sheets>""")
        sheetNames.forEachIndexed { idx, name ->
            append("""<sheet name="${escapeXml(name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
        }
        append("""</sheets>""")
        append("""</workbook>""")
    }

    private fun buildWorkbookRelsXml(sheetCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        for (i in 1..sheetCount) {
            append("""<Relationship Id="rId$i" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$i.xml"/>""")
        }
        append("""<Relationship Id="rId${sheetCount + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
        append("""</Relationships>""")
    }

    private fun buildWorksheetXml(rows: List<List<CellValue>>): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        append("""<cols>""")
        val colWidths = listOf(14, 14, 22, 18, 28, 28, 14, 13, 26, 24, 16, 16, 18, 15, 16, 32)
        colWidths.forEachIndexed { i, w ->
            append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""")
        }
        append("""</cols>""")
        append("""<sheetData>""")
        rows.forEachIndexed { rowIdx, row ->
            val rNum = rowIdx + 1
            val isHeaderRow = (rowIdx == 0 && row.size == BOOKING_COLUMNS.size) ||
                (row.size == BOOKING_COLUMNS.size && (row.firstOrNull() as? CellValue.Text)?.value == "Booking ID")
            append("""<row r="$rNum"${if (isHeaderRow) """ ht="22" customHeight="1"""" else ""}>""")
            row.forEachIndexed { colIdx, cell ->
                val ref = "${colLetters(colIdx)}$rNum"
                val style = when {
                    isHeaderRow -> "1"
                    cell is CellValue.Number -> "2"
                    else -> "0"
                }
                when (cell) {
                    is CellValue.Text -> {
                        append("""<c r="$ref" t="inlineStr" s="$style"><is><t>${escapeXml(cell.value)}</t></is></c>""")
                    }
                    is CellValue.Number -> {
                        append("""<c r="$ref" s="$style"><v>${cell.value}</v></c>""")
                    }
                }
            }
            append("""</row>""")
        }
        append("""</sheetData>""")
        append("""</worksheet>""")
    }

    private fun colLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.insert(0, ('A'.code + (n % 26)).toChar())
            n = n / 26 - 1
        }
        return sb.toString()
    }

    private fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code >= 0x20 || ch == '\n' || ch == '\r' || ch == '\t') sb.append(ch)
            }
        }
        return sb.toString()
    }

    private const val ROOT_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""

    // Style 0: default text, Style 1: Cobalt blue header with bold white font, Style 2: INR numeric format
    private const val STYLES_XML = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <numFmts count="1">
    <numFmt numFmtId="164" formatCode="#,##0.00"/>
  </numFmts>
  <fonts count="2">
    <font><sz val="11"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF1D63DC"/></patternFill></fill>
  </fills>
  <borders count="1">
    <border><left/><right/><top/><bottom/><diagonal/></border>
  </borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="3">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
    <xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
  </cellXfs>
</styleSheet>"""
}
