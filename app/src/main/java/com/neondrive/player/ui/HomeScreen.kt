package com.neondrive.player.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import android.app.role.RoleManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.neondrive.player.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.neondrive.player.player.PlayerUiState
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

private val BgTop = Color(0xFF0A0A14)
private val BgMid = Color(0xFF12112A)
private val BgBot = Color(0xFF0D1B2A)
private val CardBg = Color(0xF00D0C22)
private val CardBg2 = Color(0xEE15122B)

internal fun launchPackage(ctx: Context, pkg: String) {
    ctx.packageManager.getLaunchIntentForPackage(pkg)?.let {
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(it)
    }
}

@Composable
fun HomeScreen(
    state: PlayerUiState,
    speedKmh: Int?,
    spectrum: FloatArray = FloatArray(6),
    radioPkg: String?,
    shortcuts: List<String>,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onOpenPlayer: () -> Unit,
    onSetRadio: (String) -> Unit,
    onAddShortcut: (String) -> Unit,
    onRemoveShortcut: (String) -> Unit
) {
    var pickFor by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<String?>(null) }
    var showAllApps by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(Date()) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("neon", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(Unit) {
        val nm = context.getSystemService(android.app.NotificationManager::class.java)
        val enabled = nm?.isNotificationListenerAccessGranted(
            android.content.ComponentName(context, com.neondrive.player.NavListenerService::class.java)
        ) ?: false
        if (!enabled && !prefs.getBoolean("asked_nav_access", false)) {
            prefs.edit().putBoolean("asked_nav_access", true).apply()
            runCatching {
                context.startActivity(
                    android.content.Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }
    val navMan by com.neondrive.player.NavState.maneuver.collectAsState()
    val navDist by com.neondrive.player.NavState.distance.collectAsState()
    val navLimit by com.neondrive.player.NavState.limit.collectAsState()
    var carX by remember { mutableStateOf(prefs.getFloat("car_x", 0f)) }
    var carY by remember { mutableStateOf(prefs.getFloat("car_y", 0f)) }
    var limit by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            limit = com.neondrive.player.SpeedLimitProvider.current(context)
            kotlinx.coroutines.delay(20_000)
        }
    }
    var carFile by remember {
        mutableStateOf(File(context.filesDir, "car.png").takeIf { it.exists() })
    }
    val carPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val dest = File(context.filesDir, "car.png")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                carFile = dest
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(10_000)
        }
    }

    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(BgTop, BgMid, BgBot))
        )
    ) {
        NeonGlowBackdrop()
        DefaultLauncherPrompt()
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(10.dp)
        ) {
            val wide = maxWidth > maxHeight
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SidePanel(
                        onSettings = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:" + context.packageName))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        onAllApps = { showAllApps = true },
                        onNavigate = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.weight(0.75f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MusicCard(state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                                Modifier.weight(0.38f).fillMaxHeight())
                            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            VerticalEq(Modifier.width(22.dp).fillMaxHeight(0.72f))
                            CarPanel(speedKmh, now, carFile, carX, carY, limit, { dx, dy -> carX += dx; carY += dy }, { prefs.edit().putFloat("car_x", carX).putFloat("car_y", carY).apply() }, { carPicker.launch("image/*") }, Modifier.weight(1f).fillMaxHeight())
                            VerticalEq(Modifier.width(22.dp).fillMaxHeight(0.72f))
                        }
                        }
                        Row(Modifier.weight(0.25f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AppsCard(radioPkg, shortcuts,
                                onPickRadio = { pickFor = "radio" },
                                onAdd = { pickFor = "add" },
                                onRemove = { removeTarget = it },
                                modifier = Modifier.weight(0.60f).fillMaxHeight())
                            RadioCard(radioPkg, spectrum,
                                Modifier.weight(0.40f).fillMaxHeight())
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MusicCard(state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                        Modifier.fillMaxWidth().height(260.dp))
                    Row(Modifier.fillMaxWidth().height(280.dp), verticalAlignment = Alignment.CenterVertically) {
                        VerticalEq(Modifier.width(18.dp).fillMaxHeight(0.72f))
                        CarPanel(speedKmh, now, carFile, carX, carY, limit, { dx, dy -> carX += dx; carY += dy }, { prefs.edit().putFloat("car_x", carX).putFloat("car_y", carY).apply() }, { carPicker.launch("image/*") }, Modifier.weight(1f).fillMaxHeight())
                        VerticalEq(Modifier.width(18.dp).fillMaxHeight(0.72f))
                    }
                    AppsCard(radioPkg, shortcuts,
                        onPickRadio = { pickFor = "radio" },
                        onAdd = { pickFor = "add" },
                        onRemove = { removeTarget = it },
                        modifier = Modifier.fillMaxWidth().height(120.dp))
                    RadioCard(radioPkg, spectrum, Modifier.fillMaxWidth().height(140.dp))
                }
            }
        }

        if (showAllApps) {
            AppsPanel(onClose = { showAllApps = false })
        }

        pickFor?.let { target ->
            AppsPanel(
                onClose = { pickFor = null },
                pickMode = true,
                onPick = { pkg -> if (target == "radio") onSetRadio(pkg) else onAddShortcut(pkg) }
            )
        }

        removeTarget?.let { pkg ->
            AlertDialog(
                onDismissRequest = { removeTarget = null },
                title = { Text("Убрать ярлык?") },
                confirmButton = {
                    TextButton(onClick = { onRemoveShortcut(pkg); removeTarget = null }) { Text("Убрать") }
                },
                dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Отмена") } }
            )
        }
    }
}

@Composable
private fun NeonGlowBackdrop() {
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0x558A3AFF), Color.Transparent),
                center = Offset(size.width * 0.62f, size.height * 0.55f),
                radius = size.minDimension * 0.55f
            ),
            radius = size.minDimension * 0.55f,
            center = Offset(size.width * 0.62f, size.height * 0.55f)
        )
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0x4400D4FF), Color.Transparent),
                center = Offset(size.width * 0.05f, size.height * 0.95f),
                radius = size.minDimension * 0.45f
            ),
            radius = size.minDimension * 0.45f,
            center = Offset(size.width * 0.05f, size.height * 0.95f)
        )
    }
}

@Composable
private fun SidePanel(
    onSettings: () -> Unit,
    onAllApps: () -> Unit,
    onNavigate: () -> Unit
) {
    Column(
        Modifier.width(74.dp).fillMaxHeight()
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xCC0B0E18))
            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(22.dp))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SideIconButton(Icons.Default.Settings, "Настройки", onSettings)
        SideIconButton(Icons.Default.Apps, "Приложения", onAllApps)
        Spacer(Modifier.weight(1f))
        SideIconButton(Icons.Default.Navigation, "Навигация", onNavigate, accent = true)
    }
}

@Composable
private fun SideIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    accent: Boolean = false
) {
    val shape = RoundedCornerShape(16.dp)
    val mod = Modifier.size(50.dp).clip(shape)
    if (accent) mod.background(Brush.linearGradient(listOf(Color(0xFF8A5CFF), Color(0xFF5C3AFF))))
    else mod.background(Color(0x22FFFFFF))
    IconButton(onClick = onClick, modifier = mod) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun NeonCard(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier.clip(shape).background(CardBg)
            .border(1.dp, Brush.linearGradient(listOf(Color(0xFF8A3AFF), Color(0xFF00D4FF))), shape),
        content = content
    )
}

@Composable
private fun MusicCard(
    state: PlayerUiState,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    NeonCard(modifier.clickable { onOpenPlayer() }) {
        if (state.albumArt != null) {
            AsyncImage(
                model = state.albumArt, contentDescription = "Обложка альбома",
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0xE60A0A18), Color(0x990A0A18), Color(0xF00A0A18)))
            ))
        }
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Bluetooth, null, tint = Color(0xFFA0A0B8), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Bluetooth", color = Color(0xFFA0A0B8), fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.MusicNote, null, tint = Color(0xFF00D4FF), modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.weight(0.6f))
            Text(state.title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(state.artist, color = Color(0xFFA0A0B8), fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            val progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                .background(Color(0xFF33334D))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Color(0xFF00D4FF), Color(0xFF8A3AFF)))))
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.SkipPrevious, "Предыдущий", tint = Color.White, modifier = Modifier.size(28.dp))
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(56.dp).clip(CircleShape)
                    .background(Color(0x33FFFFFF))) {
                    Icon(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        "Играть", tint = Color.White, modifier = Modifier.size(34.dp)
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.SkipNext, "Следующий", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}

@Composable
private fun CarPanel(
    speedKmh: Int?,
    now: Date,
    carFile: File?,
    carX: Float,
    carY: Float,
    limit: Int?,
    onMoveCar: (Float, Float) -> Unit,
    onMoveEnd: () -> Unit,
    onPickCar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(26.dp)
    var panelW by remember { mutableStateOf(1f) }
    var panelH by remember { mutableStateOf(1f) }
    Box(modifier.onSizeChanged { panelW = it.width.toFloat().coerceAtLeast(1f); panelH = it.height.toFloat().coerceAtLeast(1f) }
        .clip(shape).background(CardBg2).border(1.dp, Color(0x22FFFFFF), shape)
        .pointerInput(Unit) {
            detectTapGestures(onLongPress = { onPickCar() })
        }
        .pointerInput(panelW, panelH) {
            detectDragGestures(
                onDragEnd = { onMoveEnd() },
                onDrag = { change, drag ->
                    change.consume()
                    onMoveCar(drag.x / panelW, drag.y / panelH)
                }
            )
        }) {
        CarScene(speedKmh, Modifier.fillMaxSize())
        if (com.neondrive.player.NavState.active) {
            val ang = com.neondrive.player.NavState.angle
            val dst = com.neondrive.player.NavState.distance.collectAsState().value ?: ""
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 52.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                NavArrow(ang)
                if (dst.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(dst, color = Color(0xFF00E5FF), fontSize = 15.sp,
                        fontWeight = FontWeight.Bold)
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth(0.66f)
                .fillMaxHeight(0.64f)
                .padding(bottom = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            if (carFile != null) {
                AsyncImage(
                    model = carFile,
                    contentDescription = "Hyundai Sonata",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                CarSilhouette(Modifier.fillMaxSize())
            }
        }
        var tick by remember { mutableStateOf(0L) }
        LaunchedEffect(Unit) {
            while (true) {
                tick = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000)
            }
        }
        if (com.neondrive.player.NavState.active && tick - com.neondrive.player.NavState.updated < 20000L) {
            Column(
                Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val d = com.neondrive.player.NavState.distance.value
                    val st = com.neondrive.player.NavState.street.value
                    if (d != null) {
                        Text(d, color = Color.White, fontSize = 12.sp,
                            fontWeight = FontWeight.Bold)
                    }
                    if (st != null) {
                        if (d != null) Spacer(Modifier.width(6.dp))
                        Text(st, color = Color(0xFFB9B4D0), fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 190.dp))
                    }
                }
            }
        }
        Text(
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(now),
            color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp)
        )
        Column(Modifier.fillMaxSize().padding(start = 20.dp, top = 14.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text((speedKmh ?: 0).toString(), color = Color.White,
                    fontSize = 76.sp, fontWeight = FontWeight.Black, lineHeight = 76.sp)
                Spacer(Modifier.width(8.dp))
                Text("км/ч", color = Color(0xFFA0A0B8), fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 12.dp))
                if (limit != null) {
                    Spacer(Modifier.width(14.dp))
                    Box(
                        Modifier.padding(bottom = 16.dp).size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0x33FF3B3B))
                            .border(3.dp, Color(0xFFFF3B3B), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$limit", color = Color(0xFFFF3B3B), fontSize = 20.sp,
                            fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun NavArrow(angleDeg: Float) {
    Canvas(Modifier.width(88.dp).height(132.dp)) {
        val w = size.width
        val arrowH = 96.dp.toPx()
        val cx = w / 2f
        val midY = arrowH * 0.50f
        val s = 13.dp.toPx()
        val half = 30.dp.toPx()
        val bottom = arrowH * 0.99f
        val R = 44.dp.toPx()

        val th = Math.toRadians(angleDeg.toDouble())
        val cxs = cx + R * kotlin.math.cos(th).toFloat()
        val cys = midY + R * kotlin.math.sin(th).toFloat()

        val line = ArrayList<Offset>(64)
        for (i in 0..9) line.add(Offset(cx, bottom + (midY - bottom) * i / 9f))
        for (i in 1..28) {
            val t = th * i / 28.0
            val vx = (cx - cxs).toDouble()
            val vy = (midY - cys).toDouble()
            val rx = vx * kotlin.math.cos(t) - vy * kotlin.math.sin(t)
            val ry = vx * kotlin.math.sin(t) + vy * kotlin.math.cos(t)
            line.add(Offset((cxs + rx).toFloat(), (cys + ry).toFloat()))
        }

        val left = ArrayList<Offset>()
        val right = ArrayList<Offset>()
        for (i in line.indices) {
            val a = line[maxOf(i - 1, 0)]
            val b = line[minOf(i + 1, line.size - 1)]
            var tx = b.x - a.x
            var ty = b.y - a.y
            val len = kotlin.math.sqrt(tx * tx + ty * ty)
            if (len < 0.0001f) continue
            tx /= len
            ty /= len
            left.add(Offset(line[i].x - ty * s, line[i].y + tx * s))
            right.add(Offset(line[i].x + ty * s, line[i].y - tx * s))
        }

        val n = line.last()
        val dirX = kotlin.math.sin(th).toFloat()
        val dirY = -kotlin.math.cos(th).toFloat()

        val path = Path().apply {
            moveTo(right[0].x, right[0].y)
            for (i in 1 until right.size) lineTo(right[i].x, right[i].y)
            lineTo(n.x - dirY * half, n.y + dirX * half)
            lineTo(n.x + dirX * 40.dp.toPx(), n.y + dirY * 40.dp.toPx())
            lineTo(n.x + dirY * half, n.y - dirX * half)
            for (i in left.indices.reversed()) lineTo(left[i].x, left[i].y)
            close()
        }
        drawPath(path, Color(0xFF00D8FF))

        val sy = arrowH + 26.dp.toPx()
        val sw = 17.dp.toPx()
        val sign = Path().apply {
            moveTo(cx, sy - sw)
            lineTo(cx + sw, sy + sw * 0.7f)
            lineTo(cx - sw, sy + sw * 0.7f)
            close()
        }
        drawPath(sign, Color.White)
        drawPath(sign, Color(0xFFE53935),
            style = Stroke(width = 3.dp.toPx(), join = StrokeJoin.Round))

        val railTop = sy - sw * 0.55f
        val railBot = sy + sw * 0.45f
        for (i in -1..1) {
            val rx = cx + i * 5.dp.toPx()
            drawLine(Color(0xFF111111), Offset(rx, railTop), Offset(rx, railBot),
                strokeWidth = 2.dp.toPx())
        }
        drawLine(Color(0xFF111111), Offset(cx - 9.dp.toPx(), railBot),
            Offset(cx + 9.dp.toPx(), railBot), strokeWidth = 2.dp.toPx())
    }
}

@Composable
private fun CarScene(speedKmh: Int?, modifier: Modifier) {
    var phase by remember { mutableStateOf(0f) }
    val currentSpeed by rememberUpdatedState(speedKmh ?: 0)
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    if (currentSpeed > 0) {
                        phase += dt * (0.25f + currentSpeed / 50f)
                    }
                }
                last = now
            }
        }
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.44f
        val cx = w * 0.50f
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0x668A3AFF), Color(0x2200D4FF), Color.Transparent),
                center = Offset(cx, horizon + h * 0.12f), radius = w * 0.48f
            ),
            radius = w * 0.48f, center = Offset(cx, horizon + h * 0.12f)
        )
        for (i in 0..8) {
            val t = i / 8f
            val y = horizon + (h - horizon) * t * t
            drawLine(Color(0x33B9A6FF), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        for (side in listOf(-1f, 1f)) {
            for (i in 0..9) {
                val p = ((i / 10f) + phase) % 1f
                val p2 = (p + 0.045f).coerceAtMost(1f)
                val y1 = horizon + (h - horizon) * p * p
                val y2 = horizon + (h - horizon) * p2 * p2
                val x1 = cx + side * (w * 0.015f + w * 0.33f * p)
                val x2 = cx + side * (w * 0.015f + w * 0.33f * p2)
                val hue = (phase * 90f + i * 26f + if (side > 0) 0f else 40f) % 360f
                val col = Color.hsv(hue, 0.85f, 1f).copy(alpha = 0.28f + 0.55f * p)
                drawLine(
                    col, Offset(x1, y1), Offset(x2, y2),
                    strokeWidth = 2f + 14f * p * p,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun AppsCard(
    radioPkg: String?,
    shortcuts: List<String>,
    onPickRadio: () -> Unit,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    val ctx = LocalContext.current
    Box(modifier.clip(shape).background(CardBg2).border(1.dp, Color(0x1AFFFFFF), shape)
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxSize()) {
            Text("Application", color = Color(0xFFA0A0B8), fontSize = 9.sp)
            Spacer(Modifier.height(2.dp))
            LazyRow(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                item {
                    val info = remember(radioPkg) { radioPkg?.let { appLabelIcon(ctx, it) } }
                    AppTile(
                        label = info?.first ?: "Радио",
                        bitmap = info?.second,
                        vector = Icons.Default.Radio,
                        onClick = { if (radioPkg == null) onPickRadio() else launchPackage(ctx, radioPkg) },
                        onLongClick = onPickRadio
                    )
                }
                items(shortcuts, key = { it }) { pkg ->
                    val info = remember(pkg) { appLabelIcon(ctx, pkg) }
                    AppTile(
                        label = info?.first ?: pkg,
                        bitmap = info?.second,
                        vector = Icons.Default.Apps,
                        onClick = { launchPackage(ctx, pkg) },
                        onLongClick = { onRemove(pkg) }
                    )
                }
                item {
                    AppTile(label = "Add", bitmap = null, vector = Icons.Default.Add,
                        onClick = onAdd, onLongClick = onAdd)
                }
            }
        }
    }
}

@Composable
private fun AppTile(
    label: String,
    bitmap: ImageBitmap?,
    vector: ImageVector,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        Modifier.width(68.dp)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onClick() }, onLongPress = { onLongClick() })
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = label, modifier = Modifier.size(34.dp))
        } else {
            Icon(vector, contentDescription = label, tint = Color(0xFF00D4FF), modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color(0xFFA0A0B8), fontSize = 9.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

private val STATIONS = listOf(
    "87.50" to "Европа Плюс",
    "88.30" to "Ретро FM",
    "100.90" to "DFM",
    "103.70" to "Русское Радио",
    "105.70" to "Авторадио",
    "107.40" to "Наше Радио"
)

@Composable
private fun RadioCard(radioPkg: String?, spectrum: FloatArray, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("neon", android.content.Context.MODE_PRIVATE) }
    var index by remember { mutableStateOf(prefs.getInt("radio_idx", 0).coerceIn(0, STATIONS.lastIndex)) }
    val station = STATIONS[index]
    Box(modifier.clip(shape).background(CardBg2).border(1.dp, Color(0x1AFFFFFF), shape)
        .clickable { radioPkg?.let { launchPackage(ctx, it) } }
        .padding(horizontal = 14.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxSize()) {
            Text("Radio", color = Color(0xFFA0A0B8), fontSize = 10.sp)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                val info = remember(radioPkg) { radioPkg?.let { appLabelIcon(ctx, it) } }
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                        .background(Color(0x22FFFFFF)),
                    contentAlignment = Alignment.Center
                ) {
                    if (info != null) {
                        Image(info.second, contentDescription = "Радио", modifier = Modifier.size(32.dp))
                    } else {
                        Icon(Icons.Default.Radio, null, tint = Color(0xFF00D4FF), modifier = Modifier.size(30.dp))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${station.first} FM", color = Color.White,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(station.second, color = Color(0xFFA0A0B8), fontSize = 10.sp,
                        maxLines = 2, lineHeight = 11.sp, overflow = TextOverflow.Ellipsis)

                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 6.dp)) {
                    IconButton(
                        onClick = {
                            index = (index - 1 + STATIONS.size) % STATIONS.size
                            prefs.edit().putInt("radio_idx", index).apply()
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Default.ChevronLeft, "Предыдущая волна", tint = Color.White,
                            modifier = Modifier.size(24.dp))
                    }
                    IconButton(
                        onClick = {
                            index = (index + 1) % STATIONS.size
                            prefs.edit().putInt("radio_idx", index).apply()
                        },
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(Icons.Default.ChevronRight, "Следующая волна", tint = Color.White,
                            modifier = Modifier.size(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalEq(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val audio = remember { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    var amp by remember { mutableStateOf(0f) }
    var tick by remember { mutableStateOf(0f) }
    var levels by remember { mutableStateOf(FloatArray(8)) }
    LaunchedEffect(Unit) {
        while (true) {
            val snap = runCatching { com.neondrive.player.player.PlayerHolder.spectrum.snapshot() }.getOrNull()
            val out = FloatArray(8)
            if (snap != null && snap.isNotEmpty()) {
                for (i in 0 until 8) {
                    val lo = i * snap.size / 8
                    val hi = ((i + 1) * snap.size / 8).coerceAtMost(snap.size)
                    var m = 0f
                    for (k in lo until hi) if (snap[k] > m) m = snap[k]
                    out[i] = m
                }
            }
            var avg = if (out.isEmpty()) 0f else out.average().toFloat()
            if (avg < 0.02f && audio.isMusicActive) {
                tick += 1f
                val t = tick * 0.13f
                for (i in 0 until 8) {
                    val w = kotlin.math.abs(kotlin.math.sin(t * (0.6f + i * 0.11f) + i))
                    out[i] = (0.2f + 0.75f * w).coerceIn(0f, 1f)
                }
                avg = out.average().toFloat()
            }
            levels = out
            amp = (amp * 0.35f + avg * 0.55f).coerceIn(0f, 1f)
            kotlinx.coroutines.delay(50)
        }
    }
    Canvas(modifier) {
        if (amp < 0.02f) return@Canvas
        val bars = 8
        val cells = 10
        val gap = size.height * 0.03f
        val unit = (size.height - gap * (cells - 1)) / cells
        for (i in 0 until bars) {
            val live = if (i < levels.size) levels[i].coerceIn(0f, 1f) else 0f
            val rel = ((live - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val v = (rel * 0.75f * amp + amp * 0.05f).coerceIn(0f, 1f)
            val filled = (v * cells + 0.35f).toInt().coerceIn(0, cells)
            for (c in 0 until filled) {
                val y = size.height - (c + 1) * (unit + gap)
                val hue = (c * 34f + i * 8f) % 360f
                drawRoundRect(
                    color = Color.hsv(hue, 0.85f, 1f).copy(alpha = (0.45f + 0.55f * (c + 1f) / cells) * amp.coerceAtLeast(0.3f)),
                    topLeft = Offset(0f, y),
                    size = Size(size.width, unit),
                    cornerRadius = CornerRadius(unit / 2.4f, unit / 2.4f)
                )
            }
        }
    }
}

@Composable
private fun EqualizerBars(levels: FloatArray, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "eq")
    val phase by t.animateFloat(
        initialValue = 0f, targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)),
        label = "phase"
    )
    Canvas(modifier) {
        val bars = 6
        val gap = size.width * 0.08f
        val bw = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val live = if (i < levels.size) levels[i].coerceIn(0f, 1f) else 0f
            val wave = 0.35f + 0.35f * kotlin.math.abs(kotlin.math.sin(phase + i * 0.9f))
            val v = kotlin.math.max(live, wave).coerceIn(0.08f, 1f)
            val bh = size.height * v
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF00D4FF), Color(0xFF8A3AFF)),
                    startY = size.height - bh, endY = size.height
                ),
                topLeft = Offset(i * (bw + gap), size.height - bh),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2)
            )
        }
    }
}

@Composable
private fun DefaultLauncherPrompt() {
    val ctx = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val isDefault by remember {
        mutableStateOf(
            ctx.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName == ctx.packageName
        )
    }
    var show by remember { mutableStateOf(!isDefault) }

    if (show && !asked) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("Сделать главным экраном?") },
            text = { Text("Неон Кар Лаунчер может запускаться сразу при включении магнитолы вместо штатного рабочего стола.") },
            confirmButton = {
                TextButton(onClick = {
                    asked = true
                    show = false
                    runCatching {
                        if (Build.VERSION.SDK_INT >= 29) {
                            val rm = ctx.getSystemService(RoleManager::class.java)
                            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                                ctx.startActivity(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
                            } else {
                                ctx.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        } else {
                            ctx.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }) { Text("Выбрать") }
            },
            dismissButton = {
                TextButton(onClick = { asked = true; show = false }) { Text("Позже") }
            }
        )
    }
}

@Composable
private fun CarSilhouette(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val bodyTop = h * 0.22f
        val bodyBottom = h * 0.80f
        val pad = w * 0.10f
        val body = Path().apply {
            moveTo(pad, bodyBottom)
            lineTo(pad, bodyTop + h * 0.14f)
            lineTo(pad + w * 0.10f, bodyTop)
            lineTo(pad + w * 0.24f, bodyTop - h * 0.06f)
            lineTo(w - pad - w * 0.24f, bodyTop - h * 0.06f)
            lineTo(w - pad - w * 0.10f, bodyTop)
            lineTo(w - pad, bodyTop + h * 0.14f)
            lineTo(w - pad, bodyBottom)
            close()
        }
        drawPath(body, Brush.verticalGradient(
            listOf(Color(0xFF23233A), Color(0xFF101020), Color(0xFF06060C)),
            startY = bodyTop, endY = bodyBottom
        ))
        drawLine(Color(0x33FFFFFF), Offset(pad, bodyBottom), Offset(w - pad, bodyBottom), strokeWidth = 2f)
        val lightY = bodyTop + h * 0.10f
        drawLine(Color(0x55FF0040), Offset(pad + w * 0.03f, lightY), Offset(w - pad - w * 0.03f, lightY), strokeWidth = 18f)
        drawRoundRect(
            Brush.horizontalGradient(listOf(Color(0xFFFF0033), Color(0xFF8A0018), Color(0xFFFF0033))),
            topLeft = Offset(pad + w * 0.05f, lightY - h * 0.02f),
            size = Size(w * 0.90f, h * 0.04f),
            cornerRadius = CornerRadius(h * 0.02f)
        )
        drawRoundRect(
            Color(0xCC0A0A14),
            topLeft = Offset(w * 0.40f, lightY + h * 0.05f),
            size = Size(w * 0.20f, h * 0.06f),
            cornerRadius = CornerRadius(h * 0.008f)
        )
    }
}
