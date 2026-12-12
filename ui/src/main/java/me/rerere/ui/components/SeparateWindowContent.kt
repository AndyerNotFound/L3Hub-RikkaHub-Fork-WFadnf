package me.rerere.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf

val LocalSeparateWindow = compositionLocalOf { false }

@Composable
fun SeparateWindowContent(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSeparateWindow provides true, content = content)
}

@Composable
internal fun SheetWindowTheme(content: @Composable () -> Unit) {
    SeparateWindowContent(content)
}
