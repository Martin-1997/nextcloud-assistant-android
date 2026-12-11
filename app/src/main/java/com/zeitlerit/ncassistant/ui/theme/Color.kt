package com.zeitlerit.ncassistant.ui.theme

import androidx.compose.ui.graphics.Color

// Nextcloud default theming color, used until the server's own color is known.
val NcBlue = Color(0xFF0082C9)

// Darker button chrome on the brand-blue login background.
val NcBlueButtonDark = Color(0xFF004D77)

// Neutral palette of the Nextcloud web UI.
val NcText = Color(0xFF222222)
val NcSurfaceLow = Color(0xFFF7F7F7)
val NcSurfaceVariant = Color(0xFFEDEDED)
val NcDarkBackground = Color(0xFF171717)
val NcDarkSurface = Color(0xFF222222)
val NcDarkSurfaceHigh = Color(0xFF333333)

val ErrorRed = Color(0xFFE9322D)

fun parseHexColor(
    hex: String?,
    fallback: Color = NcBlue,
): Color {
    if (hex == null) return fallback
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
}
