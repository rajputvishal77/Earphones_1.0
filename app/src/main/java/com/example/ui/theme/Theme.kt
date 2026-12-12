package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val StudioDarkColorScheme = darkColorScheme(
    primary = EmberCrimson,
    onPrimary = Color.White,
    primaryContainer = EmberCrimsonContainer,
    onPrimaryContainer = EmberCrimsonOnContainer,
    secondary = BluetoothCyan,
    onSecondary = Color(0xFF042F38),
    secondaryContainer = BluetoothCyanContainer,
    onSecondaryContainer = BluetoothCyanOnContainer,
    tertiary = HeadroomAmber,
    onTertiary = Color(0xFF2B1900),
    tertiaryContainer = HeadroomAmberContainer,
    onTertiaryContainer = HeadroomAmberOnContainer,
    background = ObsidianVoid,
    onBackground = TitaniumWhite,
    surface = ConsoleSurface,
    onSurface = TitaniumWhite,
    surfaceVariant = ConsoleTrackGroove,
    onSurfaceVariant = SlateSecondary,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ConsoleSurface,
    surfaceContainer = ConsoleSurfaceHigh,
    surfaceContainerHigh = ConsoleTrackGroove,
    outline = ConsoleBorder,
    outlineVariant = ConsoleBorderSubtle,
)

private val StudioLightColorScheme = lightColorScheme(
    primary = Color(0xFFBE123C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E0),
    onPrimaryContainer = Color(0xFF400011),
    secondary = Color(0xFF0E7490),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFFB45309),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF11141A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF11141A),
    surfaceVariant = Color(0xFFE7ECF3),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
)

@Composable
fun NeckbandEqTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> StudioDarkColorScheme
        else -> StudioLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
