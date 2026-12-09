package com.example.maps

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale

enum class MapPickerMode { PICKUP, DROP }

data class SelectedLocationResult(
    val address: String,
    val lat: Double,
    val lng: Double
)

@Composable
fun MapPickerDialog(
    mode: MapPickerMode,
    initialAddress: String,
    initialLat: Double?,
    initialLng: Double?,
    otherPoint: Pair<Double, Double>? = null,
    autoFetchGpsOnOpen: Boolean = false,
    onConfirm: (SelectedLocationResult) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val startLat = initialLat?.takeIf { GeocodingAndRoutingService.isValidLatLng(it, initialLng ?: 0.0) } ?: 28.6139
    val startLng = initialLng?.takeIf { GeocodingAndRoutingService.isValidLatLng(startLat, it) } ?: 77.2090
    val startZoom = if (initialLat != null && initialLng != null) 15.0 else 5.5

    var selectedLat by remember { mutableDoubleStateOf(startLat) }
    var selectedLng by remember { mutableDoubleStateOf(startLng) }
    var resolvedAddress by remember { mutableStateOf(initialAddress) }
    var searchQuery by remember { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<PlaceSuggestion>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var reverseLoading by remember { mutableStateOf(false) }
    var gpsLoading by remember { mutableStateOf(false) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var showGpsSettingsAction by remember { mutableStateOf(false) }
    var tileLoadError by remember { mutableStateOf(false) }
    var routePreview by remember { mutableStateOf<RouteCalculationResult?>(null) }
    var skipNextCameraReverse by remember { mutableStateOf(initialAddress.isNotBlank()) }
    var currentGpsPoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }

    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    val accentColor = if (mode == MapPickerMode.PICKUP) EmeraldGreen else CrimsonRed

    fun updateGpsDotOnMap(lat: Double, lng: Double) {
        mapLibreRef?.getStyle { style ->
            style.getSourceAs<GeoJsonSource>("gps-dot-src")
                ?.setGeoJson(Point.fromLngLat(lng, lat))
        }
    }

    fun moveCameraTo(lat: Double, lng: Double, zoom: Double = 15.5) {
        selectedLat = lat
        selectedLng = lng
        mapLibreRef?.animateCamera(
            CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), zoom),
            500
        )
    }

    fun triggerGpsFetch() {
        scope.launch {
            gpsLoading = true
            statusError = null
            showGpsSettingsAction = false
            when (val res = GpsLocationHelper.fetchCurrentLocation(context)) {
                is GpsFetchResult.Success -> {
                    currentGpsPoint = res.lat to res.lng
                    updateGpsDotOnMap(res.lat, res.lng)
                    skipNextCameraReverse = true
                    moveCameraTo(res.lat, res.lng, 16.0)
                    reverseLoading = true
                    val addrRes = GeocodingAndRoutingService.reverseGeocode(res.lat, res.lng)
                    reverseLoading = false
                    resolvedAddress = addrRes.getOrElse {
                        GeocodingAndRoutingService.formatCoordFallback(res.lat, res.lng)
                    }
                    if (addrRes.isFailure) {
                        statusError = addrRes.exceptionOrNull()?.localizedMessage
                    }
                }
                GpsFetchResult.PermissionDenied -> {
                    statusError = "Location permission denied. Grant location permission or search/pin manually."
                }
                GpsFetchResult.GpsDisabled -> {
                    statusError = "Device GPS / Location services are turned off."
                    showGpsSettingsAction = true
                }
                GpsFetchResult.Timeout -> {
                    statusError = "GPS location timed out. Move to an open area, retry, or pin manually."
                }
                is GpsFetchResult.Unavailable -> {
                    statusError = res.reason
                }
            }
            gpsLoading = false
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            triggerGpsFetch()
        } else {
            statusError = "Location permission denied. You can still search an address or drag the map pin."
        }
    }

    fun requestGpsOrLaunchPermission() {
        if (GpsLocationHelper.hasLocationPermission(context)) {
            triggerGpsFetch()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    LaunchedEffect(autoFetchGpsOnOpen) {
        if (autoFetchGpsOnOpen) {
            requestGpsOrLaunchPermission()
        }
    }

    // Debounced Nominatim address search
    LaunchedEffect(searchQuery) {
        val q = searchQuery.trim()
        if (q.length < 2) {
            suggestions = emptyList()
            searching = false
            return@LaunchedEffect
        }
        delay(550)
        searching = true
        statusError = null
        val res = GeocodingAndRoutingService.searchAddress(q)
        searching = false
        res.onSuccess { list ->
            suggestions = list
            if (list.isEmpty()) {
                statusError = "No matching places found. Try a broader area/PIN or pin manually on the map."
            }
        }.onFailure { err ->
            suggestions = emptyList()
            statusError = err.localizedMessage ?: "Address search unavailable"
        }
    }

    // Optional route preview if the opposite location (Pickup or Drop) is already chosen
    LaunchedEffect(selectedLat, selectedLng, otherPoint) {
        val other = otherPoint ?: return@LaunchedEffect
        if (!GeocodingAndRoutingService.isValidLatLng(other.first, other.second)) return@LaunchedEffect
        val (pLat, pLng, dLat, dLng) = if (mode == MapPickerMode.DROP) {
            listOf(other.first, other.second, selectedLat, selectedLng)
        } else {
            listOf(selectedLat, selectedLng, other.first, other.second)
        }
        val res = GeocodingAndRoutingService.calculateRoute(pLat, pLng, dLat, dLng)
        routePreview = res.getOrNull()
        mapLibreRef?.getStyle { style ->
            val src = style.getSourceAs<GeoJsonSource>("route-src")
            val pts = res.getOrNull()?.polylinePoints.orEmpty().map { Point.fromLngLat(it.second, it.first) }
            if (src != null) {
                if (pts.size >= 2) {
                    src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(pts)))
                } else {
                    src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(emptyList())))
                }
            }
        }
    }

    val mapView = remember {
        MapView(context).apply {
            onCreate(Bundle())
            addOnDidFailLoadingMapListener { tileLoadError = true }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause(); mapView.onStop(); mapView.onDestroy() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = CanvasLight
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // 1. Full-Screen MapLibre MapView
                AndroidView(
                    factory = {
                        mapView.apply {
                            getMapAsync { map ->
                                mapLibreRef = map
                                map.uiSettings.isAttributionEnabled = false
                                map.uiSettings.isLogoEnabled = false
                                map.cameraPosition = CameraPosition.Builder()
                                    .target(LatLng(startLat, startLng))
                                    .zoom(startZoom)
                                    .build()

                                map.setStyle(Style.Builder().fromJson(MapServiceConfig.buildOsmStyleJson())) { style ->
                                    val routeSource = GeoJsonSource("route-src")
                                    style.addSource(routeSource)
                                    style.addLayer(
                                        LineLayer("route-layer", "route-src").withProperties(
                                            lineColor("#1D63DC"),
                                            lineWidth(4.5f),
                                            lineCap(Property.LINE_CAP_ROUND),
                                            lineJoin(Property.LINE_JOIN_ROUND)
                                        )
                                    )
                                    if (otherPoint != null && GeocodingAndRoutingService.isValidLatLng(otherPoint.first, otherPoint.second)) {
                                        val otherSrc = GeoJsonSource(
                                            "other-src",
                                            Point.fromLngLat(otherPoint.second, otherPoint.first)
                                        )
                                        style.addSource(otherSrc)
                                        style.addLayer(
                                            CircleLayer("other-layer", "other-src").withProperties(
                                                circleColor(if (mode == MapPickerMode.DROP) "#16A34A" else "#DC2626"),
                                                circleRadius(8f),
                                                circleStrokeColor("#FFFFFF"),
                                                circleStrokeWidth(2.5f)
                                            )
                                        )
                                    }
                                    val gpsSrc = currentGpsPoint?.let { (gLat, gLng) ->
                                        GeoJsonSource("gps-dot-src", Point.fromLngLat(gLng, gLat))
                                    } ?: GeoJsonSource("gps-dot-src")
                                    style.addSource(gpsSrc)
                                    style.addLayer(
                                        CircleLayer("gps-dot-layer", "gps-dot-src").withProperties(
                                            circleColor("#2563EB"),
                                            circleRadius(7f),
                                            circleStrokeColor("#FFFFFF"),
                                            circleStrokeWidth(2.5f)
                                        )
                                    )
                                }

                                map.addOnCameraIdleListener {
                                    val target = map.cameraPosition.target ?: return@addOnCameraIdleListener
                                    if (!GeocodingAndRoutingService.isValidLatLng(target.latitude, target.longitude)) return@addOnCameraIdleListener
                                    selectedLat = target.latitude
                                    selectedLng = target.longitude

                                    if (skipNextCameraReverse) {
                                        skipNextCameraReverse = false
                                        return@addOnCameraIdleListener
                                    }

                                    scope.launch {
                                        reverseLoading = true
                                        val res = GeocodingAndRoutingService.reverseGeocode(target.latitude, target.longitude)
                                        reverseLoading = false
                                        res.onSuccess { addr ->
                                            resolvedAddress = addr
                                            statusError = null
                                        }.onFailure { err ->
                                            if (resolvedAddress.isBlank() || resolvedAddress.startsWith("Pin (")) {
                                                resolvedAddress = GeocodingAndRoutingService.formatCoordFallback(target.latitude, target.longitude)
                                            }
                                            statusError = err.localizedMessage
                                        }
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // 2. Center Selection Marker Pin (Green for Pickup, Red for Drop)
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = accentColor,
                        shadowElevation = 6.dp
                    ) {
                        Text(
                            text = if (mode == MapPickerMode.PICKUP) "PICKUP" else "DROP",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = if (mode == MapPickerMode.PICKUP) "Pickup Pin" else "Drop Pin",
                        tint = accentColor,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(28.dp))
                }

                // 3. Top Search Bar & Address Suggestions
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardSurface,
                        shadowElevation = 6.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                        ) {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Default.Close, contentDescription = "Close Map", tint = TextDark)
                            }
                            TextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        "Search city, area, landmark, PIN...",
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                singleLine = true,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("map_search_input")
                            )
                            if (searching) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                            } else if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    suggestions = emptyList()
                                }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear search", tint = TextMuted)
                                }
                            }
                        }
                    }

                    if (suggestions.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CardSurface,
                            shadowElevation = 8.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 220.dp)
                        ) {
                            LazyColumn {
                                items(suggestions) { item ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                skipNextCameraReverse = true
                                                resolvedAddress = item.displayName
                                                searchQuery = ""
                                                suggestions = emptyList()
                                                statusError = null
                                                moveCameraTo(item.lat, item.lng, 15.5)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Place, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column {
                                            Text(item.shortTitle, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextDark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(item.displayName, fontSize = 11.sp, color = TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    HorizontalDivider(color = CardBorder)
                                }
                            }
                        }
                    }

                    if (tileLoadError) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(color = AmberSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Map tiles unavailable offline — enter address manually below or connect to internet.",
                                color = AmberOrange,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // 4. Right Floating Zoom & GPS Controls
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallFloatingActionButton(
                        onClick = {
                            val currentZoom = mapLibreRef?.cameraPosition?.zoom ?: 14.0
                            mapLibreRef?.animateCamera(CameraUpdateFactory.zoomTo((currentZoom + 1.5).coerceAtMost(19.0)))
                        },
                        containerColor = CardSurface,
                        contentColor = TextDark
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Zoom In")
                    }
                    SmallFloatingActionButton(
                        onClick = {
                            val currentZoom = mapLibreRef?.cameraPosition?.zoom ?: 14.0
                            mapLibreRef?.animateCamera(CameraUpdateFactory.zoomTo((currentZoom - 1.5).coerceAtLeast(3.0)))
                        },
                        containerColor = CardSurface,
                        contentColor = TextDark
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Zoom Out")
                    }
                    FloatingActionButton(
                        onClick = { requestGpsOrLaunchPermission() },
                        containerColor = BrandBlue,
                        contentColor = Color.White,
                        modifier = Modifier
                            .size(48.dp)
                            .shadow(4.dp, CircleShape)
                            .testTag("map_gps_button")
                    ) {
                        if (gpsLoading) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.MyLocation, contentDescription = "Use Current GPS Location")
                        }
                    }
                }

                // 5. Bottom Address Confirmation Panel
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    color = CardSurface,
                    shadowElevation = 12.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Surface(color = accentColor.copy(alpha = 0.14f), shape = RoundedCornerShape(50)) {
                                    Text(
                                        text = if (mode == MapPickerMode.PICKUP) "Pickup Location" else "Drop Location",
                                        color = accentColor,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = String.format(Locale.US, "%.5f, %.5f", selectedLat, selectedLng),
                                    fontSize = 11.sp,
                                    color = TextMuted
                                )
                            }
                            Text(
                                text = "© OpenStreetMap contributors",
                                fontSize = 10.sp,
                                color = BrandBlue,
                                modifier = Modifier
                                    .clickable {
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))
                                            )
                                        }
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                                    .testTag("osm_attribution_text")
                            )
                        }

                        if (routePreview != null) {
                            Surface(color = CobaltSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Route, contentDescription = null, tint = BrandBlue, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Road Route: ${routePreview!!.distanceKm} km • ~${routePreview!!.durationMinutes} min",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = BrandBlue
                                    )
                                }
                            }
                        }

                        if (statusError != null) {
                            Surface(color = AmberSoft, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(statusError!!, color = AmberOrange, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                    if (showGpsSettingsAction) {
                                        TextButton(onClick = { GpsLocationHelper.openLocationSettings(context) }) {
                                            Text("GPS Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        TextButton(onClick = { requestGpsOrLaunchPermission() }) {
                                            Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = resolvedAddress,
                            onValueChange = { resolvedAddress = it },
                            label = {
                                Text(if (reverseLoading) "Resolving address..." else "Selected Address")
                            },
                            trailingIcon = {
                                if (reverseLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                            },
                            maxLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("map_selected_address_input"),
                            shape = RoundedCornerShape(12.dp)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CardBorder)
                            ) {
                                Text("Cancel", color = TextDark)
                            }
                            Button(
                                onClick = {
                                    val finalAddr = resolvedAddress.trim().ifBlank {
                                        GeocodingAndRoutingService.formatCoordFallback(selectedLat, selectedLng)
                                    }
                                    onConfirm(SelectedLocationResult(finalAddr, selectedLat, selectedLng))
                                },
                                modifier = Modifier
                                    .weight(1.8f)
                                    .height(48.dp)
                                    .testTag("map_confirm_location_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = accentColor)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (mode == MapPickerMode.PICKUP) "Confirm Pickup Location" else "Confirm Drop Location",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
