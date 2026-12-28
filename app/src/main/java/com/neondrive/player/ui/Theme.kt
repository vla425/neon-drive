package com.neondrive.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NeonCyan = Color(0xFF00F5FF)
val NeonPink = Color(0xFFFF2BD6)
val NeonPurple = Color(0xFF7B2BFF)
val NeonLime = Color(0xFFB6FF3B)

private val Colors = darkColorScheme(
    primary = NeonCyan,
    secondary = NeonPink,
    tertiary = NeonPurple,
    background = Color(0xFF05060A),
    surface = Color(0xFF0B0E18),
    onPrimary = Color(0xFF001014),
    onBackground = Color(0xFFF4F7FF),
    onSurface = Color(0xFFF4F7FF)
)

@Composable
fun NeonCarTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, content = content)
}
