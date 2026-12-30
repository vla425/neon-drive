package com.neondrive.player

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

class SpeedTracker(private val context: Context) : LocationListener {
    private val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var started = false

    @Volatile private var kmh = 0
    @Volatile private var lastFix = 0L

    @SuppressLint("MissingPermission")
    fun start() {
        if (started) return
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        runCatching {
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        SpeedCams.load(context)
            started = true
        }
    }

    fun stop() {
        if (!started) return
        runCatching { manager.removeUpdates(this) }
        started = false
    }

    fun current(): Int? =
        if (lastFix == 0L || SystemClock.elapsedRealtime() - lastFix > 6000L) null else kmh

    override fun onLocationChanged(location: Location) {
        val ms = if (location.hasSpeed()) location.speed else 0f
        kmh = if (ms < 0.8f) 0 else (ms * 3.6f).roundToInt()
        lastFix = SystemClock.elapsedRealtime()
        SpeedLimitOsm.onLocation(
            context, location.latitude, location.longitude,
            if (location.hasBearing() && ms > 1.0f) location.bearing else null
        )
        SpeedCams.onLocation(location.latitude, location.longitude)
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
}
