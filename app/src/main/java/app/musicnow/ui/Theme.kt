package app.musicnow.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFF1F6B4F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9EBDB),
    onPrimaryContainer = Color(0xFF07291C),
    secondary = Color(0xFF3C5A4D),
    secondaryContainer = Color(0xFFDCE9E1),
    onSecondaryContainer = Color(0xFF17211D),
    background = Color(0xFFFAF8F4),
    onBackground = Color(0xFF17211D),
    surface = Color(0xFFFAF8F4),
    onSurface = Color(0xFF17211D),
    onSurfaceVariant = Color(0xFF55625C),
    surfaceVariant = Color(0xFFE6E7E0),
    surfaceContainerLow = Color(0xFFF5F3EE),
    surfaceContainer = Color(0xFFF0EFE9),
    surfaceContainerHigh = Color(0xFFEAEAE3),
    surfaceContainerHighest = Color(0xFFE4E5DD),
    outlineVariant = Color(0xFFD5D8D0),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FD9B6),
    onPrimary = Color(0xFF07291C),
    primaryContainer = Color(0xFF1C4A38),
    onPrimaryContainer = Color(0xFFC9EBDB),
    secondary = Color(0xFFB4CCBF),
    secondaryContainer = Color(0xFF29372F),
    onSecondaryContainer = Color(0xFFDCE9E1),
    background = Color(0xFF101613),
    onBackground = Color(0xFFE5EAE6),
    surface = Color(0xFF101613),
    onSurface = Color(0xFFE5EAE6),
    onSurfaceVariant = Color(0xFFA3AFA8),
    surfaceVariant = Color(0xFF2A332E),
    surfaceContainerLow = Color(0xFF151C18),
    surfaceContainer = Color(0xFF19211D),
    surfaceContainerHigh = Color(0xFF202A25),
    surfaceContainerHighest = Color(0xFF28332D),
    outlineVariant = Color(0xFF35403A),
)

@Composable
fun MusicNowTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
