package com.example.maps

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

sealed class GpsFetchResult {
    data class Success(val lat: Double, val lng: Double, val accuracyMeters: Float) : GpsFetchResult()
    data object PermissionDenied : GpsFetchResult()
    data object GpsDisabled : GpsFetchResult()
    data object Timeout : GpsFetchResult()
    data class Unavailable(val reason: String) : GpsFetchResult()
}

object GpsLocationHelper {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun isLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
        return runCatching { LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(false)
    }

    fun openLocationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(context: Context, timeoutMs: Long = 12_000L): GpsFetchResult {
        if (!hasLocationPermission(context)) {
            return GpsFetchResult.PermissionDenied
        }
        if (!isLocationEnabled(context)) {
            return GpsFetchResult.GpsDisabled
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(context)
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val priority = if (hasFine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY

        val cts = CancellationTokenSource()
        val current = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Location?> { cont ->
                cont.invokeOnCancellation { cts.cancel() }
                fusedClient.getCurrentLocation(priority, cts.token)
                    .addOnSuccessListener { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume(null)
                    }
            }
        }

        if (current != null && GeocodingAndRoutingService.isValidLatLng(current.latitude, current.longitude)) {
            return GpsFetchResult.Success(current.latitude, current.longitude, current.accuracy)
        }

        // Fallback to cached lastLocation if fresh GPS fix timed out indoors
        val last = withTimeoutOrNull(3_000L) {
            suspendCancellableCoroutine<Location?> { cont ->
                fusedClient.lastLocation
                    .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        }

        return if (last != null && GeocodingAndRoutingService.isValidLatLng(last.latitude, last.longitude)) {
            GpsFetchResult.Success(last.latitude, last.longitude, last.accuracy)
        } else if (current == null) {
            GpsFetchResult.Timeout
        } else {
            GpsFetchResult.Unavailable("Unable to determine valid device coordinates.")
        }
    }
}
