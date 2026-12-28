package com.neondrive.player.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun NeonEqualizer(
    levels: FloatArray,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 44
) {
    val transition = rememberInfiniteTransition(label = "equalizer-idle")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    Canvas(modifier = modifier) {
        val gap = size.width / barCount * 0.42f
        val barWidth = (size.width - gap * (barCount - 1)) / barCount
        repeat(barCount) { i ->
            val live = if (i < levels.size) levels[i].coerceIn(0f, 1f) else 0f
            val idle = (0.16f + 0.22f * (0.5f + 0.5f * sin(phase + i * 0.55f))).coerceIn(0f, 1f)
            val level = if (isPlaying && live > 0.02f) live else idle
            val h = (size.height * level).coerceAtLeast(barWidth * 0.9f)
            val x = i * (barWidth + gap)
            val y = size.height - h

            val colorA = Color.hsv((i * 7f + 185f) % 360f, 0.86f, 1f)
            val colorB = Color.hsv((i * 7f + 285f) % 360f, 0.95f, 1f)
            val brush = Brush.verticalGradient(
                colors = listOf(colorB, colorA),
                startY = y,
                endY = size.height
            )

            drawRoundRect(
                color = colorA.copy(alpha = 0.20f),
                topLeft = Offset(x - 2f, y - 2f),
                size = Size(barWidth + 4f, h + 4f),
                cornerRadius = CornerRadius(barWidth, barWidth)
            )
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, y),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth, barWidth)
            )
        }
    }
}
