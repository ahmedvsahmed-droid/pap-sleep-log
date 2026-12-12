package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = AuroraCyan,
    onPrimary = AuroraCyanOnPrimary,
    primaryContainer = AuroraCyanContainer,
    onPrimaryContainer = AuroraCyanOnContainer,
    secondary = HealthEmerald,
    onSecondary = Color(0xFF042219),
    secondaryContainer = AuroraMintContainer,
    onSecondaryContainer = Color(0xFFCCFBF1),
    tertiary = PulseCoral,
    onTertiary = Color.White,
    background = ObsidianCanvas,
    onBackground = Color(0xFFF1F5F9),
    surface = ObsidianSurface,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerHigh = ObsidianSurfaceBright,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorderSubtle,
    error = StatusCriticalRed,
    onError = Color.White,
    errorContainer = Color(0xFF3D131E),
    onErrorContainer = Color(0xFFFFD6DC)
)

private val LightColorScheme = lightColorScheme(
    primary = HealthSapphireDeep,
    onPrimary = Color.White,
    primaryContainer = HealthSapphireSoft,
    onPrimaryContainer = Color(0xFF073B59),
    secondary = HealthEmerald,
    onSecondary = Color.White,
    secondaryContainer = HealthEmeraldSoft,
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = PulseCoral,
    onTertiary = Color.White,
    background = HealthCanvasLight,
    onBackground = HealthInkPrimary,
    surface = HealthCardLight,
    onSurface = HealthInkPrimary,
    surfaceVariant = HealthSurfaceSoftLight,
    onSurfaceVariant = HealthInkSecondary,
    surfaceContainerHigh = Color(0xFFFFFFFF),
    outline = HealthBorderLight,
    outlineVariant = Color(0xFFEDF2F7),
    error = StatusCriticalRedDeep,
    onError = Color.White,
    errorContainer = PulseCoralSoft,
    onErrorContainer = Color(0xFF881337)
)

// Samsung Health / One UI friendly rounded card geometry
val AirSenseShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

val ExpressiveInsightShape = RoundedCornerShape(24.dp)

@Composable
fun AirSenseTheme(
    themePreference: String = "LIGHT",
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        "DARK" -> true
        "LIGHT" -> false
        else -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AirSenseTypography,
        shapes = AirSenseShapes,
        content = content
    )
}
