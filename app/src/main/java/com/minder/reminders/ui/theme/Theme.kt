package com.minder.reminders.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Colors = darkColorScheme(
    primary = Color(0xFFE8DCC5), onPrimary = Color(0xFF26231D),
    background = Color(0xFF101113), onBackground = Color(0xFFF0EFEB),
    surface = Color(0xFF1C1E21), onSurface = Color(0xFFF0EFEB),
    surfaceVariant = Color(0xFF282B30), onSurfaceVariant = Color(0xFFA3A6AB),
    error = Color(0xFFFFB4AB)
)

@Composable
fun MinderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Typography, content = content)
}
