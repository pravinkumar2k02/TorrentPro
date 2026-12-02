package com.torrentpro.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.torrentpro.app.data.model.ThemeMode

// Used before Android 12, which cannot take colours from the wallpaper
private val FallbackLight = lightColorScheme(
    primary = Color(0xFF006879),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA9EDFF),
    onPrimaryContainer = Color(0xFF001F26),
    secondary = Color(0xFF4B6269),
    secondaryContainer = Color(0xFFCEE7EF),
    onSecondaryContainer = Color(0xFF061F25),
    tertiary = Color(0xFF855400),
    tertiaryContainer = Color(0xFFFFDDB6),
    background = Color(0xFFF6FAFB),
    surface = Color(0xFFF6FAFB),
    surfaceContainerLow = Color(0xFFF0F4F6),
    surfaceContainer = Color(0xFFEAEFF0),
    surfaceContainerHigh = Color(0xFFE4E9EB),
    surfaceContainerHighest = Color(0xFFDEE3E5)
)

private val FallbackDark = darkColorScheme(
    primary = Color(0xFF55D6F4),
    onPrimary = Color(0xFF003640),
    primaryContainer = Color(0xFF004E5C),
    onPrimaryContainer = Color(0xFFA9EDFF),
    secondary = Color(0xFFB2CBD3),
    secondaryContainer = Color(0xFF334A51),
    onSecondaryContainer = Color(0xFFCEE7EF),
    tertiary = Color(0xFFFFB95C),
    tertiaryContainer = Color(0xFF653E00),
    background = Color(0xFF0E1416),
    surface = Color(0xFF0E1416),
    surfaceContainerLow = Color(0xFF171C1E),
    surfaceContainer = Color(0xFF1B2022),
    surfaceContainerHigh = Color(0xFF252B2D),
    surfaceContainerHighest = Color(0xFF303638)
)

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Material 3 Expressive, with colours from the wallpaper on Android 12 and newer. */
@Composable
fun TorrentProTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = isDarkTheme(mode)
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> FallbackDark
        else -> FallbackLight
    }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = MotionScheme.expressive(), content = content)
}
