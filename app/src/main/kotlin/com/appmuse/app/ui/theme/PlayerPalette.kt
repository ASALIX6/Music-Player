package com.appmuse.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import java.util.Locale

/** Accent swatches and contrast-safe dark roles; no screen defines raw colors. */
object PlayerPalette {
    val presets: Map<String, String> = linkedMapOf(
        "Crimson" to "FF5478", "Electric Pink" to "FF48C4", "Violet" to "B89AFF",
        "Rose" to "FF91B0", "Purple" to "D18BFF", "Red" to "FF635F",
    )
    private val background = Color(0xFF100B13)
    private val surface = Color(0xFF1C101D)
    private val foreground = Color(0xFFF9EDF6)
    private val muted = Color(0xFFDCC4DA)
    private val purple = Color(0xFFC9A1FF)
    private val darkInk = Color(0xFF160D16)
    private val paleInk = Color(0xFFFFF6FC)

    fun valid(value: String): Boolean = value.length == 6 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    private fun rgb(value: String): Long = if (valid(value)) value.toLong(16) else 0xFF5478
    fun accent(value: String): Color = Color(0xFF000000 or rgb(value))
    fun onAccent(value: String): Color = if (accent(value).luminance() > 0.179f) darkInk else paleInk
    fun channel(value: String, shift: Int): Int = ((rgb(value) shr shift) and 255).toInt()
    fun hex(red: Int, green: Int, blue: Int): String = String.format(Locale.ENGLISH, "%02X%02X%02X",
        red.coerceIn(0, 255), green.coerceIn(0, 255), blue.coerceIn(0, 255))

    fun scheme(value: String): ColorScheme {
        val chosen = accent(value)
        // Lift dark custom colors for readable text and icons on dark surfaces.
        var readable = chosen
        while (contrast(readable, surface) < 5.0f) readable = lerp(readable, paleInk, 0.12f)
        val container = lerp(surface, chosen, 0.22f)
        return DarkColors.copy(
            primary = readable, onPrimary = darkInk,
            primaryContainer = container, onPrimaryContainer = foreground,
            secondary = purple, onSecondary = darkInk,
            secondaryContainer = Color(0xFF3C224F), onSecondaryContainer = foreground,
            tertiary = readable, onTertiary = darkInk,
            background = background, onBackground = foreground,
            surface = surface, onSurface = foreground,
            surfaceVariant = Color(0xFF3A2439), onSurfaceVariant = muted,
            surfaceDim = background, surfaceBright = Color(0xFF463043),
            surfaceContainerLowest = Color(0xFF0C080F), surfaceContainerLow = Color(0xFF190F1C),
            surfaceContainer = Color(0xFF231426), surfaceContainerHigh = Color(0xFF2C1A2C),
            surfaceContainerHighest = Color(0xFF372138),
            outline = Color(0xFFA88BA4), outlineVariant = Color(0xFF5B4057),
            surfaceTint = readable,
        )
    }

    private fun contrast(a: Color, b: Color): Float {
        val first = a.luminance(); val second = b.luminance()
        return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }
}
