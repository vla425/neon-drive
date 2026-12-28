package com.neondrive.player.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
                        Row(Modifier.weight(0.70f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MusicCard(state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                                Modifier.weight(0.38f).fillMaxHeight())
                            CarPanel(speedKmh, now, Modifier.weight(0.62f).fillMaxHeight())
                        }
                        Row(Modifier.weight(0.30f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    CarPanel(speedKmh, now, Modifier.fillMaxWidth().height(280.dp))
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
private fun CarPanel(speedKmh: Int?, now: Date, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(26.dp)
    Box(modifier.clip(shape).background(CardBg2).border(1.dp, Color(0x22FFFFFF), shape)) {
        CarScene(Modifier.fillMaxSize())
        Text(
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(now),
            color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp)
        )
        Column(Modifier.fillMaxSize().padding(start = 20.dp, top = 14.dp, bottom = 16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(speedKmh?.toString() ?: "--", color = Color.White,
                    fontSize = 76.sp, fontWeight = FontWeight.Black, lineHeight = 76.sp)
                Spacer(Modifier.width(8.dp))
                Text("км/ч", color = Color(0xFFA0A0B8), fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 12.dp))
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(CircleShape).border(1.5.dp, Color(0xFF8A5CFF), CircleShape),
                    contentAlignment = Alignment.Center) {
                    Text("3D", color = Color(0xFFB9A6FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(8.dp))
                Text("TEYES", color = Color(0xFF7C7C96), fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun CarScene(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val horizon = h * 0.58f
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0x668A3AFF), Color.Transparent),
                center = Offset(w * 0.55f, horizon), radius = w * 0.42f
            ),
            radius = w * 0.42f, center = Offset(w * 0.55f, horizon)
        )
        val cx = w * 0.55f
        for (i in 0..8) {
            val t = i / 8f
            val y = horizon + (h - horizon) * t * t
            drawLine(Color(0x33B9A6FF), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        for (i in -6..6) {
            drawLine(
                Color(0x22B9A6FF),
                Offset(cx + i * w * 0.02f, horizon),
                Offset(cx + i * w * 0.16f, h),
                strokeWidth = 1f
            )
        }
        val carW = w * 0.52f
        val carH = h * 0.30f
        val left = cx - carW / 2
        val top = horizon - carH * 0.55f
        val body = Path().apply {
            moveTo(left + carW * 0.10f, top + carH * 0.72f)
            lineTo(left + carW * 0.16f, top + carH * 0.28f)
            lineTo(left + carW * 0.30f, top + carH * 0.10f)
            lineTo(left + carW * 0.70f, top + carH * 0.10f)
            lineTo(left + carW * 0.84f, top + carH * 0.28f)
            lineTo(left + carW * 0.90f, top + carH * 0.72f)
            lineTo(left + carW * 0.80f, top + carH * 0.85f)
            lineTo(left + carW * 0.20f, top + carH * 0.85f)
            close()
        }
        drawPath(body, Brush.verticalGradient(
            listOf(Color(0xFF1B1B33), Color(0xFF0B0B18)),
            startY = top, endY = top + carH
        ))
        val glass = Path().apply {
            moveTo(left + carW * 0.24f, top + carH * 0.30f)
            lineTo(left + carW * 0.33f, top + carH * 0.16f)
            lineTo(left + carW * 0.67f, top + carH * 0.16f)
            lineTo(left + carW * 0.76f, top + carH * 0.30f)
            close()
        }
        drawPath(glass, Color(0xFF060612))
        drawRoundRect(
            brush = Brush.horizontalGradient(listOf(Color(0xFF7A0018), Color(0xFFFF0040), Color(0xFF7A0018))),
            topLeft = Offset(left + carW * 0.06f, top + carH * 0.40f),
            size = Size(carW * 0.88f, carH * 0.075f),
            cornerRadius = CornerRadius(carH * 0.04f)
        )
        drawLine(
            Color(0x88FF0040),
            Offset(left + carW * 0.10f, top + carH * 0.44f),
            Offset(left + carW * 0.90f, top + carH * 0.44f),
            strokeWidth = 10f
        )
        drawRoundRect(
            Color(0xFF0E0E1C),
            topLeft = Offset(left + carW * 0.38f, top + carH * 0.64f),
            size = Size(carW * 0.24f, carH * 0.11f),
            cornerRadius = CornerRadius(carH * 0.015f)
        )
        drawContext.canvas.nativeCanvas.apply {
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = carH * 0.052f
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            drawText("TEYES", left + carW * 0.50f, top + carH * 0.725f, paint)
        }
        listOf(0.30f, 0.70f).forEach { fx ->
            drawCircle(Color(0xFF1A1A2E), radius = carH * 0.055f,
                center = Offset(left + carW * fx, top + carH * 0.87f))
            drawCircle(Color(0xFF33334D), radius = carH * 0.03f,
                center = Offset(left + carW * fx, top + carH * 0.87f))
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
            Text("Application", color = Color(0xFFA0A0B8), fontSize = 10.sp)
            Spacer(Modifier.height(6.dp))
            LazyRow(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp),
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
            Image(bitmap, contentDescription = label, modifier = Modifier.size(40.dp))
        } else {
            Icon(vector, contentDescription = label, tint = Color(0xFF00D4FF), modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color(0xFFA0A0B8), fontSize = 10.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

@Composable
private fun RadioCard(radioPkg: String?, spectrum: FloatArray, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val ctx = LocalContext.current
    Box(modifier.clip(shape).background(CardBg2).border(1.dp, Color(0x1AFFFFFF), shape)
        .clickable { radioPkg?.let { launchPackage(ctx, it) } }
        .padding(horizontal = 14.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxSize()) {
            Text("Radio", color = Color(0xFFA0A0B8), fontSize = 10.sp)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (radioPkg == null) "FM" else "FM  •  TEYES", color = Color.White,
                        fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Stop, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Icon(Icons.Default.SkipNext, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Icon(Icons.Default.SettingsInputAntenna, null,
                            tint = Color(0xFF00D4FF), modifier = Modifier.size(20.dp))
                    }
                }
                EqualizerBars(spectrum, Modifier.size(72.dp))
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
