package com.neondrive.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.neondrive.player.player.EqPreset
import com.neondrive.player.player.PlayerUiState
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun PlayerScreen(
    state: PlayerUiState,
    fftLevels: FloatArray,
    speedKmh: Int?,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenFolder: () -> Unit,
    onBoostChange: (Int) -> Unit,
    onPresetChange: (EqPreset) -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit,
    onPlayIndex: (Int) -> Unit
) {
    var showPlaylist by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    BackHandler(enabled = showPlaylist || showApps) {
        showPlaylist = false
        showApps = false
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF05060A))) {
        AlbumBackdrop(state.albumArt)
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            TopBar(speedKmh, { showApps = true }, onOpenFolder) { showPlaylist = true }
            Spacer(Modifier.height(8.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val availHeight = maxHeight
                if (maxWidth > maxHeight) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.weight(1.1f).fillMaxHeight()) {
                            ArtworkCard(state, Modifier.fillMaxSize())
                            Panel(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp)
                            ) {
                                TrackHeader(state, compact = true)
                                SeekBlock(state, onSeek)
                            }
                        }
                        Panel(Modifier.weight(0.9f).fillMaxHeight()) {
                            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                SettingsBlock(state, fftLevels, 64.dp, onBoostChange, onPresetChange)
                            }
                            ControlsBlock(
                                state, true, onPlayPause, onNext, onPrevious,
                                onCycleRepeat, onToggleShuffle
                            )
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize()) {
                        ArtworkCard(state, Modifier.fillMaxSize())
                        Panel(
                            Modifier.align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(10.dp)
                                .heightIn(max = availHeight - 20.dp)
                        ) {
                            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                                TrackHeader(state, compact = false)
                                SettingsBlock(state, fftLevels, 56.dp, onBoostChange, onPresetChange)
                            }
                            SeekBlock(state, onSeek)
                            ControlsBlock(
                                state, false, onPlayPause, onNext, onPrevious,
                                onCycleRepeat, onToggleShuffle
                            )
                        }
                    }
                }
            }
        }
        if (showApps) AppsPanel(onClose = { showApps = false })
        if (showPlaylist) {
            PlaylistPanel(state, onPlayIndex = { onPlayIndex(it) }, onClose = { showPlaylist = false })
        }
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .clip(shape)
            .background(Color(0xEB0B0E18))
            .border(1.dp, Color.White.copy(alpha = 0.09f), shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        content = content
    )
}

@Composable
private fun TrackHeader(state: PlayerUiState, compact: Boolean) {
    Text(state.title, color = Color.White, fontSize = if (compact) 17.sp else 22.sp,
        fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(state.artist, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SettingsBlock(
    state: PlayerUiState,
    fftLevels: FloatArray,
    eqHeight: Dp,
    onBoostChange: (Int) -> Unit,
    onPresetChange: (EqPreset) -> Unit
) {
    Spacer(Modifier.height(6.dp))
    NeonEqualizer(
        levels = fftLevels,
        isPlaying = state.isPlaying,
        modifier = Modifier.fillMaxWidth().height(eqHeight)
    )
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        EqPreset.entries.forEach { preset ->
            FilterChip(
                selected = state.preset == preset,
                onClick = { onPresetChange(preset) },
                label = { Text(preset.label, fontSize = 9.sp, fontWeight = FontWeight.Bold) },
                modifier = Modifier.weight(1f).height(30.dp),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = NeonPurple.copy(alpha = 0.65f),
                    selectedLabelColor = Color.White,
                    containerColor = Color.White.copy(alpha = 0.06f),
                    labelColor = Color.White.copy(alpha = 0.65f)
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = state.preset == preset,
                    borderColor = Color.White.copy(alpha = 0.12f),
                    selectedBorderColor = NeonCyan.copy(alpha = 0.5f)
                )
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("BOOST", color = NeonCyan, fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Slider(
            value = state.boostPercent.toFloat(),
            onValueChange = { onBoostChange(it.roundToInt()) },
            valueRange = 100f..200f,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            colors = SliderDefaults.colors(
                thumbColor = NeonPink,
                activeTrackColor = NeonPink,
                inactiveTrackColor = Color.White.copy(alpha = 0.14f)
            )
        )
        Text("${state.boostPercent}%", color = Color.White, fontSize = 11.sp,
            fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SeekBlock(state: PlayerUiState, onSeek: (Long) -> Unit) {
    val dur = state.durationMs.toFloat().coerceAtLeast(1f)
    Slider(
        value = state.positionMs.toFloat().coerceAtMost(dur),
        onValueChange = { onSeek(it.toLong()) },
        valueRange = 0f..dur,
        modifier = Modifier.height(32.dp),
        colors = SliderDefaults.colors(
            thumbColor = NeonCyan,
            activeTrackColor = NeonCyan,
            inactiveTrackColor = Color.White.copy(alpha = 0.14f)
        )
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(state.positionMs), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
        Text(formatTime(state.durationMs), color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
    }
}

@Composable
private fun ControlsBlock(
    state: PlayerUiState,
    compact: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleShuffle: () -> Unit
) {
    val small = if (compact) 44.dp else 50.dp
    val big = if (compact) 58.dp else 72.dp
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NeonIconButton(
            Icons.Default.Shuffle, "Вперемешку", onToggleShuffle, small,
            if (state.shuffle) NeonCyan else Color.White.copy(alpha = 0.5f)
        )
        NeonIconButton(Icons.Default.SkipPrevious, "Предыдущий", onPrevious, small)
        Box(
            Modifier.size(big)
                .shadow(20.dp, CircleShape, ambientColor = NeonPink)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(NeonPink, NeonPurple)))
                .border(2.dp, Color.White.copy(alpha = 0.28f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = onPlayPause, modifier = Modifier.fillMaxSize()) {
                Icon(
                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Играть",
                    tint = Color.White,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        NeonIconButton(Icons.Default.SkipNext, "Следующий", onNext, small)
        NeonIconButton(
            if (state.repeatMode == 1) Icons.Default.RepeatOne else Icons.Default.Repeat,
            "Повтор", onCycleRepeat, small,
            if (state.repeatMode == 0) Color.White.copy(alpha = 0.5f) else NeonCyan
        )
    }
}

@Composable
private fun PlaylistPanel(
    state: PlayerUiState,
    onPlayIndex: (Int) -> Unit,
    onClose: () -> Unit
) {
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = max(0, state.currentIndex - 2)
    )
    Box(
        Modifier.fillMaxSize()
            .background(Color(0xF5070912))
            .clickable(enabled = false) {}
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Плейлист (${state.playlist.size})", color = Color.White,
                    fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                FilledTonalIconButton(
                    onClick = onClose,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color.White.copy(alpha = 0.1f),
                        contentColor = Color.White
                    )
                ) { Icon(Icons.Default.Close, contentDescription = "Закрыть") }
            }
            Spacer(Modifier.height(8.dp))
            if (state.playlist.isEmpty()) {
                Text("Список пуст. Выберите папку с музыкой.", color = Color.White.copy(alpha = 0.6f))
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                itemsIndexed(state.playlist) { index, item ->
                    val current = index == state.currentIndex
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (current) NeonCyan.copy(alpha = 0.14f) else Color.Transparent)
                            .clickable { onPlayIndex(index); onClose() }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.width(34.dp), contentAlignment = Alignment.CenterStart) {
                            if (current) {
                                Icon(Icons.Default.GraphicEq, null, tint = NeonCyan)
                            } else {
                                Text("${index + 1}", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(item.title, color = if (current) NeonCyan else Color.White,
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (item.artist.isNotBlank()) {
                                Text(item.artist, color = Color.White.copy(alpha = 0.5f),
                                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AlbumBackdrop(art: Any?) {
    Box(Modifier.fillMaxSize()) {
        if (art != null) {
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(38.dp)
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color(0xE605060A), Color(0x9905060A), Color(0xF205060A))
                )
            )
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(Color(0x3300F5FF), Color.Transparent),
                    radius = 900f
                )
            )
        )
    }
}

@Composable
private fun TopBar(
    speedKmh: Int?,
    onOpenApps: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenPlaylist: () -> Unit
) {
    val btn = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = Color.White.copy(alpha = 0.08f),
        contentColor = NeonCyan
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onOpenApps, colors = btn) {
            Icon(Icons.Default.Apps, contentDescription = "Приложения")
        }
        Spacer(Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                speedKmh?.toString() ?: "--",
                color = NeonCyan, fontSize = 30.sp, fontWeight = FontWeight.Black,
                lineHeight = 30.sp, maxLines = 1
            )
            Text("км/ч", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, letterSpacing = 1.sp)
        }
        Spacer(Modifier.weight(1f))
        FilledTonalIconButton(onClick = onOpenPlaylist, colors = btn) {
            Icon(Icons.Default.QueueMusic, contentDescription = "Плейлист")
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(
            onClick = onOpenFolder,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = Color.White.copy(alpha = 0.08f),
                contentColor = NeonPink
            )
        ) { Icon(Icons.Default.FolderOpen, contentDescription = "Выбрать папку с музыкой") }
    }
}

@Composable
private fun ArtworkCard(state: PlayerUiState, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(30.dp)
    Box(
        modifier
            .shadow(28.dp, shape, ambientColor = NeonPurple, spotColor = NeonCyan)
            .clip(shape)
            .background(Color(0xFF0B0E18))
            .border(1.2.dp,
                Brush.linearGradient(listOf(NeonCyan, NeonPurple, NeonPink, NeonCyan)), shape)
    ) {
        if (state.albumArt != null) {
            AsyncImage(
                model = state.albumArt,
                contentDescription = "Обложка альбома",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(listOf(Color(0xFF101426), Color(0xFF1A0B2E)))
                ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MusicNote, null, tint = NeonCyan.copy(alpha = 0.65f),
                    modifier = Modifier.size(96.dp))
            }
        }
    }
}

@Composable
private fun NeonIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    size: Dp = 52.dp,
    tint: Color = Color.White
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(size).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, NeonCyan.copy(alpha = 0.25f), CircleShape)
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = (ms / 1000f).roundToLong()
    return "%d:%02d".format(total / 60, total % 60)
}
