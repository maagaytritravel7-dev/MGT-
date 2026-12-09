package com.example.maps

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class PlaceSuggestion(
    val displayName: String,
    val shortTitle: String,
    val lat: Double,
    val lng: Double
)

data class RouteCalculationResult(
    val distanceKm: Double,
    val durationMinutes: Int,
    val polylinePoints: List<Pair<Double, Double>>
)

object MapServiceConfig {
    var nominatimBaseUrl: String = "https://nominatim.openstreetmap.org"
    var osrmBaseUrl: String = "https://router.project-osrm.org"
    var osmTileUrlTemplate: String = "https://tile.openstreetmap.org/{z}/{x}/{y}.png"
    var userAgent: String = "MGTravelsAndroid/1.0"

    fun buildOsmStyleJson(): String = """
        {
          "version": 8,
          "name": "MG Travels OSM",
          "sources": {
            "osm-tiles": {
              "type": "raster",
              "tiles": ["$osmTileUrlTemplate"],
              "tileSize": 256,
              "maxzoom": 19,
              "attribution": "© OpenStreetMap contributors"
            }
          },
          "layers": [
            {
              "id": "osm-layer",
              "type": "raster",
              "source": "osm-tiles",
              "minzoom": 0,
              "maxzoom": 19
            }
          ]
        }
    """.trimIndent()
}

object GeocodingAndRoutingService {
    internal var http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // In-memory LRU caches to minimize public Nominatim/OSRM usage
    private val searchCache = object : LinkedHashMap<String, List<PlaceSuggestion>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<PlaceSuggestion>>?): Boolean = size > 50
    }
    private val reverseCache = object : LinkedHashMap<String, String>(96, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 80
    }
    private val routeCache = object : LinkedHashMap<String, RouteCalculationResult>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RouteCalculationResult>?): Boolean = size > 40
    }

    private val nominatimRateMutex = Mutex()
    private var lastNominatimCallMs: Long = 0L

    fun clearCachesForTesting() {
        synchronized(searchCache) { searchCache.clear() }
        synchronized(reverseCache) { reverseCache.clear() }
        synchronized(routeCache) { routeCache.clear() }
    }

    suspend fun searchAddress(query: String): Result<List<PlaceSuggestion>> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.length < 2) return@withContext Result.success(emptyList())

        val cacheKey = clean.lowercase(Locale.US)
        synchronized(searchCache) {
            searchCache[cacheKey]?.let { return@withContext Result.success(it) }
        }

        runCatching {
            enforceNominatimRateLimit()
            val encoded = URLEncoder.encode(clean, "UTF-8")
            val url = "${MapServiceConfig.nominatimBaseUrl}/search?q=$encoded&format=jsonv2&addressdetails=1&countrycodes=in&limit=6"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", MapServiceConfig.userAgent)
                .addHeader("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw mapNetworkError("Address search unavailable (${resp.code})", resp.code)
                }
                val arr = JSONArray(resp.body?.string().orEmpty())
                val results = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                        val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                        val display = obj.optString("display_name")
                        val shortName = obj.optString("name").ifBlank {
                            display.split(",").take(2).joinToString(", ")
                        }
                        if (isValidLatLng(lat, lon)) {
                            add(PlaceSuggestion(displayName = display, shortTitle = shortName, lat = lat, lng = lon))
                        }
                    }
                }
                synchronized(searchCache) { searchCache[cacheKey] = results }
                results
            }
        }.recoverCatching { throw mapThrowable(it, "Address search failed") }
    }

    suspend fun reverseGeocode(lat: Double, lng: Double): Result<String> = withContext(Dispatchers.IO) {
        if (!isValidLatLng(lat, lng)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid coordinates ($lat, $lng)"))
        }
        val key = String.format(Locale.US, "%.4f,%.4f", lat, lng)
        synchronized(reverseCache) {
            reverseCache[key]?.let { return@withContext Result.success(it) }
        }

        runCatching {
            enforceNominatimRateLimit()
            val url = "${MapServiceConfig.nominatimBaseUrl}/reverse?lat=$lat&lon=$lng&format=jsonv2&addressdetails=1"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", MapServiceConfig.userAgent)
                .addHeader("Accept-Language", "en-IN,en;q=0.9,hi;q=0.8")
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw mapNetworkError("Geocoding service unavailable (${resp.code})", resp.code)
                }
                val obj = JSONObject(resp.body?.string().orEmpty())
                val display = obj.optString("display_name")
                val resolved = if (display.isNotBlank()) display else formatCoordFallback(lat, lng)
                synchronized(reverseCache) { reverseCache[key] = resolved }
                resolved
            }
        }.recoverCatching { throw mapThrowable(it, "Could not resolve address") }
    }

    suspend fun calculateRoute(
        pickupLat: Double,
        pickupLng: Double,
        dropLat: Double,
        dropLng: Double
    ): Result<RouteCalculationResult> = withContext(Dispatchers.IO) {
        if (!isValidLatLng(pickupLat, pickupLng) || !isValidLatLng(dropLat, dropLng)) {
            return@withContext Result.failure(IllegalArgumentException("Invalid pickup or drop coordinates"))
        }

        val key = String.format(Locale.US, "%.4f,%.4f->%.4f,%.4f", pickupLat, pickupLng, dropLat, dropLng)
        synchronized(routeCache) {
            routeCache[key]?.let { return@withContext Result.success(it) }
        }

        runCatching {
            val url = "${MapServiceConfig.osrmBaseUrl}/route/v1/driving/$pickupLng,$pickupLat;$dropLng,$dropLat?overview=full&geometries=geojson"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", MapServiceConfig.userAgent)
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw mapNetworkError("Routing server unavailable (${resp.code})", resp.code)
                }
                val json = JSONObject(resp.body?.string().orEmpty())
                if (json.optString("code") != "Ok") {
                    throw IllegalStateException("No drivable road route found (${json.optString("code")})")
                }
                val routes = json.optJSONArray("routes")
                    ?: throw IllegalStateException("Routing response missing routes")
                if (routes.length() == 0) {
                    throw IllegalStateException("No road route returned")
                }
                val route = routes.getJSONObject(0)
                val distKm = kotlin.math.round((route.optDouble("distance", 0.0) / 1000.0) * 10.0) / 10.0
                val durationMin = kotlin.math.ceil(route.optDouble("duration", 0.0) / 60.0).toInt().coerceAtLeast(1)

                val coords = route.optJSONObject("geometry")?.optJSONArray("coordinates")
                val points = buildList {
                    if (coords != null) {
                        for (i in 0 until coords.length()) {
                            val pt = coords.getJSONArray(i)
                            val lon = pt.optDouble(0)
                            val lat = pt.optDouble(1)
                            if (isValidLatLng(lat, lon)) add(lat to lon)
                        }
                    }
                }
                val res = RouteCalculationResult(
                    distanceKm = distKm,
                    durationMinutes = durationMin,
                    polylinePoints = points
                )
                synchronized(routeCache) { routeCache[key] = res }
                res
            }
        }.recoverCatching { throw mapThrowable(it, "Road route calculation unavailable") }
    }

    fun isValidLatLng(lat: Double, lng: Double): Boolean =
        lat in -90.0..90.0 && lng in -180.0..180.0 && !(lat == 0.0 && lng == 0.0)

    fun formatCoordFallback(lat: Double, lng: Double): String =
        String.format(Locale.US, "Pin (%.5f, %.5f)", lat, lng)

    private suspend fun enforceNominatimRateLimit() {
        nominatimRateMutex.withLock {
            val elapsed = System.currentTimeMillis() - lastNominatimCallMs
            if (elapsed < 1050L && lastNominatimCallMs > 0L) {
                kotlinx.coroutines.delay(1050L - elapsed)
            }
            lastNominatimCallMs = System.currentTimeMillis()
        }
    }

    private fun mapNetworkError(defaultMsg: String, code: Int): Exception =
        if (code == 429) IllegalStateException("Map lookup rate limit reached. Please wait a second and retry.")
        else IllegalStateException(defaultMsg)

    private fun mapThrowable(t: Throwable, fallback: String): Exception = when (t) {
        is UnknownHostException, is ConnectException ->
            IllegalStateException("No internet connection. Enter address manually or retry online.")
        is SocketTimeoutException, is InterruptedIOException ->
            IllegalStateException("Map server timed out. Please retry.")
        is Exception -> t
        else -> IllegalStateException(fallback)
    }
}
