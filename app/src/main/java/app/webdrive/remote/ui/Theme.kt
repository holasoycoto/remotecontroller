package app.webdrive.remote.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val background = Color(0xFF0E1217)
    val panel = Color(0xFF18202A)
    val stroke = Color(0xFF3A4654)
    val text = Color(0xFFE6EDF3)
    val dim = Color(0xFF8B98A5)
    val green = Color(0xFF3DDC84)
    val amber = Color(0xFFFFB300)
    val red = Color(0xFFFF5252)
    val blue = Color(0xFF4FC3F7)
}

private val DarkColors = darkColorScheme(
    primary = Palette.green,
    onPrimary = Color.Black,
    background = Palette.background,
    onBackground = Palette.text,
    surface = Palette.panel,
    onSurface = Palette.text,
    error = Palette.red
)

@Composable
fun RemoteControllerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
