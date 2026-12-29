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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import com.neondrive.player.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.neondrive.player.RouteProvider
import com.yandex.mapkit.MapKitFactory
import com.yandex.mapkit.user_location.UserLocationLayer
import com.yandex.mapkit.geometry.Point
import com.yandex.mapkit.map.CameraPosition
import com.yandex.mapkit.mapview.MapView
import java.util.Calendar

private var mapKitReady = false

private fun ensureMapKit(ctx: android.content.Context) {
    if (mapKitReady) return
    mapKitReady = true
    val key = runCatching { BuildConfig.MAPKIT_KEY }.getOrDefault("")
    if (key.isNotBlank()) MapKitFactory.setApiKey(key)
    MapKitFactory.initialize(ctx.applicationContext)
}

private fun isNightNow(): Boolean {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return h < 7 || h >= 20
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

class MapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapKitFactory.setApiKey(runCatching { BuildConfig.MAPKIT_KEY }.getOrDefault(""))
        MapKitFactory.initialize(this)
        setContent { MapScreen() }
    }
}

@Composable
fun MapScreen() {
    val loc = rememberLoc()
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    var userLayer by remember { mutableStateOf<UserLocationLayer?>(null) }
    val routeMap = remember { mutableStateOf<com.yandex.mapkit.map.Map?>(null) }
    val destState = remember { mutableStateOf<com.yandex.mapkit.geometry.Point?>(null) }
    val routeInfo = remember { mutableStateOf("") }
    LaunchedEffect(destState.value) {
        val dst = destState.value ?: return@LaunchedEffect
        val from = userLayer?.cameraPosition()?.target ?: return@LaunchedEffect
        val r = withContext(Dispatchers.IO) { RouteProvider.fetch(from, dst) } ?: return@LaunchedEffect
        routeMap.value?.mapObjects?.clear()
        routeMap.value?.mapObjects?.addPolyline(com.yandex.mapkit.geometry.Polyline(r.points))
        val km = "%.1f".format(java.util.Locale.US, r.distanceMeters / 1000)
        val min = (r.durationSeconds / 60).toInt()
        routeInfo.value = "$km км · $min мин"
    }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                ensureMapKit(ctx)
                MapKitFactory.getInstance().onStart()
                MapView(ctx).apply {
                    map.isNightModeEnabled = isNightNow()
                    runCatching {
                    }
                    userLayer = MapKitFactory.getInstance().createUserLocationLayer(mapWindow)
                    userLayer?.isVisible = true
                    userLayer?.isHeadingEnabled = true
                    map.addInputListener(object : com.yandex.mapkit.map.InputListener {
                        override fun onMapTap(map: com.yandex.mapkit.map.Map, point: com.yandex.mapkit.geometry.Point) {
                            destState.value = point
                        }
                        override fun onMapLongTap(map: com.yandex.mapkit.map.Map, point: com.yandex.mapkit.geometry.Point) {}
                    })
                    routeMap.value = map
                    mapView = this
                }
            }
        )

        LaunchedEffect(loc.lat, loc.lon, loc.bearing, mapView) {
            mapView?.map?.move(
                CameraPosition(Point(loc.lat, loc.lon), 16f, loc.bearing, 45f)
            )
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

        if (!loc.hasFix) {
            Text(
                "Ожидание GPS…",
                color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp)
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { MapKitFactory.getInstance().onStop() }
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

@Composable
fun MapCanvas(modifier: Modifier = Modifier) {
    val loc = rememberLoc()
    var mapView by remember { mutableStateOf<MapView?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            ensureMapKit(ctx)
            MapKitFactory.getInstance().onStart()
            MapView(ctx).apply {
                map.isNightModeEnabled = isNightNow()
                runCatching {
                }
                mapView = this
            }
        }
    )

    LaunchedEffect(loc.lat, loc.lon, loc.bearing, mapView) {
        mapView?.map?.move(
            CameraPosition(Point(loc.lat, loc.lon), 15.5f, loc.bearing, 40f)
        )
    }
}

@Composable
fun FollowUser(mapView: MapView?, userLayer: UserLocationLayer?) {
    LaunchedEffect(userLayer) {
        while (true) {
            val cp = userLayer?.cameraPosition()
            val mv = mapView?.map
            if (cp != null && mv != null) {
                val cur = mv.cameraPosition
                val dx = cur.target.latitude - cp.target.latitude
                val dy = cur.target.longitude - cp.target.longitude
                if (dx * dx + dy * dy > 0.0009) {
                    mv.move(
                        com.yandex.mapkit.map.CameraPosition(
                            cp.target, cur.zoom, cur.azimuth, cur.tilt
                        )
                    )
                }
            }
            delay(2000)
        }
    }
}
