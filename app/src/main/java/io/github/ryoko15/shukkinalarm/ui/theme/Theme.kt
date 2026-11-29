package io.github.ryoko15.shukkinalarm.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Amber = Color(0xFFFFB300)
private val AmberDark = Color(0xFF8A5A00)
private val Warning = Color(0xFFD84315)

private val DarkColors = darkColorScheme(
    primary = Amber,
    onPrimary = Color(0xFF231A00),
    primaryContainer = AmberDark,
    onPrimaryContainer = Color(0xFFFFDEA6),
    error = Color(0xFFFF8A65),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF7A5200),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDEA6),
    onPrimaryContainer = Color(0xFF261900),
    error = Warning,
)

@Composable
fun ShukkinAlarmTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
