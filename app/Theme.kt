package com.railwake.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val colors = darkColorScheme(
    primary = Color(0xFFFFB547), onPrimary = Color(0xFF0A0A0F), secondary = Color(0xFFE9A63A),
    background = Color(0xFF0A0A0F), surface = Color(0xFF0A0A0F), surfaceVariant = Color(0xFF14141C),
    surfaceContainer = Color(0xFF14141C), surfaceContainerHigh = Color(0xFF1C1C27),
    onBackground = Color.White, onSurface = Color.White, onSurfaceVariant = Color(0xFFA4A4B2),
    error = Color(0xFFFF6B6B),
)

@Composable
fun RailWakeTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = colors, content = content)
