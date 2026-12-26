package com.senidu.cinematicscroll.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFFB83A22), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDDD4), onPrimaryContainer = Color(0xFF4A1206),
    secondaryContainer = Color(0xFFFFDDD4), onSecondaryContainer = Color(0xFF4A1206),
    background = Color(0xFFFAF6EF), onBackground = Color(0xFF211F1C),
    surface = Color(0xFFFAF6EF), onSurface = Color(0xFF211F1C),
    surfaceVariant = Color(0xFFEDE6DA), onSurfaceVariant = Color(0xFF5B554C),
    surfaceContainer = Color(0xFFF2ECE1), surfaceContainerHigh = Color(0xFFEDE6DA),
    outline = Color(0xFF8A8377), outlineVariant = Color(0xFFD8D0C2),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF8E74), onPrimary = Color(0xFF4A1206),
    primaryContainer = Color(0xFF6E2414), onPrimaryContainer = Color(0xFFFFDDD4),
    secondaryContainer = Color(0xFF6E2414), onSecondaryContainer = Color(0xFFFFDDD4),
    background = Color(0xFF14161B), onBackground = Color(0xFFECE9E3),
    surface = Color(0xFF14161B), onSurface = Color(0xFFECE9E3),
    surfaceVariant = Color(0xFF2A2D35), onSurfaceVariant = Color(0xFFB9B7B2),
    surfaceContainer = Color(0xFF1D2027), surfaceContainerHigh = Color(0xFF262A32),
    outline = Color(0xFF85868B), outlineVariant = Color(0xFF3A3D46),
)

@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp),
        ),
        content = content,
    )
}
