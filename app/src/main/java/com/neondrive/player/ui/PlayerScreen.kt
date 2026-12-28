package com.neondrive.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.neondrive.player.player.EqPreset
import com.neondrive.player.player.PlayerUiState
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
fun PlayerScreen(
    state: PlayerUiState,
    fftLevels: FloatArray,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenFile: () -> Unit,
    onOpenFolder: () -> Unit,
    onBoostChange: (Int) -> Unit,
    onPresetChange: (EqPreset) -> Unit
) {
    Box(Modifier.fillMaxSize().background(Color(0xFF05060A))) {
        AlbumBackdrop(state.albumArt)
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            TopBar(onOpenFile, onOpenFolder)
            Spacer(Modifier.height(10.dp))
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                if (maxWidth > maxHeight) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        ArtworkCard(state, Modifier.weight(1.05f).fillMaxHeight())
                        PlayerCard(
                            state, fftLevels, onPlayPause, onNext, onPrevious, onSeek,
                            onBoostChange, onPresetChange, fillHeight = true,
                            modifier = Modifier.weight(0.95f).fillMaxHeight()
                        )
                    }
                } else {
                    val availHeight = maxHeight
                    Box(Modifier.fillMaxSize()) {
                        ArtworkCard(state, Modifier.fillMaxSize())
                        PlayerCard(
                            state, fftLevels, onPlayPause, onNext, onPrevious, onSeek,
                            onBoostChange, onPresetChange, fillHeight = false,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(10.dp)
                                .heightIn(max = availHeight - 20.dp),
                            overlay = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumBackdrop(art: Any?) {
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
private fun TopBar(onOpenFile: () -> Unit, onOpenFolder: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(10.dp).clip(CircleShape).background(NeonCyan)
                .shadow(16.dp, CircleShape, ambientColor = NeonCyan)
        )
        Spacer(Modifier.width(10.dp))
        Text("NEON DRIVE", color = Color.White, fontWeight = FontWeight.Black,
            letterSpacing = 2.sp, fontSize = 17.sp, maxLines = 1)
        Spacer(Modifier.weight(1f))
        FilledTonalIconButton(
            onClick = onOpenFolder,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = Color.White.copy(alpha = 0.08f),
                contentColor = NeonPink
            )
        ) {
            Icon(Icons.Default.LibraryMusic, contentDescription = "Выбрать папку")
        }
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(
            onClick = onOpenFile,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = Color.White.copy(alpha = 0.08f),
                contentColor = NeonCyan
            )
        ) {
            Icon(Icons.Default.FolderOpen, contentDescription = "Открыть файл")
        }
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
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC05060A)))
            )
        )
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
            Text(state.album.ifBlank { "NOW PLAYING" }, color = NeonCyan,
                fontSize = 11.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(state.title, color = Color.White, fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PlayerCard(
    state: PlayerUiState,
    fftLevels: FloatArray,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onBoostChange: (Int) -> Unit,
    onPresetChange: (EqPreset) -> Unit,
    fillHeight: Boolean,
    modifier: Modifier = Modifier,
    overlay: Boolean = false
) {
    val shape = RoundedCornerShape(30.dp)
    val compact = fillHeight

    val header: @Composable () -> Unit = {
        Text(state.title, color = Color.White, fontSize = if (compact) 18.sp else 22.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(state.artist, color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        NeonEqualizer(
            levels = fftLevels,
            isPlaying = state.isPlaying,
            modifier = Modifier.fillMaxWidth().height(if (compact) 44.dp else 66.dp)
        )
        Spacer(Modifier.height(4.dp))
    }

    val presets: @Composable () -> Unit = {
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
    }

    val boost: @Composable () -> Unit = {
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

    val seek: @Composable () -> Unit = {
        Slider(
            value = state.positionMs.toFloat().coerceAtMost(state.durationMs.toFloat().coerceAtLeast(1f)),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..state.durationMs.toFloat().coerceAtLeast(1f),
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

    val buttons: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NeonIconButton(Icons.Default.SkipPrevious, "Предыдущий", onPrevious)
            Box(
                Modifier.size(if (compact) 60.dp else 74.dp)
                    .shadow(24.dp, CircleShape, ambientColor = NeonPink)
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
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            NeonIconButton(Icons.Default.SkipNext, "Следующий", onNext)
        }
    }

    Column(
        modifier
            .clip(shape)
            .background(Color(if (overlay) 0xEB0B0E18 else 0xF20B0E18))
            .border(1.dp, Color.White.copy(alpha = 0.09f), shape)
            .then(if (overlay || compact) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(if (compact) 14.dp else 18.dp)
    ) {
        header()
        if (compact) {
            seek()
            buttons()
            presets()
            boost()
        } else {
            presets()
            boost()
            seek()
            Spacer(Modifier.height(6.dp))
            buttons()
        }
    }
}

@Composable
private fun NeonIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector,
                          description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(52.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, NeonCyan.copy(alpha = 0.25f), CircleShape)
    ) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(28.dp))
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "0:00"
    val total = (ms / 1000f).roundToLong()
    return "%d:%02d".format(total / 60, total % 60)
}
