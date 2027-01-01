package com.neondrive.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

@Composable
fun RadarMap(
    lat: Double?,
    lon: Double?,
    bearing: Float?,
    speedKmh: Int?,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val map = remember {
        Configuration.getInstance().load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = ctx.packageName
        runCatching {
            Configuration.getInstance().osmdroidBasePath = ctx.cacheDir
            Configuration.getInstance().osmdroidTileCache = java.io.File(ctx.cacheDir, "osmdroid_tiles")
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(16.0)
            setBuiltInZoomControls(false)
            isTilesScaledToDpi = true
        }
    }
    val marker = remember {
        Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            title = "Я"
            icon = directionIcon(ctx, 0f)
            isFlat = true
            setInfoWindow(null)
        }
    }

    DisposableEffect(lifecycle, map) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            map.onDetach()
        }
    }

    LaunchedEffect(lat, lon, bearing, speedKmh) {
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) return@LaunchedEffect
        val point = GeoPoint(lat, lon)
        if (map.overlays.none { it === marker }) map.overlays.add(marker)
        marker.position = point
        marker.icon = directionIcon(ctx, bearing ?: 0f)
        marker.rotation = 0f
        val speed = speedKmh ?: 0
        val targetZoom = when {
            speed > 100 -> 15.0
            speed > 60 -> 16.0
            else -> 17.0
        }
        if (kotlin.math.abs(map.zoomLevelDouble - targetZoom) > 0.6) {
            map.controller.setZoom(targetZoom)
        }
        map.controller.animateTo(point)
        map.invalidate()
    }

    AndroidView(factory = { map }, modifier = modifier)
}

private var cachedBearing: Float = Float.NaN
private var cachedIcon: android.graphics.drawable.Drawable? = null

private fun directionIcon(ctx: Context, bearing: Float): android.graphics.drawable.Drawable {
    val b = ((bearing % 360f) + 360f) % 360f
    val rounded = (kotlin.math.round(b / 10f) * 10f) % 360f
    if (cachedIcon != null && kotlin.math.abs(rounded - cachedBearing) < 1f) return cachedIcon!!
    val size = (ctx.resources.displayMetrics.density * 44).toInt().coerceAtLeast(48)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = size / 2f
    val cy = size / 2f
    // outer glow
    p.style = Paint.Style.FILL
    p.color = 0x5537D7FF.toInt()
    c.drawCircle(cx, cy, size * 0.42f, p)
    // direction arrow
    c.save()
    c.rotate(rounded, cx, cy)
    val path = Path()
    path.moveTo(cx, cy - size * 0.42f)
    path.lineTo(cx + size * 0.22f, cy + size * 0.24f)
    path.lineTo(cx, cy + size * 0.10f)
    path.lineTo(cx - size * 0.22f, cy + size * 0.24f)
    path.close()
    p.color = 0xFF37D7FF.toInt()
    c.drawPath(path, p)
    p.style = Paint.Style.STROKE
    p.strokeWidth = size * 0.035f
    p.color = 0xFFFFFFFF.toInt()
    c.drawPath(path, p)
    c.restore()
    // center dot
    p.style = Paint.Style.FILL
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(cx, cy, size * 0.06f, p)
    val d = android.graphics.drawable.BitmapDrawable(ctx.resources, bmp)
    cachedBearing = rounded
    cachedIcon = d
    return d
}
