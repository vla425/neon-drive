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
import kotlinx.coroutines.flow.MutableStateFlow
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.cachemanager.CacheManager
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

object OfflineMapState {
    val downloading = MutableStateFlow(false)
    val status = MutableStateFlow<String?>(null)
    val progress = MutableStateFlow<Int?>(null)
    @Volatile var lastMap: MapView? = null

    data class Region(val name: String, val north: Double, val east: Double, val south: Double, val west: Double,
        val zoomMin: Int = 10, val zoomMax: Int = 15)

    val regions = listOf(
        Region("ХМАО — весь округ (обзор)", 66.5, 86.0, 58.5, 59.5, 6, 8),
        Region("ХМАО (Сургут)", 61.4, 73.8, 61.1, 73.0, 9, 14),
        Region("ХМАО (Нефтеюганск)", 61.2, 73.0, 60.9, 72.4, 9, 14),
        Region("ХМАО (Сургут/Нефтеюганск)", 61.6, 74.0, 60.9, 72.5, 8, 11),
        Region("ХМАО (Ханты-Мансийск)", 61.2, 69.5, 60.8, 68.8, 9, 13),
        Region("ХМАО (Нижневартовск)", 61.1, 77.2, 60.7, 76.2, 9, 13),
        Region("ЯНАО (Новый Уренгой)", 66.2, 77.2, 65.2, 76.2, 8, 12),
        Region("Тюменская обл. (обзор)", 58.5, 70.0, 55.5, 64.0, 6, 9),
        Region("Тюменская обл. (Тюмень)", 57.3, 65.9, 56.9, 65.2, 9, 13),
        Region("Свердловская (обзор)", 58.5, 64.0, 56.0, 57.5, 6, 9),
        Region("Свердловская (Екатеринбург)", 57.0, 60.9, 56.6, 60.3, 9, 13),
        Region("Москва и МО", 56.1, 38.5, 55.2, 37.0, 8, 13),
        Region("СПб и Ленобласть", 60.2, 30.8, 59.7, 29.8, 8, 13),
        Region("Россия (обзор, зум 4–6)", 72.0, 170.0, 41.0, 19.0, 4, 6)
    )

    fun downloadAround(lat: Double, lon: Double, radiusKm: Double = 20.0) {
        val dLat = radiusKm / 111.0
        val dLon = radiusKm / (111.0 * kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.2))
        downloadBox(BoundingBox(lat + dLat, lon + dLon, lat - dLat, lon - dLon), "радиус ${radiusKm.toInt()} км", 10, 16)
    }

    fun downloadRegion(region: Region) {
        downloadBox(BoundingBox(region.north, region.east, region.south, region.west), region.name, region.zoomMin, region.zoomMax)
    }

    private fun estimateTiles(box: BoundingBox, zoomMin: Int, zoomMax: Int): Long {
        var total = 0L
        for (z in zoomMin..zoomMax) {
            val n = Math.pow(2.0, z.toDouble())
            val x1 = ((box.lonWest + 180.0) / 360.0 * n).toInt()
            val x2 = ((box.lonEast + 180.0) / 360.0 * n).toInt()
            val latRadN = Math.toRadians(box.latNorth.coerceIn(-85.0, 85.0))
            val latRadS = Math.toRadians(box.latSouth.coerceIn(-85.0, 85.0))
            val y1 = ((1.0 - Math.log(Math.tan(latRadN) + 1.0 / Math.cos(latRadN)) / Math.PI) / 2.0 * n).toInt()
            val y2 = ((1.0 - Math.log(Math.tan(latRadS) + 1.0 / Math.cos(latRadS)) / Math.PI) / 2.0 * n).toInt()
            val tilesX = (kotlin.math.abs(x2 - x1) + 1).toLong()
            val tilesY = (kotlin.math.abs(y2 - y1) + 1).toLong()
            total += tilesX * tilesY
            if (total > 50000) return total
        }
        return total
    }

    private fun downloadBox(box: BoundingBox, label: String, zoomMin: Int, zoomMax: Int) {
        val map = lastMap ?: run {
            status.value = "Карта ещё не открыта"
            return
        }
        if (!downloading.compareAndSet(false, true)) return
        status.value = "Подготовка загрузки…"
        progress.value = 0
        val ctx = map.context.applicationContext
        Thread {
            try {
                val base = java.io.File(ctx.cacheDir, "osmdroid_tiles/Mapnik")
                base.mkdirs()
                val tileCount = runCatching { estimateTiles(box, zoomMin, zoomMax) }.getOrDefault(Long.MAX_VALUE)
                if (tileCount > 12000L) {
                    downloading.value = false
                    progress.value = null
                    status.value = "Слишком большой регион ($tileCount тайлов). Выберите меньший район."
                    return@Thread
                }
                var done = 0L
                val total = tileCount.coerceAtLeast(1L)
                for (z in zoomMin..zoomMax) {
                    val n = Math.pow(2.0, z.toDouble())
                    val x1 = ((box.lonWest + 180.0) / 360.0 * n).toInt().coerceIn(0, (n.toInt() - 1).coerceAtLeast(0))
                    val x2 = ((box.lonEast + 180.0) / 360.0 * n).toInt().coerceIn(0, (n.toInt() - 1).coerceAtLeast(0))
                    val latRadN = Math.toRadians(box.latNorth.coerceIn(-85.0, 85.0))
                    val latRadS = Math.toRadians(box.latSouth.coerceIn(-85.0, 85.0))
                    val y1 = ((1.0 - Math.log(Math.tan(latRadN) + 1.0 / Math.cos(latRadN)) / Math.PI) / 2.0 * n).toInt().coerceIn(0, (n.toInt() - 1).coerceAtLeast(0))
                    val y2 = ((1.0 - Math.log(Math.tan(latRadS) + 1.0 / Math.cos(latRadS)) / Math.PI) / 2.0 * n).toInt().coerceIn(0, (n.toInt() - 1).coerceAtLeast(0))
                    val xa = minOf(x1, x2); val xb = maxOf(x1, x2)
                    val ya = minOf(y1, y2); val yb = maxOf(y1, y2)
                    for (x in xa..xb) {
                        for (y in ya..yb) {
                            if (!downloading.value) return@Thread
                            val f = java.io.File(base, "$z/$x/$y.tile")
                            if (!f.exists() || f.length() == 0L) {
                                runCatching {
                                    f.parentFile?.mkdirs()
                                    val conn = (java.net.URL("https://tile.openstreetmap.org/$z/$x/$y.png").openConnection() as java.net.HttpURLConnection).apply {
                                        connectTimeout = 10000
                                        readTimeout = 15000
                                        setRequestProperty("User-Agent", "NeonDrive/15.20 (Android)")
                                    }
                                    if (conn.responseCode in 200..299) {
                                        conn.inputStream.use { inp -> f.outputStream().use { out -> inp.copyTo(out) } }
                                    }
                                    conn.disconnect()
                                }
                            }
                            done++
                            if (done % 10L == 0L || done == total) {
                                val pct = ((done * 100L) / total).toInt().coerceIn(0, 100)
                                progress.value = pct
                                status.value = "Карта: $pct% (зум $z/$zoomMax, $done/$total)"
                            }
                        }
                    }
                }
                downloading.value = false
                progress.value = 100
                status.value = "Офлайн-карта загружена ($label)"
            } catch (e: Throwable) {
                downloading.value = false
                progress.value = null
                status.value = "Ошибка карты: ${e.message ?: e.javaClass.simpleName}"
            }
        }.start()
    }
}

@Composable
fun RadarMap(
    lat: Double?,
    lon: Double?,
    bearing: Float?,
    speedKmh: Int?,
    routePoints: List<Pair<Double, Double>> = emptyList(),
    destination: Pair<Double, Double>? = null,
    onLongPress: ((Double, Double) -> Unit)? = null,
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
    val destMarker = remember {
        Marker(map).apply {
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            title = "Цель"
            setInfoWindow(null)
        }
    }
    val routeLine = remember {
        Polyline(map).apply {
            outlinePaint.color = 0xFF37D7FF.toInt()
            outlinePaint.strokeWidth = 10f
            outlinePaint.isAntiAlias = true
        }
    }
    val onLongPressRef = remember { androidx.compose.runtime.mutableStateOf(onLongPress) }
    LaunchedEffect(onLongPress) { onLongPressRef.value = onLongPress }
    val eventsOverlay = remember {
        MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
            override fun longPressHelper(p: GeoPoint?): Boolean {
                if (p != null) onLongPressRef.value?.invoke(p.latitude, p.longitude)
                return p != null
            }
        })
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

    LaunchedEffect(map) {
        OfflineMapState.lastMap = map
        val prefs = ctx.getSharedPreferences("gps_last", Context.MODE_PRIVATE)
        val la = prefs.getFloat("lat", Float.NaN).toDouble()
        val lo = prefs.getFloat("lon", Float.NaN).toDouble()
        if (la.isFinite() && lo.isFinite()) {
            map.controller.setZoom(15.0)
            map.controller.setCenter(GeoPoint(la, lo))
        } else {
            map.controller.setZoom(5.0)
            map.controller.setCenter(GeoPoint(55.75, 37.62))
        }
    }

    LaunchedEffect(map) {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val night = hour >= 20 || hour < 7
        if (night) {
            val inv = android.graphics.ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            ))
            val sat = android.graphics.ColorMatrix(); sat.setSaturation(0.2f); inv.preConcat(sat)
            val tint = android.graphics.ColorMatrix(floatArrayOf(
                0.9f, 0f, 0f, 0f, 10f,
                0f, 0.95f, 0f, 0f, 20f,
                0f, 0f, 1.1f, 0f, 35f,
                0f, 0f, 0f, 1f, 0f
            ))
            inv.postConcat(tint)
            map.overlayManager.tilesOverlay.setColorFilter(android.graphics.ColorMatrixColorFilter(inv))
        } else {
            map.overlayManager.tilesOverlay.setColorFilter(null)
        }
    }

    LaunchedEffect(lat, lon, bearing, speedKmh) {
        if (map.overlays.none { it === eventsOverlay }) map.overlays.add(0, eventsOverlay)
        if (map.overlays.none { it === routeLine }) map.overlays.add(routeLine)
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) {
            map.invalidate()
            return@LaunchedEffect
        }
        val point = GeoPoint(lat, lon)
        if (map.overlays.none { it === marker }) map.overlays.add(marker)
        marker.position = point
        marker.icon = directionIcon(ctx, bearing ?: 0f)
        marker.rotation = 0f
        runCatching {
            ctx.getSharedPreferences("gps_last", Context.MODE_PRIVATE).edit()
                .putFloat("lat", lat.toFloat()).putFloat("lon", lon.toFloat()).apply()
        }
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

    LaunchedEffect(routePoints) {
        if (routePoints.isEmpty()) {
            routeLine.setPoints(emptyList())
        } else {
            routeLine.setPoints(routePoints.map { GeoPoint(it.first, it.second) })
        }
        map.invalidate()
    }

    LaunchedEffect(destination) {
        if (destination == null) {
            if (map.overlays.contains(destMarker)) map.overlays.remove(destMarker)
        } else {
            destMarker.position = GeoPoint(destination.first, destination.second)
            if (!map.overlays.contains(destMarker)) map.overlays.add(destMarker)
        }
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
    p.style = Paint.Style.FILL
    p.color = 0x5537D7FF.toInt()
    c.drawCircle(cx, cy, size * 0.42f, p)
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
    p.style = Paint.Style.FILL
    p.color = 0xFFFFFFFF.toInt()
    c.drawCircle(cx, cy, size * 0.06f, p)
    val d = android.graphics.drawable.BitmapDrawable(ctx.resources, bmp)
    cachedBearing = rounded
    cachedIcon = d
    return d
}
