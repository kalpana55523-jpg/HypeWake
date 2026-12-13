package com.hypewake.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = HypeWakeColors.PurpleBright,
    secondary = HypeWakeColors.Orange,
    background = HypeWakeColors.Background,
    surface = HypeWakeColors.Surface,
    onPrimary = HypeWakeColors.Text,
    onSecondary = HypeWakeColors.Background,
    onBackground = HypeWakeColors.Text,
    onSurface = HypeWakeColors.Text,
)

@Composable
fun HypeWakeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
