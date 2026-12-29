package com.neondrive.player.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val STYLE_OSM = """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://a.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}.png"],"tileSize":256,"maxzoom":19,"attribution":"(c) OpenStreetMap, (c) CARTO"}},"layers":[{"id":"bg","type":"background","paint":{"background-color":"#e8e8e8"}},{"id":"osm","type":"raster","source":"osm"}]}"""

private var httpReady = false

private fun ensureHttp(ctx: android.content.Context) {
    if (httpReady) return
    httpReady = true
    runCatching {
        val client = okhttp3.OkHttpClient.Builder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "NeonDrive/14.34 (Android; +https://github.com/vla425/neon-drive)")
                        .build()
                )
            }
            .build()
        org.maplibre.android.module.http.HttpRequestUtil.setOkHttpClient(client)
    }
}


private data class LocState(
    val lat: Double = 61.2531,
    val lon: Double = 73.1881,
    val bearing: Float = 0f,
    val hasFix: Boolean = false
)

@Composable
private fun rememberLoc(): LocState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(LocState()) }
    DisposableEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return@DisposableEffect onDispose {}
        val lm = context.getSystemService(LocationManager::class.java)
        val listener = object : LocationListener {
            override fun onLocationChanged(l: Location) {
                state = LocState(
                    lat = l.latitude,
                    lon = l.longitude,
                    bearing = if (l.hasBearing()) l.bearing else state.bearing,
                    hasFix = true
                )
            }
            override fun onProviderEnabled(p: String) {}
            override fun onProviderDisabled(p: String) {}
        }
        runCatching {
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, 1000L, 1f, listener, Looper.getMainLooper()
            )
        }
        onDispose { runCatching { lm.removeUpdates(listener) } }
    }
    return state
}

private fun addLayers(m: MapLibreMap) {
    val style = m.style ?: return
    if (style.getSource("route") == null) {
        style.addSource(GeoJsonSource("route", FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getLayer("route-line") == null) {
        val line = LineLayer("route-line", "route")
        line.setProperties(
            PropertyFactory.lineColor("#00E676"),
            PropertyFactory.lineWidth(8f),
            PropertyFactory.lineJoin("round"),
            PropertyFactory.lineCap("round")
        )
        style.addLayer(line)
    }
    if (style.getSource("me") == null) {
        style.addSource(GeoJsonSource("me", FeatureCollection.fromFeatures(emptyArray())))
    }
    if (style.getLayer("me-dot") == null) {
        val dot = CircleLayer("me-dot", "me")
        dot.setProperties(
            PropertyFactory.circleRadius(8f),
            PropertyFactory.circleColor("#FFFFFF"),
            PropertyFactory.circleStrokeWidth(3f),
            PropertyFactory.circleStrokeColor("#2979FF")
        )
        style.addLayer(dot)
    }
}

class MapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { MapLibre.getInstance(this) }
        ensureHttp(this)
        setContent { MapScreen() }
    }
}

@Composable
fun MapScreen() {
    val loc = rememberLoc()
    val context = LocalContext.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var query by remember { mutableStateOf("") }
    var tileTest by remember { mutableStateOf("проверка сети…") }

    LaunchedEffect(Unit) {
        tileTest = try {
            val c = java.net.URL("https://a.basemaps.cartocdn.com/rastertiles/voyager/16/40000/20000.png")
                .openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            val code = c.responseCode
            val bytes = c.inputStream.readBytes().size
            "tile: $code, $bytes байт"
        } catch (e: Exception) {
            "tile ошибка: ${e.message}"
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                ensureHttp(ctx)
                runCatching { MapLibre.getInstance(ctx.applicationContext) }
                ensureHttp(ctx)
                MapView(ctx).apply {
                    onCreate(null)
                    onStart()
                    onResume()
                    getMapAsync { m ->
                        map = m
                        m.setStyle(STYLE_OSM) { addLayers(m) }
                    }
                }
            }
        )

        LaunchedEffect(loc.lat, loc.lon, loc.bearing, map) {
            val m = map ?: return@LaunchedEffect
            if (loc.hasFix) {
                m.style?.getSourceAs<GeoJsonSource>("me")?.setGeoJson(
                    Feature.fromGeometry(Point.fromLngLat(loc.lon, loc.lat))
                )
            }
            m.cameraPosition = CameraPosition.Builder()
                .target(LatLng(loc.lat, loc.lon))
                .zoom(16.5)
                .tilt(50.0)
                .bearing(loc.bearing.toDouble())
                .build()
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Адрес или место") }
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    if (query.isNotBlank()) {
                        val uri = Uri.parse("geo:0,0?q=" + Uri.encode(query))
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    }
                }
            ) { Text("Маршрут") }
        }

        YellowArrow(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 120.dp)
                .size(64.dp)
        )

        Text(
            tileTest,
            color = Color.Black,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(Color(0xFFFFEB3B))
                .padding(6.dp)
        )

        if (!loc.hasFix) {
            Text(
                "Ожидание GPS…",
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp)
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
    val src = map.style?.getSourceAs<GeoJsonSource>("route") ?: return
    if (points.size < 2) {
        src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        return
    }
    val pts = points.map { Point.fromLngLat(it.longitude, it.latitude) }
    src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(pts)))
}

@Composable
fun MapCanvas(modifier: Modifier = Modifier) {
    val loc = rememberLoc()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            runCatching { MapLibre.getInstance(ctx.applicationContext) }
            ensureHttp(ctx)
            MapView(ctx).apply {
                onCreate(null)
                onStart()
                onResume()
                getMapAsync { m ->
                    map = m
                    m.setStyle(STYLE_OSM) { addLayers(m) }
                }
            }
        }
    )

    LaunchedEffect(loc.lat, loc.lon, loc.bearing, map) {
        val m = map ?: return@LaunchedEffect
        if (loc.hasFix) {
            m.style?.getSourceAs<GeoJsonSource>("me")?.setGeoJson(
                Feature.fromGeometry(Point.fromLngLat(loc.lon, loc.lat))
            )
        }
        m.cameraPosition = CameraPosition.Builder()
            .target(LatLng(loc.lat, loc.lon))
            .zoom(16.0)
            .tilt(45.0)
            .bearing(loc.bearing.toDouble())
            .build()
    }
}
