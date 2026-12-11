// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.staninna.xm5.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp

/** A deep blue scheme for when there are no wallpaper colours (previews and tools). */
private val FallbackLight = lightColorScheme(
    primary = Color(0xFF3D5BA9),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDAE2FF),
    onPrimaryContainer = Color(0xFF001848),
    secondary = Color(0xFF585E71),
    secondaryContainer = Color(0xFFDCE2F9),
    onSecondaryContainer = Color(0xFF151B2C),
    tertiary = Color(0xFF735572),
    tertiaryContainer = Color(0xFFFFD7F9),
    onTertiaryContainer = Color(0xFF2B122C),
    surface = Color(0xFFFAF8FF),
    surfaceContainer = Color(0xFFEEEDF4),
    surfaceContainerHigh = Color(0xFFE8E7EF),
)

private val FallbackDark = darkColorScheme(
    primary = Color(0xFFB1C5FF),
    onPrimary = Color(0xFF002B75),
    primaryContainer = Color(0xFF22428F),
    onPrimaryContainer = Color(0xFFDAE2FF),
    secondary = Color(0xFFC0C6DD),
    secondaryContainer = Color(0xFF404659),
    onSecondaryContainer = Color(0xFFDCE2F9),
    tertiary = Color(0xFFE1BBDD),
    tertiaryContainer = Color(0xFF5A3E59),
    onTertiaryContainer = Color(0xFFFFD7F9),
    surface = Color(0xFF121318),
    surfaceContainer = Color(0xFF1E1F25),
    surfaceContainerHigh = Color(0xFF282A2F),
)

/** Rounder than the baseline, in the expressive manner. */
private val Xm5Shapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Xm5Theme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // Dynamic colour is there on every phone XM5 runs on (Android 12+); previews have no wallpaper.
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        LocalInspectionMode.current -> if (dark) FallbackDark else FallbackLight
        dark -> dynamicDarkColorScheme(context)
        else -> dynamicLightColorScheme(context)
    }
    // The expressive theme brings the expressive motion scheme with it.
    MaterialExpressiveTheme(colorScheme = scheme, shapes = Xm5Shapes, content = content)
}
