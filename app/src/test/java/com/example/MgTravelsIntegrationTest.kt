package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.BookingEntity
import com.example.data.SyncQueueEntity
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCustomException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.example.google.BackupCrypto
import com.example.google.GoogleApiErrorKind
import com.example.google.GoogleApiException
import com.example.google.GoogleAuthDiagnostics
import com.example.google.GoogleAuthErrorCategory
import com.example.google.GoogleServiceType
import com.example.google.GoogleWorkspacePrefs
import com.example.google.GoogleWorkspaceService
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.example.maps.GeocodingAndRoutingService
import com.example.maps.GpsFetchResult
import com.example.maps.GpsLocationHelper
import com.example.maps.MapServiceConfig
import com.example.utils.ExcelGenerator
import com.example.utils.FormatUtils
import com.example.utils.IntentHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MgTravelsIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var originalGoogleHttp: OkHttpClient
    private lateinit var originalMapsHttp: OkHttpClient

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        originalGoogleHttp = GoogleWorkspaceService.http
        originalMapsHttp = GeocodingAndRoutingService.http
        GoogleWorkspaceService.clearSentEmailCacheForTesting()
        GeocodingAndRoutingService.clearCachesForTesting()
    }

    @After
    fun tearDown() {
        db.close()
        GoogleWorkspaceService.http = originalGoogleHttp
        GeocodingAndRoutingService.http = originalMapsHttp
        GoogleWorkspaceService.clearSentEmailCacheForTesting()
        GeocodingAndRoutingService.clearCachesForTesting()
    }

    @Test
    fun `empty database has no demo data and saves bookings with or without coordinates`() = runTest {
        assertEquals(0, db.userDao().getAccountCount().first())
        assertTrue(db.bookingDao().getAllBookings().first().isEmpty())
        assertTrue(db.driverDao().getAllDrivers().first().isEmpty())
        assertTrue(db.vehicleDao().getAllVehicles().first().isEmpty())
        assertTrue(db.expenseDao().getAllExpenses().first().isEmpty())
        assertTrue(db.backupHistoryDao().getAllBackups().first().isEmpty())

        val withCoords = BookingEntity(
            id = "BK-2001",
            customerName = "Aarav Mehta",
            customerPhone = "+91 98111 22334",
            customerAddress = "Sector 15, Noida",
            journeyDate = "2026-12-09",
            pickupTime = "09:30 AM",
            pickupLocation = "Connaught Place, New Delhi",
            destination = "IGI Airport Terminal 3",
            vehicleId = "V1",
            driverId = "D1",
            journeyType = "One Way",
            distance = 19.4,
            totalCharge = 1800.0,
            advancePayment = 500.0,
            totalPaid = 500.0,
            remainingPayment = 1300.0,
            paymentStatus = "Partial",
            bookingStatus = "Confirmed",
            paymentMethod = "UPI",
            pickupLat = 28.6315,
            pickupLng = 77.2167,
            dropLat = 28.5562,
            dropLng = 77.1000,
            estimatedDurationMinutes = 38,
            locationSelectedAt = 1765270000000L
        )
        val withoutCoords = BookingEntity(
            id = "BK-2002",
            customerName = "Kavita Joshi",
            customerPhone = "+91 98222 33445",
            customerAddress = "Noida Sector 18",
            journeyDate = "2026-12-10",
            pickupTime = "11:00 AM",
            pickupLocation = "Noida Sector 18",
            destination = "Agra Cantt",
            vehicleId = "",
            driverId = "",
            journeyType = "Round Trip",
            distance = 210.0,
            totalCharge = 6500.0,
            advancePayment = 2000.0,
            totalPaid = 2000.0,
            remainingPayment = 4500.0,
            paymentStatus = "Partial",
            bookingStatus = "Confirmed",
            paymentMethod = "Cash"
        )
        db.bookingDao().insertBooking(withCoords)
        db.bookingDao().insertBooking(withoutCoords)

        val stored = db.bookingDao().getAllBookings().first()
        assertEquals(2, stored.size)
        val loadedCoords = stored.first { it.id == "BK-2001" }
        assertEquals(28.6315, loadedCoords.pickupLat ?: 0.0, 0.0001)
        assertEquals(38, loadedCoords.estimatedDurationMinutes)
        val loadedNoCoords = stored.first { it.id == "BK-2002" }
        assertNull(loadedNoCoords.pickupLat)
        assertNull(loadedNoCoords.dropLng)

        // Sync queue deduplication check
        db.syncQueueDao().upsertTask(SyncQueueEntity("EXCEL_2026-12-09", "DRIVE", "UPLOAD_EXCEL", "2026-12-09"))
        db.syncQueueDao().upsertTask(SyncQueueEntity("EXCEL_2026-12-09", "DRIVE", "UPLOAD_EXCEL", "2026-12-09", retryCount = 1))
        assertEquals(1, db.syncQueueDao().getAllPending().size)
        assertEquals(1, db.syncQueueDao().getAllPending().first().retryCount)
    }

    @Test
    fun `excel generator creates daily and multi-date xlsx workbooks with 16 columns`() {
        val loc = ExcelGenerator.resolveDailyLocation("2026-12-09")
        assertEquals("2026", loc.year)
        assertEquals("December", loc.monthName)
        assertEquals("09-12-2026.xlsx", loc.fileName)
        assertEquals("09-12-2026", loc.sheetName)

        val b1 = BookingEntity(
            id = "BK-3001",
            customerName = "Rohan Kulkarni",
            customerPhone = "+91 98000 11111",
            customerAddress = "Kothrud, Pune",
            journeyDate = "2026-12-09",
            pickupTime = "08:00 AM",
            pickupLocation = "Pune Station",
            destination = "Mumbai Airport",
            vehicleId = "V1",
            vehicleName = "Sedan",
            vehicleNumber = "MH12AB1234",
            driverId = "D1",
            driverName = "Mahesh",
            driverPhone = "+91 97000 22222",
            journeyType = "One Way",
            distance = 155.0,
            totalCharge = 4200.0,
            advancePayment = 1000.0,
            totalPaid = 1000.0,
            remainingPayment = 3200.0,
            paymentStatus = "Partial",
            bookingStatus = "Confirmed",
            paymentMethod = "Bank Transfer",
            notes = "Flight at 1 PM"
        )
        val b2 = b1.copy(id = "BK-3002", journeyDate = "2026-12-10", customerName = "Sonal Patel")

        val dailyFile = ExcelGenerator.generateDailyBookingsXlsx(context, "2026-12-09", listOf(b1))
        assertTrue(dailyFile.exists())
        val entries = readZipEntries(dailyFile)
        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"))

        val sheetXml = entries["xl/worksheets/sheet1.xml"]!!
        ExcelGenerator.BOOKING_COLUMNS.forEach { col ->
            assertTrue("Missing column $col", col in sheetXml)
        }
        assertTrue("BK-3001" in sheetXml)
        assertTrue("Rohan Kulkarni" in sheetXml)

        val multiFile = ExcelGenerator.generateMultiDateBookingsWorkbookXlsx(context, listOf(b1, b2))
        val multiEntries = readZipEntries(multiFile)
        val workbookXml = multiEntries["xl/workbook.xml"]!!
        assertTrue("All Bookings" in workbookXml)
        assertTrue("09-12-2026" in workbookXml)
        assertTrue("10-12-2026" in workbookXml)
    }

    @Test
    fun `drive api builds exact hierarchy and updates existing daily excel without duplicates`() = runTest {
        val foldersCreated = mutableListOf<String>()
        var existingFileIdOnDrive: String? = null
        var multipartCreates = 0
        var mediaPatches = 0

        GoogleWorkspaceService.http = mockHttpClient { req ->
            val url = req.url.toString()
            val bodyText = req.body?.let { body ->
                okio.Buffer().also { body.writeTo(it) }.readUtf8()
            }.orEmpty()

            when {
                req.method == "GET" && url.contains("/drive/v3/files") -> {
                    val q = req.url.queryParameter("q").orEmpty()
                    if (q.contains("09-12-2026.xlsx") && existingFileIdOnDrive != null) {
                        jsonResponse(200, """{"files":[{"id":"$existingFileIdOnDrive","name":"09-12-2026.xlsx"}]}""")
                    } else {
                        jsonResponse(200, """{"files":[]}""")
                    }
                }
                req.method == "POST" && url.contains("/drive/v3/files") && !url.contains("/upload/") -> {
                    val name = JSONObject(bodyText).getString("name")
                    foldersCreated += name
                    jsonResponse(200, """{"id":"folder_${foldersCreated.size}"}""")
                }
                req.method == "POST" && url.contains("/upload/drive/v3/files") -> {
                    multipartCreates++
                    existingFileIdOnDrive = "excel_file_99"
                    jsonResponse(200, """{"id":"excel_file_99"}""")
                }
                req.method == "PATCH" && url.contains("/upload/drive/v3/files/excel_file_99") -> {
                    mediaPatches++
                    jsonResponse(200, """{"id":"excel_file_99"}""")
                }
                else -> jsonResponse(404, "{}")
            }
        }

        val folderRes = GoogleWorkspaceService.ensureStandardFolderStructure(context, "tok_drive", "2026", "December")
        assertTrue(folderRes.isSuccess)
        assertTrue(foldersCreated.containsAll(listOf("MG TRAVELS", "Booking Records", "2026", "December", "Backup", "Daily Backup", "Weekly Backup", "Monthly Backup", "Reports", "Booking Receipts")))

        val segments = listOf("MG TRAVELS", "Booking Records", "2026", "December")
        val firstUpload = GoogleWorkspaceService.uploadOrUpdateDriveFile(context.let { _ -> "tok_drive" }, segments, "09-12-2026.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", byteArrayOf(1, 2, 3), true)
        val secondUpload = GoogleWorkspaceService.uploadOrUpdateDriveFile("tok_drive", segments, "09-12-2026.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", byteArrayOf(4, 5, 6), true)

        assertTrue(firstUpload.isSuccess)
        assertTrue(secondUpload.isSuccess)
        assertEquals(1, multipartCreates)
        assertEquals(1, mediaPatches)

        // Verify AES-256-GCM fallback roundtrip + SHA-256
        val sampleJson = """{"app":"MG TRAVELS","bookings":[{"id":"BK-1"}]}"""
        val encrypted = BackupCrypto.encryptAes256Gcm(sampleJson.toByteArray(Charsets.UTF_8))
        val decrypted = BackupCrypto.decryptAes256Gcm(encrypted).toString(Charsets.UTF_8)
        assertEquals(sampleJson, decrypted)
        assertEquals(FormatUtils.sha256(sampleJson), FormatUtils.sha256(decrypted))
    }

    @Test
    fun `gmail sends mime with xlsx attachment and prevents duplicate send on retry`() = runTest {
        var sendAttempts = 0
        var capturedRawMime = ""

        GoogleWorkspaceService.http = mockHttpClient { req ->
            val bodyText = req.body?.let { okio.Buffer().also { b -> it.writeTo(b) }.readUtf8() }.orEmpty()
            sendAttempts++
            val rawB64 = JSONObject(bodyText).getString("raw")
            capturedRawMime = String(Base64.decode(rawB64, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING), Charsets.UTF_8)
            jsonResponse(200, """{"id":"gmail_msg_1"}""")
        }

        val xlsx = ExcelGenerator.generateDailyBookingsXlsx(context, "2026-12-09", emptyList())
        val key = "send-key-unique-1"
        val r1 = GoogleWorkspaceService.sendGmailMessage("tok_gmail", "client@example.com", "MG Travels Sheet", "Attached sheet", xlsx, key)
        val r2 = GoogleWorkspaceService.sendGmailMessage("tok_gmail", "client@example.com", "MG Travels Sheet", "Attached sheet", xlsx, key)

        assertTrue(r1.isSuccess)
        assertTrue(r2.isSuccess)
        assertEquals(1, sendAttempts)
        assertTrue("To: client@example.com" in capturedRawMime)
        assertTrue("09-12-2026.xlsx" in capturedRawMime)
    }

    @Test
    fun `calendar creates updates with reminders prevents duplicates and handles cancellation`() = runTest {
        var postCount = 0
        var patchCount = 0
        var deleteCount = 0
        var lastPayload = ""

        GoogleWorkspaceService.http = mockHttpClient { req ->
            val url = req.url.toString()
            val bodyText = req.body?.let { okio.Buffer().also { b -> it.writeTo(b) }.readUtf8() }.orEmpty()
            when {
                req.method == "GET" && url.contains("/calendars/primary/events") -> {
                    if (postCount > 0) jsonResponse(200, """{"items":[{"id":"cal_evt_1"}]}""")
                    else jsonResponse(200, """{"items":[]}""")
                }
                req.method == "POST" && url.endsWith("/calendars/primary/events") -> {
                    postCount++
                    lastPayload = bodyText
                    jsonResponse(200, """{"id":"cal_evt_1"}""")
                }
                req.method == "PATCH" && url.contains("/calendars/primary/events/cal_evt_1") -> {
                    patchCount++
                    lastPayload = bodyText
                    jsonResponse(200, """{"id":"cal_evt_1"}""")
                }
                req.method == "DELETE" && url.contains("/calendars/primary/events/cal_evt_1") -> {
                    deleteCount++
                    jsonResponse(204, "")
                }
                else -> jsonResponse(404, "{}")
            }
        }

        val booking = BookingEntity(
            id = "BK-5001",
            customerName = "Meera Nair",
            customerPhone = "+91 98123 45678",
            customerAddress = "MG Road, Kochi",
            journeyDate = "2026-12-09",
            pickupTime = "10:00 AM",
            pickupLocation = "Kochi",
            destination = "Munnar",
            vehicleId = "V1",
            driverId = "D1",
            journeyType = "Round Trip",
            distance = 130.0,
            totalCharge = 4500.0,
            advancePayment = 1000.0,
            totalPaid = 1000.0,
            remainingPayment = 3500.0,
            paymentStatus = "Partial",
            bookingStatus = "Confirmed",
            paymentMethod = "UPI"
        )

        val createdId = GoogleWorkspaceService.upsertBookingCalendarEvent("tok_cal", booking, listOf(1440, 120)).getOrThrow()
        assertEquals("cal_evt_1", createdId)
        assertEquals(1, postCount)
        val createdJson = JSONObject(lastPayload)
        assertEquals("Asia/Kolkata", createdJson.getJSONObject("start").getString("timeZone"))
        assertEquals(1440, createdJson.getJSONObject("reminders").getJSONArray("overrides").getJSONObject(0).getInt("minutes"))
        assertEquals("BK-5001", createdJson.getJSONObject("extendedProperties").getJSONObject("private").getString("mgBookingId"))

        // Second sync even if booking.googleCalendarEventId was empty avoids duplicate via privateExtendedProperty
        GoogleWorkspaceService.upsertBookingCalendarEvent("tok_cal", booking, listOf(30)).getOrThrow()
        assertEquals(1, postCount)
        assertEquals(1, patchCount)

        // Cancel marks cancelled when deleteEvent = false
        GoogleWorkspaceService.cancelOrDeleteBookingCalendarEvent("tok_cal", booking.copy(googleCalendarEventId = createdId), deleteEvent = false, listOf(30)).getOrThrow()
        assertEquals(2, patchCount)
        assertTrue("[CANCELLED]" in lastPayload)

        // Cancel deletes when deleteEvent = true
        val afterDelete = GoogleWorkspaceService.cancelOrDeleteBookingCalendarEvent("tok_cal", booking.copy(googleCalendarEventId = createdId), deleteEvent = true, listOf(30)).getOrThrow()
        assertEquals("", afterDelete)
        assertEquals(1, deleteCount)
    }

    @Test
    fun `google api maps 401 auth expired and 429 quota cleanly`() = runTest {
        GoogleWorkspaceService.http = mockHttpClient { jsonResponse(401, """{"error":"invalid_token"}""") }
        val authRes = GoogleWorkspaceService.fetchDriveUserProfile("expired_tok")
        assertTrue(authRes.isFailure)
        val authErr = authRes.exceptionOrNull() as GoogleApiException
        assertEquals(GoogleApiErrorKind.AUTH_EXPIRED, authErr.errorKind)

        GoogleWorkspaceService.http = mockHttpClient { jsonResponse(429, """{"error":{"reason":"rateLimitExceeded"}}""") }
        val quotaRes = GoogleWorkspaceService.sendGmailMessage("tok", "a@b.com", "Sub", "Body")
        assertTrue(quotaRes.isFailure)
        val quotaErr = quotaRes.exceptionOrNull() as GoogleApiException
        assertEquals(GoogleApiErrorKind.QUOTA_EXCEEDED, quotaErr.errorKind)
    }

    @Test
    fun `nominatim geocoding and osrm routing parse results cache and handle errors`() = runTest {
        var nominatimHits = 0
        GeocodingAndRoutingService.http = mockHttpClient { req ->
            val url = req.url.toString()
            when {
                url.contains("/search") -> {
                    nominatimHits++
                    jsonResponse(200, """[{"lat":"28.6315","lon":"77.2167","name":"Connaught Place","display_name":"Connaught Place, New Delhi, Delhi, India"}]""")
                }
                url.contains("/reverse") -> {
                    jsonResponse(200, """{"display_name":"Indira Gandhi International Airport, New Delhi, India"}""")
                }
                url.contains("/route/v1/driving") -> {
                    jsonResponse(200, """{"code":"Ok","routes":[{"distance":19420.5,"duration":2250.0,"geometry":{"type":"LineString","coordinates":[[77.2167,28.6315],[77.1000,28.5562]]}}]}""")
                }
                else -> jsonResponse(404, "{}")
            }
        }

        val results = GeocodingAndRoutingService.searchAddress("Connaught Place").getOrThrow()
        assertEquals(1, results.size)
        assertEquals("Connaught Place", results.first().shortTitle)
        assertEquals(28.6315, results.first().lat, 0.0001)

        // Second search hits LRU cache without hitting network
        GeocodingAndRoutingService.searchAddress("connaught place").getOrThrow()
        assertEquals(1, nominatimHits)

        val rev = GeocodingAndRoutingService.reverseGeocode(28.5562, 77.1000).getOrThrow()
        assertTrue("Indira Gandhi" in rev)

        val route = GeocodingAndRoutingService.calculateRoute(28.6315, 77.2167, 28.5562, 77.1000).getOrThrow()
        assertEquals(19.4, route.distanceKm, 0.1)
        assertEquals(38, route.durationMinutes)
        assertEquals(2, route.polylinePoints.size)

        // Invalid coordinate rejection & OSRM error mapping
        assertTrue(GeocodingAndRoutingService.reverseGeocode(0.0, 0.0).isFailure)
        assertTrue(GeocodingAndRoutingService.calculateRoute(95.0, 77.0, 28.5, 77.1).isFailure)
        assertTrue(MapServiceConfig.buildOsmStyleJson().contains("tile.openstreetmap.org"))
    }

    @Test
    fun `maps offline errors gps permission checks and external geo osm links work reliably`() = runTest {
        // Offline / UnknownHostException handling
        GeocodingAndRoutingService.http = mockHttpClient { throw UnknownHostException("offline") }
        val offlineErr = GeocodingAndRoutingService.searchAddress("Jaipur").exceptionOrNull()?.localizedMessage.orEmpty()
        assertTrue(offlineErr.contains("No internet connection", ignoreCase = true))

        // Timeout handling
        GeocodingAndRoutingService.http = mockHttpClient { throw SocketTimeoutException("timeout") }
        val timeoutErr = GeocodingAndRoutingService.reverseGeocode(26.9124, 75.7873).exceptionOrNull()?.localizedMessage.orEmpty()
        assertTrue(timeoutErr.contains("timed out", ignoreCase = true))

        // HTTP 429 rate-limit handling
        GeocodingAndRoutingService.http = mockHttpClient { jsonResponse(429, "{}") }
        val rateErr = GeocodingAndRoutingService.calculateRoute(28.6139, 77.2090, 26.9124, 75.7873).exceptionOrNull()?.localizedMessage.orEmpty()
        assertTrue(rateErr.contains("rate limit", ignoreCase = true))

        // GPS checks without granted permission -> PermissionDenied
        assertFalse(GpsLocationHelper.hasLocationPermission(context))
        assertEquals(GpsFetchResult.PermissionDenied, GpsLocationHelper.fetchCurrentLocation(context))

        // External navigation uses standard geo: URI and OpenStreetMap directions (zero Google Maps URLs)
        val geoUri = IntentHelper.buildGeoNavigationUri("India Gate, New Delhi", 28.6129, 77.2295).toString()
        assertTrue(geoUri.startsWith("geo:28.6129,77.2295"))
        assertFalse(geoUri.contains("google"))

        val osmRouteUrl = IntentHelper.buildOsmDirectionsUrl(
            pickup = "CP",
            destination = "IGI Airport",
            pickupLat = 28.6315,
            pickupLng = 77.2167,
            dropLat = 28.5562,
            dropLng = 77.1000
        )
        assertTrue(osmRouteUrl.startsWith("https://www.openstreetmap.org/directions?"))
        assertTrue(osmRouteUrl.contains("fossgis_osrm_car"))
    }

    @Test
    fun `google auth diagnostics classifies every failure category distinctly and validates web client id`() {
        // Web Client ID validation
        assertNull(GoogleAuthDiagnostics.validateWebClientId(null))
        assertNull(GoogleAuthDiagnostics.validateWebClientId(""))
        assertNull(GoogleAuthDiagnostics.validateWebClientId("YOUR_WEB_CLIENT_ID.apps.googleusercontent.com"))
        assertNull(GoogleAuthDiagnostics.validateWebClientId("12345-not-google"))
        assertEquals(
            "336649656228-e6nrjrqtic22tak79etd88hiqordm1ld.apps.googleusercontent.com",
            GoogleAuthDiagnostics.validateWebClientId(" 336649656228-e6nrjrqtic22tak79etd88hiqordm1ld.apps.googleusercontent.com ")
        )

        // ApiException status code classifications
        assertEquals(
            GoogleAuthErrorCategory.USER_CANCELLED,
            GoogleAuthDiagnostics.classifyApiException("Test", ApiException(Status(CommonStatusCodes.CANCELED))).category
        )
        assertEquals(
            GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR,
            GoogleAuthDiagnostics.classifyApiException("Test", ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))).category
        )
        assertEquals(
            GoogleAuthErrorCategory.INVALID_OAUTH_CLIENT,
            GoogleAuthDiagnostics.classifyApiException("Test", ApiException(Status(GoogleSignInStatusCodes.SIGN_IN_FAILED))).category
        )
        assertEquals(
            GoogleAuthErrorCategory.NETWORK_ERROR,
            GoogleAuthDiagnostics.classifyApiException("Test", ApiException(Status(CommonStatusCodes.NETWORK_ERROR))).category
        )
        assertEquals(
            GoogleAuthErrorCategory.PLAY_SERVICES_MISSING,
            GoogleAuthDiagnostics.classifyApiException("Test", ApiException(Status(CommonStatusCodes.SERVICE_VERSION_UPDATE_REQUIRED))).category
        )
        assertEquals(
            GoogleAuthErrorCategory.PERMISSION_OR_AUTH_ERROR,
            GoogleAuthDiagnostics.classifyApiException("Test", ApiException(Status(CommonStatusCodes.SIGN_IN_REQUIRED))).category
        )

        // CredentialManager exception classifications (never collapses developer errors into cancellation)
        assertEquals(
            GoogleAuthErrorCategory.USER_CANCELLED,
            GoogleAuthDiagnostics.classifyCredentialException("Test", GetCredentialCancellationException("User pressed back")).category
        )
        assertEquals(
            GoogleAuthErrorCategory.CREDENTIAL_MANAGER_FAILURE,
            GoogleAuthDiagnostics.classifyCredentialException("Test", NoCredentialException("No account")).category
        )
        assertEquals(
            GoogleAuthErrorCategory.PLAY_SERVICES_MISSING,
            GoogleAuthDiagnostics.classifyCredentialException("Test", GetCredentialUnsupportedException("Unsupported")).category
        )
        assertEquals(
            GoogleAuthErrorCategory.DEVELOPER_CONFIG_ERROR,
            GoogleAuthDiagnostics.classifyCredentialException(
                "Test",
                GetCredentialCustomException("androidx.credentials.TYPE_CUSTOM", "Developer error 10: SHA mismatch")
            ).category
        )
        assertEquals(
            GoogleAuthErrorCategory.INVALID_OAUTH_CLIENT,
            GoogleAuthDiagnostics.classifyThrowable("Test", GoogleIdTokenParsingException(IllegalArgumentException("malformed"))).category
        )
    }

    @Test
    fun `google workspace prefs keeps drive gmail and calendar independent and resolves userinfo`() = runTest {
        GoogleWorkspacePrefs.clearAllTokens(context)
        assertFalse(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.DRIVE))
        assertFalse(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.GMAIL))
        assertFalse(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.CALENDAR))

        // Connect Gmail only: Drive and Calendar stay disconnected & disabled
        GoogleWorkspacePrefs.saveToken(context, GoogleServiceType.GMAIL, "tok_gmail_only")
        GoogleWorkspacePrefs.setServiceEnabled(context, GoogleServiceType.GMAIL, true)

        assertFalse(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.DRIVE))
        assertTrue(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.GMAIL))
        assertFalse(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.CALENDAR))

        GoogleWorkspaceService.http = mockHttpClient {
            jsonResponse(200, """{"email":"owner.mg@gmail.com","email_verified":true}""")
        }
        val emailRes = GoogleWorkspaceService.fetchGoogleUserEmail("tok_gmail_only")
        assertEquals("owner.mg@gmail.com", emailRes.getOrThrow())

        GoogleWorkspacePrefs.clearAllTokens(context)
        assertNull(GoogleWorkspacePrefs.getToken(context, GoogleServiceType.GMAIL))
        assertFalse(GoogleWorkspacePrefs.isServiceEnabled(context, GoogleServiceType.GMAIL))
        assertEquals("", GoogleWorkspacePrefs.getConnectedEmail(context))
    }

    private fun mockHttpClient(handler: (okhttp3.Request) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()

    private fun jsonResponse(code: Int, body: String): Response =
        Response.Builder()
            .request(okhttp3.Request.Builder().url("https://mock.local/").build())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code in 200..299) "OK" else "Error")
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private fun readZipEntries(file: File): Map<String, String> {
        val map = mutableMapOf<String, String>()
        ZipInputStream(file.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                map[entry.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }
}
