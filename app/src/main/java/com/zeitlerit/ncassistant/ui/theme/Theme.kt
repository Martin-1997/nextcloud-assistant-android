package com.zeitlerit.ncassistant.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.zeitlerit.ncassistant.data.repository.ServerThemeColors

/**
 * Nextcloud look: one brand color (the server's theming color, or Nextcloud
 * blue until it is known) on neutral surfaces, like the Files app. Dynamic
 * (wallpaper) colors are deliberately not used.
 */
internal fun nextcloudColorScheme(
    primary: Color,
    onPrimary: Color,
    dark: Boolean,
): ColorScheme =
    if (dark) {
        val container = primary.copy(alpha = 0.35f).compositeOver(NcDarkSurface)
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = Color.White,
            secondary = primary,
            secondaryContainer = container,
            background = NcDarkBackground,
            surface = NcDarkBackground,
            surfaceContainer = NcDarkSurface,
            surfaceContainerHigh = NcDarkSurfaceHigh,
            surfaceContainerHighest = NcDarkSurfaceHigh,
            error = ErrorRed,
        )
    } else {
        val container = primary.copy(alpha = 0.14f).compositeOver(Color.White)
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = container,
            onPrimaryContainer = NcText,
            secondary = primary,
            secondaryContainer = container,
            onSecondaryContainer = NcText,
            background = Color.White,
            onBackground = NcText,
            surface = Color.White,
            onSurface = NcText,
            surfaceVariant = NcSurfaceVariant,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = NcSurfaceLow,
            surfaceContainer = NcSurfaceLow,
            surfaceContainerHigh = NcSurfaceVariant,
            surfaceContainerHighest = NcSurfaceVariant,
            error = ErrorRed,
        )
    }

@Composable
fun AssistantTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    serverColors: ServerThemeColors? = null,
    content: @Composable () -> Unit,
) {
    val primary = parseHexColor(serverColors?.primaryHex)
    val onPrimary = parseHexColor(serverColors?.onPrimaryHex, fallback = Color.White)
    MaterialTheme(
        colorScheme = nextcloudColorScheme(primary, onPrimary, darkTheme),
        typography = Typography,
        content = content,
    )
}
