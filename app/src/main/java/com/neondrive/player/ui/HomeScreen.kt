package com.neondrive.player.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import kotlin.math.min

private fun launchPackage(ctx: Context, pkg: String) {
    ctx.packageManager.getLaunchIntentForPackage(pkg)?.let {
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(it)
    }
}

@Composable
fun HomeScreen(
    state: PlayerUiState,
    speedKmh: Int?,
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

    Box(Modifier.fillMaxSize().background(Color(0xFF05060A))) {
        AlbumBackdrop(state.albumArt)
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(16.dp)
        ) {
            val wide = maxWidth > maxHeight
            val shortcutsGrid: @Composable (Modifier) -> Unit = { mod ->
                ShortcutsGrid(
                    modifier = mod,
                    radioPkg = radioPkg,
                    shortcuts = shortcuts,
                    onPickRadio = { pickFor = "radio" },
                    onAdd = { pickFor = "add" },
                    onAskRemove = { removeTarget = it }
                )
            }
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(
                        Modifier.weight(1.15f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SpeedBlock(speedKmh)
                        MusicCard(
                            state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                            Modifier.weight(1f).fillMaxWidth()
                        )
                    }
                    shortcutsGrid(Modifier.weight(0.85f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SpeedBlock(speedKmh)
                    MusicCard(
                        state, onPlayPause, onNext, onPrevious, onOpenPlayer,
                        Modifier.weight(1f).fillMaxWidth()
                    )
                    shortcutsGrid(Modifier.fillMaxWidth().heightIn(max = 220.dp))
                }
            }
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
                dismissButton = {
                    TextButton(onClick = { removeTarget = null }) { Text("Отмена") }
                }
            )
        }
    }
}

@Composable
private fun SpeedBlock(speedKmh: Int?) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            speedKmh?.toString() ?: "--",
            color = NeonCyan, fontSize = 64.sp, fontWeight = FontWeight.Black,
            lineHeight = 64.sp, maxLines = 1
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "км/ч", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 10.dp)
        )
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
    val shape = RoundedCornerShape(26.dp)
    BoxWithConstraints(
        modifier
            .clip(shape)
            .background(Color(0xEB0B0E18))
            .border(
                1.dp,
                Brush.linearGradient(listOf(NeonCyan, NeonPurple, NeonPink)),
                shape
            )
            .clickable { onOpenPlayer() }
            .padding(12.dp)
    ) {
        val artSize = min(maxHeight.value, maxWidth.value * 0.5f).dp
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(artSize).clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF101426), Color(0xFF1A0B2E)))),
                contentAlignment = Alignment.Center
            ) {
                if (state.albumArt != null) {
                    AsyncImage(
                        model = state.albumArt,
                        contentDescription = "Обложка альбома",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Default.MusicNote, null,
                        tint = NeonCyan.copy(alpha = 0.65f), modifier = Modifier.size(48.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                Text(state.title, color = Color.White, fontSize = 20.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(state.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RoundBtn(Icons.Default.SkipPrevious, "Предыдущий", 46, onPrevious)
                    RoundBtn(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        "Играть", 60, onPlayPause, accent = true
                    )
                    RoundBtn(Icons.Default.SkipNext, "Следующий", 46, onNext)
                }
            }
        }
    }
}

@Composable
private fun RoundBtn(
    icon: ImageVector,
    description: String,
    sizeDp: Int,
    onClick: () -> Unit,
    accent: Boolean = false
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(sizeDp.dp).clip(CircleShape)
            .background(
                if (accent) Brush.linearGradient(listOf(NeonPink, NeonPurple))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.08f)))
            )
            .border(1.dp, Color.White.copy(alpha = if (accent) 0.3f else 0.15f), CircleShape)
    ) {
        Icon(icon, contentDescription = description, tint = Color.White,
            modifier = Modifier.size((sizeDp / 2).dp))
    }
}

@Composable
private fun ShortcutsGrid(
    modifier: Modifier,
    radioPkg: String?,
    shortcuts: List<String>,
    onPickRadio: () -> Unit,
    onAdd: () -> Unit,
    onAskRemove: (String) -> Unit
) {
    val ctx = LocalContext.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(92.dp),
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            val info = remember(radioPkg) { radioPkg?.let { appLabelIcon(ctx, it) } }
            ShortcutTile(
                label = "Радио",
                bitmap = info?.second,
                vector = Icons.Default.Radio,
                onClick = { if (radioPkg == null) onPickRadio() else launchPackage(ctx, radioPkg) },
                onLongClick = onPickRadio
            )
        }
        items(shortcuts, key = { it }) { pkg ->
            val info = remember(pkg) { appLabelIcon(ctx, pkg) }
            ShortcutTile(
                label = info?.first ?: pkg,
                bitmap = info?.second,
                vector = Icons.Default.Apps,
                onClick = { launchPackage(ctx, pkg) },
                onLongClick = { onAskRemove(pkg) }
            )
        }
        item {
            ShortcutTile(
                label = "Добавить",
                bitmap = null,
                vector = Icons.Default.Add,
                onClick = onAdd,
                onLongClick = onAdd
            )
        }
    }
}

@Composable
private fun ShortcutTile(
    label: String,
    bitmap: ImageBitmap?,
    vector: ImageVector,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(Color(0xCC0B0E18))
            .border(1.dp, Color.White.copy(alpha = 0.1f), shape)
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onClick() }, onLongPress = { onLongClick() })
            }
            .padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = label, modifier = Modifier.size(48.dp))
        } else {
            Icon(vector, contentDescription = label, tint = NeonCyan, modifier = Modifier.size(44.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 12.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
