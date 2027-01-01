package com.neondrive.player.ui

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.neondrive.player.player.PlayerHolder
import com.neondrive.player.player.PlayerUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

private val DsCyan = Color(0xFF00E5FF)
private val DsMagenta = Color(0xFFFF2BD6)
private val DsViolet = Color(0xFF7B3BFF)
private val DsPanel = Color(0xE60D0E23)
private val DsPanel2 = Color(0xE6131230)
private val DsTextDim = Color(0xFFA3A1BE)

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
    var showLauncherSettings by remember { mutableStateOf(false) }
    val gpsLat by com.neondrive.player.GpsState.lat.collectAsState()
    val gpsLon by com.neondrive.player.GpsState.lon.collectAsState()
    val gpsBearing by com.neondrive.player.GpsState.bearing.collectAsState()
    val routePoints by com.neondrive.player.RouteNav.points.collectAsState()
    val routeDest by com.neondrive.player.RouteNav.destination.collectAsState()
    val nextStep by com.neondrive.player.RouteNav.nextStep.collectAsState()
    val routeRemaining by com.neondrive.player.RouteNav.remainingM.collectAsState()
    val routeStatus by com.neondrive.player.RouteNav.status.collectAsState()
    val routeActive by com.neondrive.player.RouteNav.active.collectAsState()
    val context = LocalContext.current
    val panelPrefs = remember { context.getSharedPreferences("neon_drive_prefs", Context.MODE_PRIVATE) }
    var panelMode by remember { mutableStateOf(panelPrefs.getString("panel_mode", "map") ?: "map") }
    LaunchedEffect(Unit) { com.neondrive.player.RouteNav.initTts(context) }
    LaunchedEffect(gpsLat, gpsLon, routeActive) {
        if (routeActive && gpsLat.isFinite() && gpsLon.isFinite()) {
            com.neondrive.player.RouteNav.onLocation(context, gpsLat, gpsLon)
        }
    }
    var now by remember { mutableStateOf(Date()) }
    val osmPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok -> if (ok) com.neondrive.player.SpeedLimitOsm.begin(context) }
    LaunchedEffect(Unit) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.ACCESS_FINE_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        ) com.neondrive.player.SpeedLimitOsm.begin(context)
        else osmPerm.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
    }
    val prefs = remember { context.getSharedPreferences("neon", Context.MODE_PRIVATE) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager }
    var radioActive by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            radioActive = runCatching { audioManager.isMusicActive }.getOrDefault(false)
            delay(400)
        }
    }
    val eqActive = state.isPlaying || radioActive
    var navAccess by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        while (true) {
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            val enabled = nm?.isNotificationListenerAccessGranted(
                android.content.ComponentName(context, com.neondrive.player.NavListenerService::class.java)
            ) ?: false
            navAccess = enabled
            if (!enabled && !prefs.getBoolean("asked_nav_access", false)) {
                prefs.edit().putBoolean("asked_nav_access", true).apply()
                runCatching {
                    context.startActivity(
                        Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            delay(1500)
        }
    }
    val navDist by com.neondrive.player.NavState.distance.collectAsState()
    val navLimit by com.neondrive.player.NavState.limit.collectAsState()
    val navWeak by com.neondrive.player.NavState.weakLimit.collectAsState()
    var carX by remember { mutableStateOf(prefs.getFloat("car_x", 0f)) }
    var carY by remember { mutableStateOf(prefs.getFloat("car_y", 0f)) }
    var carScale by remember { mutableStateOf(prefs.getFloat("car_scale", 1f).coerceIn(0.45f, 2.2f)) }
    LaunchedEffect(carX, carY, carScale) {
        delay(300)
        prefs.edit()
            .putFloat("car_x", carX)
            .putFloat("car_y", carY)
            .putFloat("car_scale", carScale)
            .apply()
    }
    val osmInfo by com.neondrive.player.SpeedLimitOsm.info.collectAsState()
    val osmLimit = osmInfo?.value
    val camLimit by com.neondrive.player.SpeedCams.limit.collectAsState()
    val camDistance by com.neondrive.player.SpeedCams.distance.collectAsState()
    val camCount by com.neondrive.player.SpeedCams.count.collectAsState()
    // Слабое число из уведомления навигатора учитываем только если оно совпадает с OSM.
    val navWeakOk = navWeak?.takeIf { w -> osmLimit != null && kotlin.math.abs(w - osmLimit) <= 10 }
    // Камера важнее всего; затем явный лимит навигатора; затем OSM (тег или дефолт); затем слабый сигнал.
    val liveLimit: Int? = camLimit ?: navLimit ?: osmLimit ?: navWeakOk
    var lastLimit by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(liveLimit, speedKmh) {
        if (liveLimit != null && liveLimit in 5..180) {
            val moving = (speedKmh ?: 0) >= 5
            if (moving || lastLimit == null || lastLimit == liveLimit) {
                lastLimit = liveLimit
            } else {
                // На месте GPS прыгает и лимит может мигать 30/60 — ждём подтверждения.
                delay(5000)
                lastLimit = liveLimit
            }
        } else if (liveLimit == null) {
            delay(8000)
            if (liveLimit == null) lastLimit = null
        }
    }
    // Если достоверного лимита нет, круг скрываем вместо постоянного «60».
    val limitToShow: Int? = liveLimit ?: lastLimit
    val limitSource = when {
        camLimit != null -> "Камера"
        navLimit != null -> "Навигатор (знак/текст)"
        osmLimit != null && osmInfo?.explicit == true -> "OSM (maxspeed)"
        osmLimit != null -> "OSM (по классу дороги)"
        navWeakOk != null -> "Навигатор (число)"
        lastLimit != null -> "Удержано"
        else -> "Нет данных"
    }
    var lastTraceAt by remember { mutableStateOf(0L) }
    var lastTraceValue by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(limitToShow, limitSource, osmInfo) {
        val nowMs = System.currentTimeMillis()
        val valueChanged = lastTraceValue != limitToShow
        if (!valueChanged && nowMs - lastTraceAt < 2500L) return@LaunchedEffect
        lastTraceAt = nowMs
        lastTraceValue = limitToShow
        com.neondrive.player.LimitTrace.add(
            com.neondrive.player.SpeedLimitOsm.currentLat.takeIf { it.isFinite() },
            com.neondrive.player.SpeedLimitOsm.currentLon.takeIf { it.isFinite() },
            speedKmh,
            limitSource,
            limitToShow,
            buildString {
                append("osm=").append(osmLimit ?: "-")
                append(osmInfo?.let { if (it.explicit) "(tag)" else "(default)" } ?: "")
                append(" urban=").append(osmInfo?.urban ?: "-")
                append(" road=").append(osmInfo?.roadClass ?: "-")
                osmInfo?.roadName?.let { append(" «").append(it).append("»") }
                append(" d=").append(osmInfo?.distanceM ?: "-")
                append(" nav=").append(navLimit ?: "-").append("/weak=").append(navWeak ?: "-")
                append(" cam=").append(camLimit ?: "-").append("@").append(camDistance ?: "-")
            }
        )
    }
    var showDiag by remember { mutableStateOf(false) }
    var carFile by remember {
        mutableStateOf(File(context.filesDir, "car.png").takeIf { it.exists() })
    }
    var carRevision by remember { mutableStateOf(0) }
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
                carRevision++
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1000)
        }
    }
    val onSettings: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    val onNavigate: () -> Unit = {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF080916), Color(0xFF0D0A24), Color(0xFF070812)))
        )
    ) {
        NeonBackdrop()
        DefaultLauncherPrompt()
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(10.dp)
        ) {
            val wide = maxWidth > maxHeight
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SidePanel(now, { showLauncherSettings = true }, { showAllApps = true }, onNavigate, onOpenPlayer,
                        { showDiag = true }, panelMode,
                        { val next = if (panelMode == "map") "car" else "map"; panelMode = next; panelPrefs.edit().putString("panel_mode", next).apply() },
                        Modifier.width(72.dp).fillMaxHeight())
                    Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MusicCard(state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                            Modifier.weight(0.31f).fillMaxHeight())
                        Column(Modifier.weight(0.69f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CarPanel(speedKmh, now, eqActive, carFile, carRevision, carX, carY, carScale, limitToShow, camDistance, navAccess, gpsLat, gpsLon, gpsBearing, panelMode,
                                { val next = if (panelMode == "map") "car" else "map"; panelMode = next; panelPrefs.edit().putString("panel_mode", next).apply() },
                                { dx, dy -> carX += dx; carY += dy },
                                { s -> carScale = s },
                                { carPicker.launch("image/*") },
                                Modifier.weight(0.65f).fillMaxWidth())
                            AppsCard(radioPkg, shortcuts,
                                onPickRadio = { pickFor = "radio" },
                                onAdd = { pickFor = "add" },
                                onRemove = { removeTarget = it },
                                modifier = Modifier.weight(0.35f).fillMaxWidth())
                        }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    MusicCard(state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                        Modifier.fillMaxWidth().height(270.dp))
                    CarPanel(speedKmh, now, eqActive, carFile, carRevision, carX, carY, carScale, limitToShow, camDistance, navAccess, gpsLat, gpsLon, gpsBearing, panelMode,
                                { val next = if (panelMode == "map") "car" else "map"; panelMode = next; panelPrefs.edit().putString("panel_mode", next).apply() },
                        { dx, dy -> carX += dx; carY += dy },
                        { s -> carScale = s },
                        { carPicker.launch("image/*") },
                        Modifier.fillMaxWidth().height(300.dp))
                    AppsCard(radioPkg, shortcuts,
                        onPickRadio = { pickFor = "radio" },
                        onAdd = { pickFor = "add" },
                        onRemove = { removeTarget = it },
                        modifier = Modifier.fillMaxWidth().height(112.dp))
                    SideRow({ showLauncherSettings = true }, { showAllApps = true }, onNavigate, onOpenPlayer,
                        { showDiag = true }, panelMode,
                        { val next = if (panelMode == "map") "car" else "map"; panelMode = next; panelPrefs.edit().putString("panel_mode", next).apply() })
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
        if (showLauncherSettings) {
            AlertDialog(
                onDismissRequest = { showLauncherSettings = false },
                containerColor = Color(0xFF0D0E23),
                title = { Text("Настройки лаунчера", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        TextButton(onClick = { showLauncherSettings = false; onSettings() }) {
                            Text("Системные настройки приложения", color = Color(0xFF00E5FF))
                        }
                        TextButton(onClick = {
                            showLauncherSettings = false
                            val lat = gpsLat; val lon = gpsLon
                            if (lat.isFinite() && lon.isFinite()) com.neondrive.player.ui.OfflineMapState.downloadAround(lat, lon, 25.0)
                            else com.neondrive.player.ui.OfflineMapState.status.value = "Нет GPS-позиции"
                        }) { Text("Скачать карту вокруг (25 км)", color = Color(0xFF7CFFB2)) }
                        TextButton(onClick = {
                            showLauncherSettings = false
                            com.neondrive.player.SpeedCams.download(context)
                        }) { Text("Скачать/обновить камеры", color = Color(0xFF7CFFB2)) }
                        TextButton(onClick = {
                            showLauncherSettings = false
                            runCatching {
                                val intent = android.content.Intent("com.android.settings.TTS_SETTINGS")
                                intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }
                        }) { Text("Голос / TTS настройки", color = Color(0xFF7CFFB2)) }
                        TextButton(onClick = {
                            showLauncherSettings = false
                            showDiag = true
                        }) { Text("Диагностика лимита", color = Color(0xFFA3A1BE)) }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showLauncherSettings = false }) { Text("Закрыть", color = Color(0xFFA3A1BE)) }
                }
            )
        }
        if (showDiag) {
            LimitDiagDialog(
                speedKmh = speedKmh,
                limitToShow = limitToShow,
                source = limitSource,
                osmInfo = osmInfo,
                navLimit = navLimit,
                navWeak = navWeak,
                camLimit = camLimit,
                camDistance = camDistance,
                camCount = camCount,
                onClose = { showDiag = false }
            )
        }
    }
}

@Composable
private fun LimitDiagDialog(
    speedKmh: Int?,
    limitToShow: Int?,
    source: String,
    osmInfo: com.neondrive.player.SpeedLimitOsm.OsmInfo?,
    navLimit: Int?,
    navWeak: Int?,
    camLimit: Int?,
    camDistance: Int?,
    camCount: Int,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) { delay(1000); tick++ }
    }
    val report = remember(tick) { com.neondrive.player.LimitTrace.report() }
    val osmStatus = com.neondrive.player.SpeedLimitOsm.status.collectAsState().value
    val navRaw = com.neondrive.player.NavState.raw
    val lat = com.neondrive.player.SpeedLimitOsm.currentLat
    val lon = com.neondrive.player.SpeedLimitOsm.currentLon
    val gpsText = if (lat.isFinite() && lon.isFinite())
        String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon) else "нет"
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Диагностика лимита · v${com.neondrive.player.BuildConfig.VERSION_NAME}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Итог: ${limitToShow ?: "—"}  ($source)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Скорость: ${speedKmh ?: "—"} км/ч   GPS: $gpsText", fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Text("OSM: ${osmInfo?.value ?: "—"} " +
                    (if (osmInfo != null) (if (osmInfo.explicit) "(тег maxspeed)" else "(по классу дороги)") else "") +
                    "  urban=${osmInfo?.urban ?: "—"}  дорог=${osmInfo?.ways ?: 0}", fontSize = 11.sp)
                Text("Класс: ${osmInfo?.roadClass ?: "—"}  ${osmInfo?.roadName ?: ""}  d=${osmInfo?.distanceM ?: "—"} м", fontSize = 11.sp)
                Text("Статус OSM: $osmStatus", fontSize = 10.sp, color = DsTextDim)
                Spacer(Modifier.height(4.dp))
                Text("Навигатор: точный=${navLimit ?: "—"}  слабый=${navWeak ?: "—"}", fontSize = 11.sp)
                Text("Камеры: лимит=${camLimit ?: "—"} dist=${camDistance ?: "—"} м, база=$camCount", fontSize = 11.sp)
                if (navRaw.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Текст уведомления:", fontSize = 10.sp, color = DsTextDim)
                    Text(navRaw.take(400), fontSize = 9.sp, color = DsTextDim)
                }
                Spacer(Modifier.height(8.dp))
                Text("История решений:", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(report.ifBlank { "пока пусто — проедьте немного" },
                    fontSize = 8.sp, lineHeight = 10.sp,
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val full = buildString {
                    appendLine("Neon Drive v${com.neondrive.player.BuildConfig.VERSION_NAME} limit report")
                    appendLine("final=$limitToShow source=$source speed=$speedKmh")
                    appendLine("osm=$osmInfo status=$osmStatus")
                    appendLine("navStrict=$navLimit navWeak=$navWeak cam=$camLimit@$camDistance count=$camCount")
                    appendLine("raw=${navRaw.take(600)}")
                    appendLine("--- trace ---")
                    append(report)
                }
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(full))
                android.widget.Toast.makeText(ctx, "Отчёт скопирован", android.widget.Toast.LENGTH_SHORT).show()
            }) { Text("Копировать") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    com.neondrive.player.SpeedLimitOsm.resetCache(ctx)
                    android.widget.Toast.makeText(ctx, "Кэш OSM сброшен", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Сброс OSM") }
                TextButton(onClick = onClose) { Text("Закрыть") }
            }
        }
    )
}

@Composable
private fun NeonBackdrop() {
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(
            Brush.radialGradient(listOf(Color(0x555B2BFF), Color.Transparent),
                center = Offset(size.width * 0.66f, size.height * 0.32f), radius = size.minDimension * 0.58f),
            radius = size.minDimension * 0.58f, center = Offset(size.width * 0.66f, size.height * 0.32f)
        )
        drawCircle(
            Brush.radialGradient(listOf(Color(0x4400C8FF), Color.Transparent),
                center = Offset(size.width * 0.10f, size.height * 0.25f), radius = size.minDimension * 0.42f),
            radius = size.minDimension * 0.42f, center = Offset(size.width * 0.10f, size.height * 0.25f)
        )
        drawCircle(
            Brush.radialGradient(listOf(Color(0x33FF3BD4), Color.Transparent),
                center = Offset(size.width * 0.85f, size.height * 0.92f), radius = size.minDimension * 0.46f),
            radius = size.minDimension * 0.46f, center = Offset(size.width * 0.85f, size.height * 0.92f)
        )
    }
}

@Composable
private fun SidePanel(
    now: Date,
    onSettings: () -> Unit,
    onAllApps: () -> Unit,
    onNavigate: () -> Unit,
    onOpenPlayer: () -> Unit,
    onVersion: () -> Unit,
    panelMode: String,
    onTogglePanel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.clip(shape).background(Color(0xCC090A18)).border(1.dp, Color(0x1AFFFFFF), shape)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier.size(44.dp).clip(CircleShape)
                .background(Brush.sweepGradient(listOf(DsViolet, DsCyan, DsMagenta, DsViolet)))
                .clickable { onOpenPlayer() },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(0xFF0A0B1A))
                .border(3.dp, Color(0xFF1B1B36), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, "Плеер", tint = Color(0xFFC4B5FF), modifier = Modifier.size(15.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        SideGlyph(Icons.Default.Settings, "Настройки", onSettings)
        Spacer(Modifier.height(8.dp))
        SideGlyph(Icons.Default.Apps, "Приложения", onAllApps)
        Spacer(Modifier.weight(1f))
        SideGlyph(if (panelMode == "map") Icons.Default.DirectionsCar else Icons.Default.Map,
            if (panelMode == "map") "Авто" else "Карта", onTogglePanel)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2AD8FF), Color(0xFF7B3BFF), Color(0xFFFF44D0))))
                .clickable { onNavigate() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Navigation, "Навигация", tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(
            "v" + com.neondrive.player.BuildConfig.VERSION_NAME,
            color = Color(0xFF6E6C8A), fontSize = 8.sp,
            modifier = Modifier.clickable { onVersion() }.padding(2.dp)
        )
    }
}

@Composable
private fun SideGlyph(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(42.dp).clip(CircleShape).clickable { onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, description, tint = Color(0xFF8F8DAA), modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun SideRow(onSettings: () -> Unit, onAllApps: () -> Unit, onNavigate: () -> Unit, onOpenPlayer: () -> Unit,
                    onVersion: () -> Unit, panelMode: String, onTogglePanel: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Color(0xCC090A18))
            .border(1.dp, Color(0x1AFFFFFF), shape).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
    ) {
        SideGlyph(Icons.Default.Settings, "Настройки", onSettings)
        SideGlyph(Icons.Default.Apps, "Приложения", onAllApps)
        SideGlyph(Icons.Default.MusicNote, "Плеер", onOpenPlayer)
        SideGlyph(if (panelMode == "map") Icons.Default.DirectionsCar else Icons.Default.Map,
            if (panelMode == "map") "Авто" else "Карта", onTogglePanel)
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2AD8FF), Color(0xFF7B3BFF), Color(0xFFFF44D0))))
                .clickable { onNavigate() },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Navigation, "Навигация", tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Text(
            "v" + com.neondrive.player.BuildConfig.VERSION_NAME,
            color = Color(0xFF8F8DAA), fontSize = 10.sp,
            modifier = Modifier.clickable { onVersion() }.padding(4.dp)
        )
    }
}

@Composable
private fun TopStatusBar(now: Date, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val battery = remember(now) {
        runCatching {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        }.getOrDefault(0).let { if (it in 0..100) it else 0 }
    }
    val timeText = remember(now) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(now) }
    val dayText = remember(now) {
        SimpleDateFormat("EE", Locale.forLanguageTag("ru")).format(now).uppercase(Locale.forLanguageTag("ru"))
    }
    Row(modifier, horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Text("$dayText $timeText", color = Color(0xFFD6D4EC), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(14.dp))
        Icon(Icons.Default.Cloud, null, tint = Color(0xFFFFD54A), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(4.dp))
        Text("28°", color = Color(0xFFD6D4EC), fontSize = 12.sp)
        Spacer(Modifier.width(12.dp))
        Icon(Icons.Default.Mic, null, tint = Color(0xFFB8B6D0), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(10.dp))
        Icon(Icons.Default.Bluetooth, null, tint = Color(0xFF56E0A8), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(10.dp))
        Icon(Icons.Default.Wifi, null, tint = Color(0xFFD6D4EC), modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(width = 22.dp, height = 11.dp).clip(RoundedCornerShape(3.dp))
            .border(1.dp, Color(0xFFB8B6D0), RoundedCornerShape(3.dp)).padding(2.dp)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(battery / 100f).clip(RoundedCornerShape(1.dp)).background(Color(0xFFD6D4EC)))
        }
        Spacer(Modifier.width(5.dp))
        Text("$battery", color = Color(0xFFD6D4EC), fontSize = 12.sp)
    }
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
    val shape = RoundedCornerShape(30.dp)
    val innerShape = RoundedCornerShape(28.dp)
    Box(
        modifier.clip(shape)
            .background(Brush.linearGradient(listOf(DsCyan, Color(0xFF5B3BFF), DsMagenta, DsCyan)))
            .padding(2.dp)
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().clip(innerShape).background(Color(0xF00B0A1C))
                .clickable { onOpenPlayer() }
        ) {
            val padH = 16.dp * (maxWidth / 300.dp).coerceIn(0.55f, 1.2f)
            val padV = 14.dp * (maxHeight / 400.dp).coerceIn(0.65f, 1.2f)
            val availW = (maxWidth - padH * 2).coerceAtLeast(80.dp)
            // Все три кнопки всегда помещаются в карточку: масштаб берём по ширине и высоте.
            val widthScale = (availW / 266.dp).coerceIn(0.38f, 1.25f)
            val heightScale = (maxHeight / 340.dp).coerceIn(0.5f, 1.25f)
            val s = minOf(widthScale, heightScale)
            val sideBtn = 68.dp * s
            val playBtn = 82.dp * s
            val sideIcon = 44.dp * s
            val playIcon = 54.dp * s
            val gap = 18.dp * s
            val textScale = (availW / 250.dp).coerceIn(0.7f, 1.15f)
            if (state.albumArt != null) {
                AsyncImage(
                    model = state.albumArt, contentDescription = "Обложка альбома",
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
                )
                Box(Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xE60A0A18), Color(0xB30A0A18), Color(0xF20A0A18)))
                ))
            }
            Column(
                Modifier.fillMaxSize().padding(horizontal = padH, vertical = padV),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Bluetooth, null, tint = Color(0xFFB0B0CC),
                        modifier = Modifier.size(15.dp * textScale))
                    Spacer(Modifier.width(6.dp))
                    Text("Bluetooth 5.1", color = Color(0xFFB0B0CC),
                        fontSize = 11.sp * textScale, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    Icon(Icons.Default.MusicNote, null, tint = Color(0xFFD6D4EC),
                        modifier = Modifier.size(18.dp * textScale))
                }
                Spacer(Modifier.weight(0.75f))
                Text(state.title, color = Color.White, fontSize = 20.sp * textScale,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(2.dp))
                Text(state.artist, color = Color(0xFFA09EB8), fontSize = 13.sp * textScale,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp * heightScale))
                val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF2B2A44))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight()
                        .background(Brush.horizontalGradient(listOf(DsCyan, Color(0xFF7B3BFF)))))
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(sideBtn).clip(CircleShape).clickable(onClick = onPrevious),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.SkipPrevious, "Предыдущий", tint = Color.White,
                            modifier = Modifier.size(sideIcon))
                    }
                    Spacer(Modifier.width(gap))
                    Box(Modifier.size(playBtn).clip(CircleShape).clickable(onClick = onPlayPause),
                        contentAlignment = Alignment.Center) {
                        Icon(if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            "Играть", tint = Color.White, modifier = Modifier.size(playIcon))
                    }
                    Spacer(Modifier.width(gap))
                    Box(Modifier.size(sideBtn).clip(CircleShape).clickable(onClick = onNext),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.SkipNext, "Следующий", tint = Color.White,
                            modifier = Modifier.size(sideIcon))
                    }
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

private fun decodeCarBitmapSampled(path: String, maxDim: Int): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    val w = bounds.outWidth.coerceAtLeast(1)
    val h = bounds.outHeight.coerceAtLeast(1)
    while (maxOf(w / sample, h / sample) > maxDim) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeFile(path, opts)?.asImageBitmap()
}.getOrNull()

@Composable
private fun CarPanel(
    speedKmh: Int?,
    now: Date,
    eqActive: Boolean,
    carFile: File?,
    carRevision: Int,
    carX: Float,
    carY: Float,
    carScale: Float,
    limit: Int?,
    camDistance: Int?,
    navAccess: Boolean,
    gpsLat: Double,
    gpsLon: Double,
    gpsBearing: Float?,
    panelMode: String,
    onTogglePanel: () -> Unit,
    onMoveCar: (Float, Float) -> Unit,
    onScaleCar: (Float) -> Unit,
    onPickCar: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(26.dp)
    val camCtx = LocalContext.current
    var showCamDialog by remember { mutableStateOf(false) }
    var showRouteDialog by remember { mutableStateOf(false) }
    var routeAddress by remember { mutableStateOf("") }
    var routePanelExpanded by remember { mutableStateOf(true) }
    val camDownloading by com.neondrive.player.SpeedCams.downloading.collectAsState()
    val camStatus by com.neondrive.player.SpeedCams.status.collectAsState()
    val camProgress by com.neondrive.player.SpeedCams.progress.collectAsState()
    val camCount by com.neondrive.player.SpeedCams.count.collectAsState()
    val mapDownloading by com.neondrive.player.ui.OfflineMapState.downloading.collectAsState()
    val mapStatus by com.neondrive.player.ui.OfflineMapState.status.collectAsState()
    val mapProgress by com.neondrive.player.ui.OfflineMapState.progress.collectAsState()
    // В РФ допускается +20, но срабатываем на +15 км/ч к лимиту; звук не используем.
    val overSpeed = limit != null && (speedKmh ?: 0) > (limit + 15)
    val routePoints by com.neondrive.player.RouteNav.points.collectAsState()
    val routeDest by com.neondrive.player.RouteNav.destination.collectAsState()
    val nextStep by com.neondrive.player.RouteNav.nextStep.collectAsState()
    val routeRemaining by com.neondrive.player.RouteNav.remainingM.collectAsState()
    val routeActive by com.neondrive.player.RouteNav.active.collectAsState()
    val routeStatus by com.neondrive.player.RouteNav.status.collectAsState()
    val searchResults by com.neondrive.player.RouteNav.searchResults.collectAsState()
    val carBitmap = remember(carFile, carRevision) {
        carFile?.let { decodeCarBitmapSampled(it.absolutePath, 1280) }
    }
    var panelW by remember { mutableStateOf(1f) }
    var panelH by remember { mutableStateOf(1f) }
    val currentCarScale by rememberUpdatedState(carScale)
    Box(
        modifier.clip(shape).background(Color(0xFF0C0A22)).border(1.dp, Color(0x22FFFFFF), shape)
    ) {
        if (panelMode == "car") {
            Box(
                Modifier.fillMaxSize()
                    .onSizeChanged { panelW = it.width.toFloat().coerceAtLeast(1f); panelH = it.height.toFloat().coerceAtLeast(1f) }
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { onPickCar() }) }
                    .pointerInput(panelW, panelH) {
                        var zoomScale = currentCarScale
                        detectTransformGestures { _, pan, zoom, _ ->
                            if (pan.x != 0f || pan.y != 0f) onMoveCar(pan.x / panelW, pan.y / panelH)
                            if (zoom != 1f) {
                                zoomScale = (zoomScale * zoom).coerceIn(0.45f, 2.2f)
                                onScaleCar(zoomScale)
                            }
                        }
                    }
            ) {
                CarScene(speedKmh, eqActive, carBitmap, carX, carY, carScale, Modifier.fillMaxSize())
            }
        } else {
            RadarMap(
                lat = gpsLat.takeIf { it.isFinite() },
                lon = gpsLon.takeIf { it.isFinite() },
                bearing = gpsBearing,
                speedKmh = speedKmh,
                routePoints = routePoints,
                destination = routeDest,
                onLongPress = null,
                modifier = Modifier.fillMaxSize()
            )
            if (!gpsLat.isFinite() || !gpsLon.isFinite()) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 126.dp)
                        .clip(RoundedCornerShape(10.dp)).background(Color(0xAA0D0E23))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text("Ожидание GPS…", color = Color(0xFFB8D7FF), fontSize = 11.sp)
                }
            }
        }
        if (panelMode == "map" && routeActive) {
            if (routePanelExpanded) {
                Column(
                    Modifier.align(Alignment.BottomStart).padding(10.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0xCC0D0E23))
                        .border(1.dp, Color(0x5537D7FF), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    val ns = nextStep
                    Text(ns?.text ?: (routeStatus ?: "Маршрут…"),
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    val rem = routeRemaining
                    if (rem != null) Text("До манёвра: ${if (rem >= 1000) String.format(java.util.Locale.US, "%.1f км", rem / 1000.0) else "$rem м"}",
                        color = Color(0xFF7CFFB2), fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Скрыть", color = Color(0xFFA3A1BE), fontSize = 12.sp,
                            modifier = Modifier.clickable { routePanelExpanded = false }.padding(top = 4.dp))
                        Text("Адрес", color = Color(0xFF00E5FF), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { showRouteDialog = true }.padding(top = 4.dp))
                        Text("Сброс", color = Color(0xFFFF8A80), fontSize = 12.sp,
                            modifier = Modifier.clickable { com.neondrive.player.RouteNav.clear() }.padding(top = 4.dp))
                    }
                }
            } else {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(10.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color(0xCC0D0E23))
                        .border(1.dp, Color(0x5537D7FF), RoundedCornerShape(12.dp))
                        .clickable { routePanelExpanded = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Маршрут", color = Color(0xFF00E5FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else if (panelMode == "map") {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp)
                    .size(44.dp).clip(CircleShape).background(Color(0xCC0D0E23))
                    .border(1.dp, Color(0x6637D7FF), CircleShape)
                    .clickable { showRouteDialog = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Navigation, "Маршрут", tint = Color(0xFF00E5FF), modifier = Modifier.size(22.dp))
            }
        }
        Row(
            Modifier.align(Alignment.TopStart).padding(start = 18.dp, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(106.dp).clip(CircleShape).background(Color(0xFF05060C))
                    .border(2.dp, Color(0x33FFFFFF), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text((speedKmh ?: 0).toString(), color = Color.White,
                        fontSize = 43.sp, fontWeight = FontWeight.Black, lineHeight = 42.sp)
                    Text("км/ч", color = Color(0xFFA0A0B8), fontSize = 13.sp)
                }
            }
            if (limit != null || camDistance != null) {
                val over = overSpeed
                Box(
                    Modifier.size(92.dp).offset(x = (-18).dp).clip(CircleShape)
                        .background(if (over) Color(0xFFE53935) else Color.White)
                        .border(5.dp, Color(0xFFE53935), CircleShape)
                        .clickable { showCamDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        if (limit != null) {
                            Text(limit.toString(), color = if (over) Color.White else Color(0xFF101018),
                                fontSize = if (camDistance != null) 29.sp else 35.sp,
                                lineHeight = if (camDistance != null) 29.sp else 35.sp,
                                fontWeight = FontWeight.Bold)
                        }
                        if (camDistance != null) {
                            Text("камера",
                                color = if (over) Color.White else Color(0xFFB00020),
                                fontSize = 11.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, textAlign = TextAlign.Center)
                            Text("$camDistance м",
                                color = if (over) Color.White else Color(0xFF101018),
                                fontSize = 14.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
        run {
            val clockText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
            val ru = Locale.forLanguageTag("ru-RU")
            val dow = SimpleDateFormat("EEE", ru).format(now).replaceFirstChar { it.uppercase() }
            val day = SimpleDateFormat("d", ru).format(now)
            val month = SimpleDateFormat("MMM", ru).format(now).replace(".", "")
            val year = SimpleDateFormat("yyyy", ru).format(now)
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 20.dp),
                horizontalAlignment = Alignment.End
            ) {
                Box {
                    Text(
                        clockText,
                        color = Color.Black, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                        style = androidx.compose.ui.text.TextStyle(
                            drawStyle = Stroke(width = 9f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                        )
                    )
                    Text(
                        clockText,
                        color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold
                    )
                }
                Box {
                    Text(
                        "$dow · $day $month $year",
                        color = Color.Black,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(
                            drawStyle = Stroke(width = 5f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                        )
                    )
                    Text(
                        "$dow · $day $month $year",
                        color = Color(0xFFF0EDFF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 12.sp,
                        maxLines = 1
                    )
                }
            }
        }
        val navActive by com.neondrive.player.NavState.activeFlow.collectAsState()
        if (!navAccess && !navActive) {
            val ctx = LocalContext.current
            Text(
                "Включите доступ к уведомлениям для навигации",
                color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xCCB00020))
                    .clickable {
                        runCatching {
                            ctx.startActivity(
                                Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
        if (navActive) {
            val ang by com.neondrive.player.NavState.angleFlow.collectAsState()
            val dst by com.neondrive.player.NavState.distance.collectAsState()
            val st by com.neondrive.player.NavState.street.collectAsState()
            val navHint by com.neondrive.player.NavState.hint.collectAsState()
            Column(Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                val navIcon by com.neondrive.player.NavState.icon.collectAsState()
                val iconBitmap = remember(navIcon) { navIcon?.asImageBitmap() }
                if (iconBitmap != null) {
                    Image(
                        bitmap = iconBitmap,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color(0xFF00D8FF)),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(58.dp)
                    )
                } else {
                    NavArrow(ang)
                }
                val hintText = navHint.orEmpty()
                if (hintText.isNotBlank()) {
                    Text(hintText, color = Color.White, fontSize = 13.sp, lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 2.dp)
                            .background(Color(0xCC05060C), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp))
                }
                val dstText = dst.orEmpty()
                if (dstText.isNotBlank()) {
                    Text(dstText, color = Color(0xFF00E5FF), fontSize = 19.sp, lineHeight = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 2.dp)
                            .background(Color(0xCC05060C), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp))
                }
                val streetText = st.orEmpty()
                if (streetText.isNotBlank()) {
                    Text(streetText, color = Color.White, fontSize = 14.sp, lineHeight = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 3.dp).widthIn(max = 240.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xEE05060C))
                            .border(1.dp, Color(0x6600D8FF), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 4.dp))
                }
            }
        }
        if (showRouteDialog) {
            AlertDialog(
                onDismissRequest = { showRouteDialog = false },
                containerColor = Color(0xFF0D0E23),
                title = { Text("Маршрут", color = Color.White, fontWeight = FontWeight.Bold) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("Введите адрес назначения", color = Color(0xFFD7D4EC), fontSize = 13.sp)
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.OutlinedTextField(
                            value = routeAddress,
                            onValueChange = { routeAddress = it },
                            singleLine = true,
                            label = { Text("Адрес") }
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                val fromLat = gpsLat
                                val fromLon = gpsLon
                                if (fromLat.isFinite() && fromLon.isFinite()) {
                                    com.neondrive.player.RouteNav.searchAddress(camCtx, routeAddress, fromLat, fromLon)
                                } else {
                                    com.neondrive.player.RouteNav.status.value = "Нет GPS-позиции"
                                }
                            }) { Text("Найти", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold) }
                        }
                        if (routeStatus != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(routeStatus ?: "", color = Color(0xFF7CFFB2), fontSize = 12.sp)
                        }
                        if (searchResults.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text("Варианты:", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            searchResults.forEach { r ->
                                Box(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color(0xFF171A33))
                                        .clickable {
                                            val fromLat = gpsLat
                                            val fromLon = gpsLon
                                            if (fromLat.isFinite() && fromLon.isFinite()) {
                                                com.neondrive.player.RouteNav.chooseSearchResult(camCtx, r, fromLat, fromLon)
                                                showRouteDialog = false
                                            }
                                        }
                                        .padding(10.dp)
                                ) {
                                    Text(r.title, color = Color(0xFFD7D4EC), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { showRouteDialog = false }) { Text("Закрыть", color = Color(0xFFA3A1BE)) }
                }
            )
        }
        if (showCamDialog) {
            AlertDialog(
                onDismissRequest = { if (!camDownloading && !mapDownloading) showCamDialog = false },
                containerColor = Color(0xFF0D0E23),
                title = {
                    Text("Камеры и офлайн-карта", color = Color.White, fontWeight = FontWeight.Bold)
                },
                text = {
                    Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                        Text("В базе: $camCount камер", color = Color(0xFF00E5FF),
                            fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            camStatus ?: "Скачайте базу камер для офлайн-работы антирадара.",
                            color = Color(0xFFD7D4EC), fontSize = 13.sp, lineHeight = 17.sp
                        )
                        if (camDownloading) {
                            Spacer(Modifier.height(10.dp))
                            val pct = (camProgress ?: 0).coerceIn(0, 100)
                            Box(
                                Modifier.fillMaxWidth().height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                            ) {
                                if (pct > 0) {
                                    Box(
                                        Modifier.fillMaxWidth(pct / 100f).fillMaxHeight()
                                            .background(Brush.horizontalGradient(listOf(Color(0xFF00E5FF), Color(0xFF7B3BFF))))
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("Прогресс камер: $pct%", color = Color(0xFF00E5FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Spacer(Modifier.height(14.dp))
                        Text("Офлайн-карта (район/регион)", color = Color(0xFF7CFFB2),
                            fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            mapStatus ?: "Скачайте карту вокруг текущей позиции (≈12 км, зум 12–16), чтобы она открывалась без интернета.",
                            color = Color(0xFFD7D4EC), fontSize = 13.sp, lineHeight = 17.sp
                        )
                        if (mapDownloading) {
                            Spacer(Modifier.height(10.dp))
                            val pct = (mapProgress ?: 0).coerceIn(0, 100)
                            Box(
                                Modifier.fillMaxWidth().height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.White.copy(alpha = 0.12f))
                            ) {
                                if (pct > 0) {
                                    Box(
                                        Modifier.fillMaxWidth(pct / 100f).fillMaxHeight()
                                            .background(Brush.horizontalGradient(listOf(Color(0xFF7CFFB2), Color(0xFF00E5FF))))
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text("Прогресс карты: $pct%", color = Color(0xFF7CFFB2), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Скачать вокруг GPS:", color = Color(0xFFD7D4EC), fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(10 to "10 км", 25 to "25 км", 50 to "50 км").forEach { (km, label) ->
                                TextButton(
                                    onClick = {
                                        val lat = gpsLat
                                        val lon = gpsLon
                                        if (lat.isFinite() && lon.isFinite()) {
                                            com.neondrive.player.ui.OfflineMapState.downloadAround(lat, lon, km.toDouble())
                                        } else {
                                            com.neondrive.player.ui.OfflineMapState.status.value = "Нет GPS-позиции"
                                        }
                                    },
                                    enabled = !mapDownloading
                                ) {
                                    Text(label, color = if (mapDownloading) Color(0xFF8F8CA8) else Color(0xFF7CFFB2),
                                        fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(if (gpsLat.isFinite() && gpsLon.isFinite()) "Или регион (ближайшие по GPS сверху):" else "Или скачать регион:", color = Color(0xFFD7D4EC), fontSize = 12.sp)
                        val sortedRegions = if (gpsLat.isFinite() && gpsLon.isFinite()) {
                            com.neondrive.player.ui.OfflineMapState.regions.sortedBy { r ->
                                val cLat = (r.north + r.south) / 2.0
                                val cLon = (r.east + r.west) / 2.0
                                kotlin.math.hypot((cLat - gpsLat) * 111.0, (cLon - gpsLon) * 111.0 * kotlin.math.cos(Math.toRadians(gpsLat)))
                            }
                        } else com.neondrive.player.ui.OfflineMapState.regions
                        sortedRegions.forEach { region ->
                            TextButton(
                                onClick = { com.neondrive.player.ui.OfflineMapState.downloadRegion(region) },
                                enabled = !mapDownloading
                            ) {
                                Text(region.name, color = if (mapDownloading) Color(0xFF8F8CA8) else Color(0xFF7CFFB2),
                                    fontSize = 12.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { com.neondrive.player.SpeedCams.download(camCtx) },
                        enabled = !camDownloading
                    ) {
                        Text(
                            if (camDownloading) "Загрузка… ${camProgress ?: 0}%" else if (camCount > 1) "Обновить камеры" else "Скачать камеры",
                            color = if (camDownloading) Color(0xFF8F8CA8) else Color(0xFF00E5FF),
                            fontWeight = FontWeight.Bold
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showCamDialog = false }, enabled = !camDownloading && !mapDownloading) {
                        Text("Закрыть", color = Color(0xFFA3A1BE))
                    }
                }
            )
        }
    }
}

@Composable
private fun HexGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = min(size.width, size.height) / 2f
        val path = Path()
        for (i in 0 until 6) {
            val a = Math.toRadians(60.0 * i - 30.0)
            val x = cx + (r * kotlin.math.cos(a)).toFloat()
            val y = cy + (r * kotlin.math.sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, Color.White, style = Stroke(width = 2.2f))
        drawCircle(Color.White, radius = r * 0.24f, center = Offset(cx, cy), style = Stroke(width = 2.2f))
    }
}

@Composable
private fun NavArrow(angleDeg: Float) {
    var target by remember { mutableFloatStateOf(angleDeg) }
    LaunchedEffect(angleDeg) {
        var t = angleDeg
        while (t - target > 180f) t -= 360f
        while (t - target < -180f) t += 360f
        target = t
    }
    val angle by animateFloatAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        label = "navArrowAngle"
    )
    Canvas(Modifier.width(60.dp).height(68.dp)) {
        val w = size.width
        val h = size.height
        val stemW = w * 0.34f
        val hingeY = h * 0.55f
        val tint = Color(0xFF00D8FF)
        drawRect(tint, Offset(w / 2 - stemW / 2, hingeY), Size(stemW, h - hingeY))
        drawCircle(tint, stemW / 2f, Offset(w / 2, hingeY))
        rotate(angle, pivot = Offset(w / 2, hingeY)) {
            val headY = h * 0.28f
            val path = Path().apply {
                moveTo(w / 2 - stemW / 2, hingeY + stemW * 0.35f)
                lineTo(w / 2 - stemW / 2, headY)
                lineTo(w * 0.06f, headY)
                lineTo(w / 2, 0f)
                lineTo(w * 0.94f, headY)
                lineTo(w / 2 + stemW / 2, headY)
                lineTo(w / 2 + stemW / 2, hingeY + stemW * 0.35f)
                close()
            }
            drawPath(path, tint)
        }
    }
}

@Composable
private fun CarScene(
    speedKmh: Int?,
    eqActive: Boolean,
    carBitmap: ImageBitmap?,
    carX: Float,
    carY: Float,
    carScale: Float,
    modifier: Modifier = Modifier
) {
    val animatedScale = carScale
    var phase by remember { mutableStateOf(0f) }
    val currentSpeed by rememberUpdatedState(speedKmh ?: 0)
    // Кадровый цикл живёт только во время движения: на стоянке не будим GPU/CPU лишними кадрами.
    val moving = (speedKmh ?: 0) >= 2
    LaunchedEffect(moving) {
        if (!moving) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (last != 0L) {
                    val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    // Дорога едет только когда машина реально движется (>= 2 км/ч)
                    // и тем быстрее, чем выше скорость; на месте — полностью стоит.
                    val v = currentSpeed
                    phase += dt * (v / 12f).coerceIn(0.35f, 7f)
                    if (phase > 10000f) phase -= 1000f
                }
                last = now
            }
        }
    }
    val eqTransition = rememberInfiniteTransition(label = "sideEq")
    val eqPhaseAnim by eqTransition.animateFloat(
        initialValue = 0f, targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "sideEqPhase"
    )
    // Когда эквалайзер не активен, не читаем анимированное состояние — Canvas не перерисовывается вхолостую.
    val eqPhase = if (eqActive) eqPhaseAnim else 0f
    var sideLevels by remember { mutableStateOf(FloatArray(6)) }
    LaunchedEffect(eqActive) {
        if (!eqActive) {
            sideLevels = FloatArray(6)
            return@LaunchedEffect
        }
        while (true) {
            val snap = runCatching { PlayerHolder.spectrum.snapshot() }.getOrNull()
            val out = FloatArray(6)
            if (snap != null && snap.isNotEmpty()) {
                for (i in 0 until 6) {
                    val lo = i * snap.size / 6
                    val hi = ((i + 1) * snap.size / 6).coerceAtMost(snap.size)
                    var m = 0f
                    for (k in lo until hi) if (snap[k] > m) m = snap[k]
                    out[i] = m
                }
            }
            sideLevels = out
            delay(60)
        }
    }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val horizon = h * 0.46f
        val rainbow = listOf(
            Color(0xFF00E5FF), Color(0xFF7C4DFF), Color(0xFFFF2BD6),
            Color(0xFFFFD54F), Color(0xFF00FFA3), Color(0xFFFF6D3A)
        )
        drawRect(Brush.verticalGradient(listOf(Color(0xFF0A0820), Color(0xFF1C0D42), Color(0xFF0B0920)),
            startY = 0f, endY = h))
        drawCircle(
            Brush.radialGradient(listOf(Color(0xAA8A3AFF), Color(0x552B6BFF), Color.Transparent),
                center = Offset(cx, horizon), radius = w * 0.55f),
            radius = w * 0.55f, center = Offset(cx, horizon)
        )
        drawCircle(
            Brush.radialGradient(listOf(Color(0x66FF4BD8), Color.Transparent),
                center = Offset(cx, horizon), radius = w * 0.34f),
            radius = w * 0.34f, center = Offset(cx, horizon)
        )
        drawLine(
            Brush.horizontalGradient(listOf(
                Color.Transparent, Color(0xFF00E5FF), Color(0xFFFF2BD6),
                Color(0xFFFFD54F), Color(0xFF00FFA3), Color.Transparent
            )),
            Offset(0f, horizon), Offset(w, horizon), strokeWidth = 3f
        )
        val smallDash = PathEffect.dashPathEffect(floatArrayOf(4f, 10f), 0f)
        val gridShift = phase % 1f
        for (i in 0 until 12) {
            val t = ((i + gridShift) / 12f).coerceIn(0f, 1f)
            val y = horizon + (h - horizon) * (t * t)
            val hue = ((phase * 48f) + i * 31f) % 360f
            drawLine(
                Color.hsv(hue, 0.88f, 1f).copy(alpha = 0.10f + 0.50f * t),
                Offset(0f, y), Offset(w, y),
                strokeWidth = 1.3f + 1.4f * t, pathEffect = smallDash
            )
        }
        val radialDash = PathEffect.dashPathEffect(floatArrayOf(5f, 14f), -phase * 90f)
        for (i in -12..12) {
            val bx = cx + i * w * 0.085f
            val hue = (((i * 29f) + phase * 36f) % 360f + 360f) % 360f
            drawLine(
                Color.hsv(hue, 0.85f, 1f).copy(alpha = 0.26f),
                Offset(cx, horizon), Offset(bx, h),
                strokeWidth = 1.2f, pathEffect = radialDash
            )
        }
        val roadTopW = w * 0.035f
        val roadBottomW = w * 0.62f
        // Области слева и справа от линий дороги — эквалайзер рисуется только в них.
        val leftOutside = Path().apply {
            moveTo(0f, 0f)
            lineTo(cx - roadTopW, 0f)
            lineTo(cx - roadTopW, horizon)
            lineTo(cx - roadBottomW, h)
            lineTo(0f, h)
            close()
        }
        val rightOutside = Path().apply {
            moveTo(w, 0f)
            lineTo(cx + roadTopW, 0f)
            lineTo(cx + roadTopW, horizon)
            lineTo(cx + roadBottomW, h)
            lineTo(w, h)
            close()
        }
        val pad = 8.dp.toPx()
        val eqWidth = 42.dp.toPx()
        val bottomPad = 32.dp.toPx()
        clipPath(leftOutside) {
            drawSideEq(pad, 134.dp.toPx(), h - bottomPad, eqWidth, eqActive, sideLevels, eqPhase)
        }
        clipPath(rightOutside) {
            drawSideEq(w - pad - eqWidth, 76.dp.toPx(), h - bottomPad, eqWidth, eqActive, sideLevels, eqPhase)
        }
        val road = Path().apply {
            moveTo(cx - roadTopW, horizon)
            lineTo(cx + roadTopW, horizon)
            lineTo(cx + roadBottomW, h)
            lineTo(cx - roadBottomW, h)
            close()
        }
        drawPath(road, Brush.verticalGradient(listOf(Color(0xFF2A1B55), Color(0xFF17112E), Color(0xFF0C0A1C)),
            startY = horizon, endY = h))
        // Бегущие разноцветные полосы поперёк дороги — хорошо видно движение.
        for (k in 0 until 6) {
            val t = ((k + phase * 0.35f) % 6f) / 6f
            val y = horizon + (h - horizon) * (t * t)
            val half = roadTopW + (roadBottomW - roadTopW) * ((y - horizon) / (h - horizon)).coerceIn(0f, 1f)
            val hue = (phase * 45f + k * 60f) % 360f
            drawLine(
                Color.hsv(hue, 0.9f, 1f).copy(alpha = 0.16f + 0.40f * t),
                Offset(cx - half, y), Offset(cx + half, y),
                strokeWidth = 2f + 3.5f * t, pathEffect = smallDash
            )
        }
        // Боковые линии дороги: радужное свечение + бегущие яркие штрихи.
        val edgeDash = PathEffect.dashPathEffect(floatArrayOf(26f, 34f), -phase * 230f)
        val edgeGlow = Brush.verticalGradient(rainbow.map { it.copy(alpha = 0.34f) }, startY = horizon, endY = h)
        val edgeBase = Brush.verticalGradient(rainbow.map { it.copy(alpha = 0.58f) }, startY = horizon, endY = h)
        val edgeBright = Brush.verticalGradient(rainbow, startY = horizon, endY = h)
        for (side in listOf(-1f, 1f)) {
            val top = Offset(cx + side * roadTopW, horizon)
            val bottom = Offset(cx + side * roadBottomW, h)
            drawLine(edgeGlow, top, bottom, strokeWidth = 18f, cap = StrokeCap.Round)
            drawLine(edgeBase, top, bottom, strokeWidth = 5f, cap = StrokeCap.Round)
            drawLine(edgeBright, top, bottom, strokeWidth = 7.5f, cap = StrokeCap.Round, pathEffect = edgeDash)
        }
        // Пунктирные линии между полосами.
        val laneDash = PathEffect.dashPathEffect(floatArrayOf(10f, 30f), -phase * 150f)
        val laneBrush = Brush.verticalGradient(rainbow.reversed().map { it.copy(alpha = 0.62f) }, startY = horizon, endY = h)
        for (side in listOf(-1f, 1f)) {
            drawLine(
                laneBrush,
                Offset(cx + side * roadTopW * 0.55f, horizon),
                Offset(cx + side * roadBottomW * 0.55f, h),
                strokeWidth = 3f, cap = StrokeCap.Round, pathEffect = laneDash
            )
        }
        // Центральная линия: многоцветные бегущие штрихи.
        val centerDash = PathEffect.dashPathEffect(floatArrayOf(16f, 28f), -phase * 190f)
        val centerGlow = Brush.verticalGradient(rainbow.map { it.copy(alpha = 0.32f) }, startY = horizon, endY = h)
        val centerBrush = Brush.verticalGradient(rainbow.reversed(), startY = horizon, endY = h)
        drawLine(centerGlow, Offset(cx, horizon), Offset(cx, h),
            strokeWidth = 11f, cap = StrokeCap.Round, pathEffect = centerDash)
        drawLine(centerBrush, Offset(cx, horizon), Offset(cx, h),
            strokeWidth = 5.5f, cap = StrokeCap.Round, pathEffect = centerDash)
        val carCx = cx + carX * w
        val bottom = h * 0.86f + carY * h
        if (carBitmap != null) {
            val targetW = w * 0.44f * animatedScale
            val scale = targetW / carBitmap.width
            val targetH = carBitmap.height * scale
            drawImage(
                image = carBitmap,
                dstOffset = IntOffset((carCx - targetW / 2f).toInt(), (bottom - targetH).toInt()),
                dstSize = IntSize(targetW.toInt(), targetH.toInt())
            )
        } else {
            drawCarRear(carCx, bottom, w, h, animatedScale)
        }
    }
}

private fun DrawScope.drawSideEq(
    startX: Float,
    topY: Float,
    endY: Float,
    totalW: Float,
    active: Boolean,
    levels: FloatArray,
    phase: Float
) {
    if (!active) return
    val bars = 6
    val gap = totalW * 0.14f
    val bw = (totalW - gap * (bars - 1)) / bars
    val height = (endY - topY).coerceAtLeast(1f)
    val cells = 12
    val cellGap = height * 0.012f
    val unit = (height - cellGap * (cells - 1)) / cells
    for (i in 0 until bars) {
        val live = levels.getOrElse(i) { 0f }.coerceIn(0f, 1f)
        val wave = 0.18f + 0.55f * abs(sin(phase * (0.7f + i * 0.08f) + i * 0.9f))
        val v = maxOf(wave, live * 1.15f).coerceIn(0f, 1f)
        val filled = (v * cells + 0.3f).toInt().coerceIn(1, cells)
        for (c in 0 until filled) {
            val y = endY - (c + 1) * (unit + cellGap)
            val hue = ((c * 26f + i * 14f + phase * 22f) % 360f + 360f) % 360f
            drawRoundRect(
                color = Color.hsv(hue, 0.78f, 1f).copy(alpha = 0.45f + 0.55f * (c + 1f) / cells),
                topLeft = Offset(startX + i * (bw + gap), y),
                size = Size(bw, unit),
                cornerRadius = CornerRadius(unit / 2.4f, unit / 2.4f)
            )
        }
    }
}

private fun DrawScope.drawCarRear(carCx: Float, bottom: Float, w: Float, h: Float, scale: Float = 1f) {
    val carW = w * 0.44f * scale
    val carH = h * 0.40f * scale
    val left = carCx - carW / 2f
    val right = carCx + carW / 2f
    val top = bottom - carH
    drawOval(Color(0x99000000), topLeft = Offset(left - carW * 0.06f, bottom - carH * 0.10f),
        size = Size(carW * 1.12f, carH * 0.22f))
    val body = Path().apply {
        moveTo(left + carW * 0.06f, bottom - carH * 0.10f)
        lineTo(left + carW * 0.015f, bottom - carH * 0.42f)
        quadraticBezierTo(left + carW * 0.02f, bottom - carH * 0.58f, left + carW * 0.15f, bottom - carH * 0.63f)
        lineTo(left + carW * 0.24f, top + carH * 0.07f)
        quadraticBezierTo(carCx, top - carH * 0.02f, right - carW * 0.24f, top + carH * 0.07f)
        lineTo(right - carW * 0.15f, bottom - carH * 0.63f)
        quadraticBezierTo(right - carW * 0.02f, bottom - carH * 0.58f, right - carW * 0.015f, bottom - carH * 0.42f)
        lineTo(right - carW * 0.06f, bottom - carH * 0.10f)
        quadraticBezierTo(carCx, bottom + carH * 0.02f, left + carW * 0.06f, bottom - carH * 0.10f)
        close()
    }
    drawPath(body, Brush.verticalGradient(listOf(Color(0xFF3A315E), Color(0xFF1A1730), Color(0xFF090814)),
        startY = top, endY = bottom))
    drawLine(Color(0x44D6C8FF), Offset(left + carW * 0.24f, top + carH * 0.07f),
        Offset(right - carW * 0.24f, top + carH * 0.07f), strokeWidth = 2f)
    val winLeft = carCx - carW * 0.24f
    val winTop = top + carH * 0.10f
    val winW = carW * 0.48f
    val winH = carH * 0.17f
    drawRoundRect(
        Brush.verticalGradient(listOf(Color(0xFF1B2150), Color(0xFF0B0E22)), startY = winTop, endY = winTop + winH),
        topLeft = Offset(winLeft, winTop), size = Size(winW, winH), cornerRadius = CornerRadius(carH * 0.035f)
    )
    for (i in 1..5) {
        val x = winLeft + winW * i / 6f
        drawLine(Color(0x33A6B8FF), Offset(x, winTop + winH * 0.18f), Offset(x, winTop + winH * 0.82f),
            strokeWidth = 1.2f)
    }
    val lightY = bottom - carH * 0.40f
    val lightLeft = left + carW * 0.06f
    val lightRight = right - carW * 0.06f
    drawRoundRect(Color(0x55FF1F4F), topLeft = Offset(lightLeft, lightY - carH * 0.025f),
        size = Size(lightRight - lightLeft, carH * 0.065f), cornerRadius = CornerRadius(carH * 0.03f))
    drawRoundRect(
        Brush.horizontalGradient(listOf(Color(0xFFFF2348), Color(0xFFFF6A7C), Color(0xFFFF2348))),
        topLeft = Offset(lightLeft, lightY), size = Size(lightRight - lightLeft, carH * 0.022f),
        cornerRadius = CornerRadius(carH * 0.012f)
    )
    drawCircle(Color(0xFFFFD0D8), radius = carH * 0.014f, center = Offset(lightLeft + carW * 0.02f, lightY + carH * 0.011f))
    drawCircle(Color(0xFFFFD0D8), radius = carH * 0.014f, center = Offset(lightRight - carW * 0.02f, lightY + carH * 0.011f))
    drawRoundRect(Color(0xFF0B0A1A), topLeft = Offset(left + carW * 0.04f, bottom - carH * 0.20f),
        size = Size(carW * 0.92f, carH * 0.12f), cornerRadius = CornerRadius(carH * 0.04f))
    for (sx in listOf(-0.30f, 0.22f)) {
        drawOval(Color(0xFF3A3850), topLeft = Offset(carCx + carW * sx, bottom - carH * 0.075f),
            size = Size(carW * 0.08f, carH * 0.035f))
    }
    val plateW = carW * 0.20f
    val plateH = carH * 0.065f
    val plateLeft = carCx - plateW / 2f
    val plateTop = bottom - carH * 0.185f
    drawRoundRect(Color(0xFF16142A), topLeft = Offset(plateLeft, plateTop), size = Size(plateW, plateH),
        cornerRadius = CornerRadius(plateH * 0.25f))
    val paint = android.graphics.Paint().apply {
        color = android.graphics.Color.argb(215, 225, 225, 245)
        textSize = plateH * 0.72f
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    drawContext.canvas.nativeCanvas.drawText("NEON", carCx, plateTop + plateH * 0.80f, paint)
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
    Column(
        modifier.clip(shape).background(DsPanel2).border(1.dp, Color(0x1AFFFFFF), shape)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text("Application", color = DsTextDim, fontSize = 10.sp, lineHeight = 12.sp)
        Spacer(Modifier.height(1.dp))
        LazyRow(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            item {
                val info = remember(radioPkg) { radioPkg?.let { appLabelIcon(ctx, it) } }
                AppTile(
                    label = if (radioPkg == null) "Teyes Radio" else shortLabel(radioPkg, info?.first),
                    bitmap = info?.second,
                    vector = Icons.Default.Radio,
                    placeholder = Brush.linearGradient(listOf(Color(0xFF41E0FF), Color(0xFF7B5CFF))),
                    onClick = { if (radioPkg == null) onPickRadio() else launchPackage(ctx, radioPkg) },
                    onLongClick = onPickRadio
                )
            }
            items(shortcuts, key = { it }) { pkg ->
                val info = remember(pkg) { appLabelIcon(ctx, pkg) }
                AppTile(
                    label = shortLabel(pkg, info?.first),
                    bitmap = info?.second,
                    vector = iconForPkg(pkg),
                    placeholder = placeholderForPkg(pkg),
                    onClick = { launchPackage(ctx, pkg) },
                    onLongClick = { onRemove(pkg) }
                )
            }
            item {
                AppTile(
                    label = "Add", bitmap = null, vector = Icons.Default.Add,
                    placeholder = Brush.linearGradient(listOf(Color(0x22FFFFFF), Color(0x22FFFFFF))),
                    outlined = true,
                    onClick = onAdd, onLongClick = onAdd
                )
            }
        }
    }
}

private fun shortLabel(pkg: String, fallback: String?): String = when {
    pkg.contains("yandex", true) -> "Yandex"
    pkg.contains("youtube", true) -> "Youtube"
    pkg.contains("chrome", true) -> "Google"
    else -> fallback ?: prettyName(pkg)
}

private fun prettyName(pkg: String): String = when {
    pkg.contains("yandex", true) -> "Yandex"
    pkg.contains("youtube", true) -> "Youtube"
    pkg.contains("chrome", true) -> "Google"
    else -> pkg.substringAfterLast(".").replaceFirstChar { it.uppercase() }.take(10)
}

private fun iconForPkg(pkg: String): ImageVector = when {
    pkg.contains("yandex", true) -> Icons.Default.Navigation
    pkg.contains("youtube", true) -> Icons.Default.PlayArrow
    pkg.contains("chrome", true) -> Icons.Default.Public
    else -> Icons.Default.Apps
}

private fun placeholderForPkg(pkg: String): Brush = when {
    pkg.contains("yandex", true) -> Brush.linearGradient(listOf(Color(0xFFFFE259), Color(0xFFFFB300)))
    pkg.contains("youtube", true) -> Brush.linearGradient(listOf(Color(0xFFFF4B4B), Color(0xFFD50000)))
    pkg.contains("chrome", true) -> Brush.linearGradient(listOf(Color(0xFF4285F4), Color(0xFF34A853), Color(0xFFFBBC05), Color(0xFFEA4335)))
    else -> Brush.linearGradient(listOf(Color(0xFF4A4A6A), Color(0xFF2A2A44)))
}

@Composable
private fun AppTile(
    label: String,
    bitmap: ImageBitmap?,
    vector: ImageVector,
    placeholder: Brush,
    outlined: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        Modifier.width(88.dp).pointerInput(Unit) {
            detectTapGestures(onTap = { onClick() }, onLongPress = { onLongClick() })
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = label, modifier = Modifier.size(54.dp))
        } else {
            val tileMod = Modifier.size(54.dp).clip(RoundedCornerShape(15.dp)).background(placeholder).let {
                if (outlined) it.border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(15.dp)) else it
            }
            Box(tileMod, contentAlignment = Alignment.Center) {
                Icon(vector, contentDescription = label,
                    tint = if (outlined) Color(0xFFD6D4EC) else Color.White,
                    modifier = Modifier.size(if (outlined) 27.dp else 31.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color(0xFFB8B6D0), fontSize = 11.sp, lineHeight = 13.sp,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun RadioCard(
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(22.dp)
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("neon", Context.MODE_PRIVATE) }
    val defaultStations = com.neondrive.player.player.RadioStations.list
    fun loadStations(): List<com.neondrive.player.player.RadioStation> {
        val raw = prefs.getString("radio_custom", null) ?: return defaultStations
        val custom = raw.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 2) null else {
                val freq = p[0].trim()
                val name = p[1].trim().ifEmpty { "$freq FM" }
                val logo = p.getOrNull(2)?.trim().orEmpty()
                val short = name.take(2).uppercase()
                com.neondrive.player.player.RadioStation(freq, name, logo, short, 0xFF00B8D4, 0xFF7B3BFF)
            }
        }.filter { it.freq.toDoubleOrNull() != null }
        return if (custom.isEmpty()) defaultStations else (defaultStations + custom).distinctBy { it.freq }
    }
    var stations by remember { mutableStateOf(loadStations()) }
    fun saveCustomStations(list: List<com.neondrive.player.player.RadioStation>) {
        val customs = list.filter { c -> defaultStations.none { it.freq == c.freq } }
        val raw = customs.joinToString("\n") { "${it.freq}|${it.name}|${it.logoUrl}" }
        prefs.edit().putString("radio_custom", raw).apply()
    }
    val initial = remember { prefs.getInt("radio_idx", 0).coerceIn(0, (stations.size - 1).coerceAtLeast(0)) }
    val pagerState = rememberPagerState(initialPage = initial, pageCount = { stations.size })
    val scope = rememberCoroutineScope()
    var iconVersion by remember { mutableStateOf(0) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var manualFreq by remember { mutableStateOf("") }
    val iconPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            val st = stations[pagerState.currentPage]
            runCatching {
                val dest = File(ctx.filesDir, "radio_icons/${st.freq}.png")
                dest.parentFile?.mkdirs()
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
            iconVersion++
        }
    }
    var radioOn by remember { mutableStateOf(false) }
    var firstSettle by remember { mutableStateOf(true) }
    var lastPage by remember { mutableStateOf(initial) }
    val failText = "Радио модуль магнитолы не найден"
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            if (page in stations.indices) {
                prefs.edit().putInt("radio_idx", page).apply()
                if (firstSettle) {
                    firstSettle = false
                    lastPage = page
                } else if (page != lastPage) {
                    val prev = lastPage
                    lastPage = page
                    val ok = if (com.neondrive.player.RadioModule.tunesDirectly(ctx)) {
                        com.neondrive.player.RadioModule.tune(ctx, stations[page].freq.toDouble())
                    } else {
                        val forward = ((page - prev + stations.size) % stations.size) <= stations.size / 2
                        if (forward) com.neondrive.player.RadioModule.next(ctx)
                        else com.neondrive.player.RadioModule.previous(ctx)
                    }
                    radioOn = ok
                    if (!ok) android.widget.Toast.makeText(ctx, failText, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    Row(
        modifier.clip(shape).background(DsPanel2).border(1.dp, Color(0x1AFFFFFF), shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RadioCtrlButton(Icons.Default.SkipPrevious, "Предыдущая станция", onClick = {
                val target = (pagerState.currentPage - 1 + stations.size) % stations.size
                scope.launch { pagerState.animateScrollToPage(target) }
            }, size = 47.dp, iconSize = 30.dp)
            RadioCtrlButton(
                if (radioOn) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (radioOn) "Выключить радио" else "Включить радио",
                onClick = {
                    val ok = if (radioOn) {
                        radioOn = false
                        com.neondrive.player.RadioModule.pause(ctx)
                    } else {
                        com.neondrive.player.RadioModule.play(ctx, stations[pagerState.currentPage].freq.toDouble()).also { radioOn = it }
                    }
                    if (!ok) android.widget.Toast.makeText(ctx, failText, android.widget.Toast.LENGTH_SHORT).show()
                },
                size = 47.dp, iconSize = 28.dp, active = radioOn
            )
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxHeight(),
            pageSpacing = 8.dp
        ) { page ->
            val st = stations[page]
            val current = page == pagerState.currentPage
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                    .background(
                        if (current) Brush.linearGradient(
                            listOf(Color(st.color1).copy(alpha = 0.85f), Color(st.color2).copy(alpha = 0.60f))
                        ) else Brush.linearGradient(
                            listOf(Color(0x24FFFFFF), Color(0x14FFFFFF))
                        )
                    )
                    .border(
                        1.dp,
                        if (current) Color(0xCC00D8FF) else Color(0x33FFFFFF),
                        RoundedCornerShape(14.dp)
                    )
                    .pointerInput(Unit) {
                        detectTapGestures(onLongPress = { iconPicker.launch("image/*") })
                    },
                contentAlignment = Alignment.Center
            ) {
                val iconFile = remember(st.logoUrl, iconVersion) {
                    File(ctx.filesDir, "radio_icons/${st.freq}.png").takeIf { it.exists() }
                }
                LaunchedEffect(st.logoUrl, st.freq) {
                    val dest = File(ctx.filesDir, "radio_icons/${st.freq}.png")
                    if (!dest.exists() && st.logoUrl.isNotEmpty()) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching {
                                val conn = java.net.URL(st.logoUrl).openConnection() as java.net.HttpURLConnection
                                conn.connectTimeout = 10000
                                conn.readTimeout = 10000
                                dest.parentFile?.mkdirs()
                                conn.inputStream.use { input ->
                                    dest.outputStream().use { output -> input.copyTo(output) }
                                }
                            }
                        }
                        if (dest.exists()) iconVersion++
                    }
                }
                AsyncImage(
                    model = iconFile ?: st.logoUrl,
                    contentDescription = st.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp, start = 14.dp, end = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "${st.freq} FM",
                        color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        style = androidx.compose.ui.text.TextStyle(
                            drawStyle = Stroke(width = 4f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                        )
                    )
                    Text(
                        "${st.freq} FM",
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        st.name,
                        color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        style = androidx.compose.ui.text.TextStyle(
                            drawStyle = Stroke(width = 3f, join = androidx.compose.ui.graphics.StrokeJoin.Round)
                        )
                    )
                    Text(
                        st.name,
                        color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            RadioCtrlButton(Icons.Default.SkipNext, "Следующая станция", onClick = {
                val target = (pagerState.currentPage + 1) % stations.size
                scope.launch { pagerState.animateScrollToPage(target) }
            }, size = 47.dp, iconSize = 30.dp)
            RadioCtrlButton(Icons.Default.Search, "Поиск станции", onClick = {
                showSearchDialog = true
            }, size = 47.dp, iconSize = 26.dp)
        }
    }

    if (showSearchDialog) {
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("Поиск радиостанции") },
            text = { Text("Выберите режим: автопоиск (искать волну на модуле) или ручной ввод частоты.") },
            confirmButton = {
                TextButton(onClick = {
                    showSearchDialog = false
                    val ok = com.neondrive.player.RadioModule.search(ctx)
                    if (ok) radioOn = true else android.widget.Toast.makeText(ctx, failText, android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Автопоиск") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSearchDialog = false
                    manualFreq = stations.getOrNull(pagerState.currentPage)?.freq ?: ""
                    showManualDialog = true
                }) { Text("Ручной ввод") }
            }
        )
    }

    if (showManualDialog) {
        val input = remember { android.widget.EditText(ctx).apply {
            setText(manualFreq)
            hint = "Например 108.5"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
        } }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Ручной поиск волны") },
            text = {
                Column {
                    Text("Введите частоту FM (например 108.5) и нажмите «Найти».")
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.ui.viewinterop.AndroidView(factory = { input }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = input.text?.toString()?.trim()?.replace(',', '.') ?: ""
                    val freq = v.toDoubleOrNull()
                    if (freq == null || freq < 76.0 || freq > 120.0) {
                        android.widget.Toast.makeText(ctx, "Введите частоту, например 108.5", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        val freqStr = String.format(java.util.Locale.US, "%.1f", freq)
                        val ok = com.neondrive.player.RadioModule.tune(ctx, freq)
                        if (ok) {
                            radioOn = true
                            val existing = stations.indexOfFirst { it.freq == freqStr }
                            val newList = if (existing >= 0) stations else {
                                val added = stations + com.neondrive.player.player.RadioStation(freqStr, "FM $freqStr", "", "FM", 0xFF00B8D4, 0xFF7B3BFF)
                                stations = added
                                saveCustomStations(added)
                                added
                            }
                            val idx = (if (existing >= 0) existing else newList.lastIndex).coerceIn(0, newList.lastIndex)
                            scope.launch { pagerState.animateScrollToPage(idx) }
                            showManualDialog = false
                        } else {
                            android.widget.Toast.makeText(ctx, failText, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("Найти и сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun RadioCtrlButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: Dp = 44.dp,
    iconSize: Dp = 26.dp,
    active: Boolean = false
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.size(size).clip(shape)
            .background(
                if (active) Brush.linearGradient(listOf(Color(0xFF00D8FF), Color(0xFF7B3BFF)))
                else Brush.linearGradient(listOf(Color(0x2AFFFFFF), Color(0x14FFFFFF)))
            )
            .border(1.dp, if (active) Color(0x6600D8FF) else Color(0x33FFFFFF), shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(iconSize))
    }
}

@Composable
private fun EqualizerBars(levels: FloatArray, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "eq")
    val phase by t.animateFloat(
        initialValue = 0f, targetValue = 6.283f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing)),
        label = "phase"
    )
    Canvas(modifier) {
        val bars = 7
        val gap = size.width * 0.06f
        val bw = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val live = if (levels.isNotEmpty()) {
                levels[(i * levels.size / bars).coerceIn(0, levels.size - 1)].coerceIn(0f, 1f)
            } else 0f
            val wave = 0.25f + 0.45f * abs(sin(phase + i * 0.75f))
            val v = maxOf(wave, live).coerceIn(0.12f, 1f)
            val bh = size.height * v
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF6FE7FF), Color(0xFFC06BFF), Color(0xFFFF5CD6)),
                    startY = size.height - bh, endY = size.height
                ),
                topLeft = Offset(i * (bw + gap), size.height - bh),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f)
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
