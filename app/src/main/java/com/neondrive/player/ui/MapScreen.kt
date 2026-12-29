package com.neondrive.player.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.core.content.ContextCompat
import java.io.File

class MapActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MapScreen() }
    }
}

@Composable
fun MapScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("neon", Context.MODE_PRIVATE) }

    var speed by remember { mutableStateOf(0f) }
    var travel by remember { mutableStateOf(0f) }

    var carPath by remember { mutableStateOf(prefs.getString("road_car_file", null)) }
    var carX by remember { mutableFloatStateOf(prefs.getFloat("road_car_x", 0.5f)) }
    var carY by remember { mutableFloatStateOf(prefs.getFloat("road_car_y", 0.82f)) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val f = File(context.filesDir, "road_car.img")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    f.outputStream().use { out -> input.copyTo(out) }
                }
                prefs.edit().putString("road_car_file", f.absolutePath).apply()
                carPath = f.absolutePath
            }
        }
    }

    val bitmap = remember(carPath) {
        carPath?.let { runCatching { BitmapFactory.decodeFile(it)?.asImageBitmap() }.getOrNull() }
    }

    DisposableEffect(Unit) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val listener = object : android.location.LocationListener {
            override fun onLocationChanged(location: Location) {
                speed = if (location.hasSpeed()) location.speed * 3.6f else 0f
            }
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            @Deprecated("Deprecated in API")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        val ok = lm != null && ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (ok) lm?.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, listener)
        onDispose { if (ok) lm?.removeUpdates(listener) }
    }

    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                last = now
                travel += dt * (speed / 3.6f) * 0.55f
            }
        }
    }

    var pressStart by remember { mutableStateOf(0L) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F16))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pressStart = System.currentTimeMillis() },
                    onDragEnd = {
                        if (System.currentTimeMillis() - pressStart < 300L) picker.launch("image/*")
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        carX = (carX + drag.x / size.width).coerceIn(0.08f, 0.92f)
                        carY = (carY + drag.y / size.height).coerceIn(0.45f, 0.95f)
                        prefs.edit().putFloat("road_car_x", carX).putFloat("road_car_y", carY).apply()
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val horizon = h * 0.30f
            val topHalf = w * 0.05f
            val bottomHalf = w * 0.46f

            val road = Path().apply {
                moveTo(cx - topHalf, horizon)
                lineTo(cx + topHalf, horizon)
                lineTo(cx + bottomHalf, h)
                lineTo(cx - bottomHalf, h)
                close()
            }
            drawPath(road, Color(0xFF20262F))

            drawLine(
                Color(0xFF00D8FF), Offset(cx - topHalf, horizon), Offset(cx - bottomHalf, h),
                strokeWidth = 3f, cap = StrokeCap.Round
            )
            drawLine(
                Color(0xFF00D8FF), Offset(cx + topHalf, horizon), Offset(cx + bottomHalf, h),
                strokeWidth = 3f, cap = StrokeCap.Round
            )

            val shift = travel % 1f
            val count = 22
            for (i in 0 until count) {
                val z = ((i + shift) / count).coerceIn(0f, 1f)
                val nextZ = ((i + 0.55f + shift) / count).coerceIn(0f, 1f)
                val y1 = horizon + (h - horizon) * (z * z)
                val y2 = horizon + (h - horizon) * (nextZ * nextZ)
                if (y2 - y1 < 2f) continue
                val alpha = (40 + 200 * z).toInt().coerceIn(40, 240)
                drawLine(
                    Color(0xFFE8E8F0).copy(alpha = alpha / 255f),
                    Offset(cx, y1), Offset(cx, y2),
                    strokeWidth = 2f + 8f * z, cap = StrokeCap.Round
                )
            }

            val img = bitmap
            if (img != null) {
                val targetW = w * 0.30f
                val scale = targetW / img.width
                val targetH = img.height * scale
                drawImage(
                    image = img,
                    dstOffset = IntOffset(
                        (carX * w - targetW / 2f).toInt(),
                        (carY * h - targetH / 2f).toInt()
                    ),
                    dstSize = IntSize(targetW.toInt(), targetH.toInt())
                )
            } else {
                val carW = w * 0.22f
                val carH = carW * 1.45f
                val left = carX * w - carW / 2f
                val top = carY * h - carH / 2f
                drawRoundRect(
                    color = Color(0xFF151A22),
                    topLeft = Offset(left, top),
                    size = Size(carW, carH),
                    cornerRadius = CornerRadius(carW * 0.22f)
                )
                drawRoundRect(
                    color = Color(0xFF00D8FF),
                    topLeft = Offset(left + carW * 0.16f, top + carH * 0.12f),
                    size = Size(carW * 0.68f, carH * 0.24f),
                    cornerRadius = CornerRadius(carW * 0.08f)
                )
            }
        }
    }
}

@Composable
fun MapCanvas(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val horizon = h * 0.28f
        val topHalf = w * 0.05f
        val bottomHalf = w * 0.46f

        val road = Path().apply {
            moveTo(cx - topHalf, horizon)
            lineTo(cx + topHalf, horizon)
            lineTo(cx + bottomHalf, h)
            lineTo(cx - bottomHalf, h)
            close()
        }
        drawPath(road, Color(0xFF20262F))

        drawLine(
            Color(0xFF00D8FF), Offset(cx - topHalf, horizon), Offset(cx - bottomHalf, h),
            strokeWidth = 3f, cap = StrokeCap.Round
        )
        drawLine(
            Color(0xFF00D8FF), Offset(cx + topHalf, horizon), Offset(cx + bottomHalf, h),
            strokeWidth = 3f, cap = StrokeCap.Round
        )

        val count = 18
        for (i in 0 until count) {
            val z = (i.toFloat() / count)
            val nextZ = ((i + 0.55f) / count)
            val y1 = horizon + (h - horizon) * (z * z)
            val y2 = horizon + (h - horizon) * (nextZ * nextZ)
            if (y2 - y1 < 2f) continue
            drawLine(
                Color(0xFFE8E8F0).copy(alpha = (40 + 200 * z).toInt().coerceIn(40, 240) / 255f),
                Offset(cx, y1), Offset(cx, y2),
                strokeWidth = 2f + 8f * z, cap = StrokeCap.Round
            )
        }
    }
}
