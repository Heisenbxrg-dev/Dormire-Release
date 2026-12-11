package app.dormire.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The phone app's palette: black page, raised greys, Dormire red accent, white and #B3B3B3 text. */
object Palette {
    val Background = Color.Black
    val Panel = Color(0xFF121212)
    val Raised = Color(0xFF1F1F1F)
    val Raised2 = Color(0xFF2A2A2A)
    val Raised3 = Color(0xFF3E3E3E)
    val Accent = Color(0xFFE50914)
    val Text = Color.White
    val Muted = Color(0xFFB3B3B3)
    val Destructive = Color(0xFFF15E6C)
}

@Composable
fun DormireTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent, onPrimary = Color.White,
            primaryContainer = Palette.Accent, onPrimaryContainer = Color.White,
            secondary = Color.White, onSecondary = Color.Black,
            background = Palette.Background, onBackground = Palette.Text,
            surface = Palette.Panel, onSurface = Palette.Text,
            surfaceVariant = Palette.Raised2, onSurfaceVariant = Palette.Muted,
            surfaceContainer = Palette.Raised, surfaceContainerHigh = Color(0xFF282828), surfaceContainerHighest = Palette.Raised3,
            outline = Color(0xFF727272), outlineVariant = Palette.Raised3, error = Color(0xFFF3727F),
        ),
        content = content,
    )
}
