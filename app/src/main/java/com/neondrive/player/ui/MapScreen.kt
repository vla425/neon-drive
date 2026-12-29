package com.neondrive.player.ui

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val STYLE_OSM = """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"maxzoom":19,"attribution":"(c) OpenStreetMap"}},"layers":[{"id":"bg","type":"background","paint":{"background-color":"#e8e8e8"}},{"id":"osm","type":"raster","source":"osm"}]}"""

class MapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        setContent { MapScreen() }
    }
}

@Composable
fun MapScreen() {
    var lat by remember { mutableStateOf(61.2531) }
    var lon by remember { mutableStateOf(73.1881) }
    var bearing by remember { mutableFloatStateOf(0f) }
    var hasFix by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    DisposableEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@DisposableEffect onDispose {}
        val lm = context.getSystemService(LocationManager::class.java)
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) {
                lat = l.latitude
                lon = l.longitude
                if (l.hasBearing()) bearing = l.bearing
                hasFix = true
            }
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        runCatching {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, listener, Looper.getMainLooper())
        }
        onDispose { runCatching { lm.removeUpdates(listener) } }
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    onCreate(null)
                    getMapAsync { m ->
                        map = m
                        m.setStyle(STYLE_OSM)
                            val empty = FeatureCollection.fromFeatures(emptyArray())
                            val src = org.maplibre.android.style.sources.GeoJsonSource("route", empty)
                            style.addSource(src)
                            val line = org.maplibre.android.style.layers.LineLayer("route-line", "route")
                            line.setProperties(
                                org.maplibre.android.style.layers.PropertyFactory.lineColor("#00E676"),
                                org.maplibre.android.style.layers.PropertyFactory.lineWidth(8f),
                                org.maplibre.android.style.layers.PropertyFactory.lineJoin("round"),
                                org.maplibre.android.style.layers.PropertyFactory.lineCap("round")
                            )
                            style.addLayer(line)
                        }
                    }
                }
            },
            update = { }
        )

        LaunchedEffect(lat, lon, bearing, map) {
            val m = map ?: return@LaunchedEffect
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(lat, lon))
                .zoom(17.0)
                .tilt(55.0)
                .bearing(bearing.toDouble())
                .build()
        }

        YellowArrow(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 120.dp)
                .size(64.dp)
        )

        if (!hasFix) {
            Text(
                "Ожидание GPS…",
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp)
            )
        }
    }
}

@Composable
fun YellowArrow(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p = Path().apply {
            moveTo(w / 2f, 0f)
            lineTo(w, h * 0.78f)
            lineTo(w / 2f, h * 0.62f)
            lineTo(0f, h * 0.78f)
            close()
        }
        drawPath(p, Color(0xFFFFD600))
        drawPath(p, Color(0xFF1A1A1A), style = Stroke(width = w * 0.06f))
    }
}

fun updateRoute(map: MapLibreMap, points: List<LatLng>) {
    val src = map.style?.getSourceAs<org.maplibre.android.style.sources.GeoJsonSource>("route") ?: return
    if (points.size < 2) {
        src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        return
    }
    val pts = points.map { Point.fromLngLat(it.longitude, it.latitude) }
    val line = LineString.fromLngLats(pts)
    src.setGeoJson(Feature.fromGeometry(line))
}

@Composable
fun MapCanvas(modifier: Modifier = Modifier) {
    var lat by remember { mutableStateOf(61.2531) }
    var lon by remember { mutableStateOf(73.1881) }
    var bearing by remember { mutableStateOf(0f) }
    val context = androidx.compose.ui.platform.LocalContext.current

    DisposableEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@DisposableEffect onDispose {}
        val lm = context.getSystemService(LocationManager::class.java)
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) {
                lat = l.latitude
                lon = l.longitude
                if (l.hasBearing()) bearing = l.bearing
            }
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, listener, Looper.getMainLooper()) }
        onDispose { runCatching { lm.removeUpdates(listener) } }
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }

    val isNight = remember {
        val sysDark = (ctx.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        sysDark || h < 7 || h >= 20
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapLibre.getInstance(ctx.applicationContext)
            MapView(ctx).apply {
                onCreate(null)
                onStart()
                onResume()
                getMapAsync { m ->
                    map = m
                    m.setStyle(STYLE_OSM)
                }
            }
        }
    )

    LaunchedEffect(lat, lon, bearing, map) {
        val m = map ?: return@LaunchedEffect
        m.cameraPosition = CameraPosition.Builder()
            .target(LatLng(lat, lon))
            .zoom(16.5)
            .tilt(50.0)
            .bearing(bearing.toDouble())
            .build()
    }
}
