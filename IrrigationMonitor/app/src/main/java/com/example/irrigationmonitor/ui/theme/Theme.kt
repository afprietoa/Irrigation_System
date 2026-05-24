package com.example.irrigationmonitor.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val IotBlue        = Color(0xFF1E88E5)
val IotGreen       = Color(0xFF43A047)
val IotBackground  = Color(0xFFF0F4F8)
val IotSurface     = Color(0xFFFFFFFF)
val TextPrimary    = Color(0xFF1A237E)
val TextSecondary  = Color(0xFF78909C)

// Sensor semantic colors
val ColorGood      = Color(0xFF43A047)
val ColorWarn      = Color(0xFFFB8C00)
val ColorCritical  = Color(0xFFE53935)
val ColorOnline    = Color(0xFF00C853)
val ColorOffline   = Color(0xFFD32F2F)
val ColorSoil      = Color(0xFF6D4C41)
val ColorAir       = Color(0xFF039BE5)
val ColorLight     = Color(0xFFFFC107)
val ColorTemp      = Color(0xFFE53935)

private val LightColors = lightColorScheme(
    primary            = IotBlue,
    onPrimary          = Color.White,
    primaryContainer   = Color(0xFFD3E6FF),
    onPrimaryContainer = Color(0xFF001E38),
    secondary          = IotGreen,
    onSecondary        = Color.White,
    tertiary           = Color(0xFF8D6E63),
    background         = IotBackground,
    onBackground       = TextPrimary,
    surface            = IotSurface,
    onSurface          = Color(0xFF37474F),
    surfaceVariant     = Color(0xFFECEFF1),
    onSurfaceVariant   = TextSecondary,
    outline            = Color(0xFFCFD8DC),
)

@Composable
fun IrrigationTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        content = content
    )
}
