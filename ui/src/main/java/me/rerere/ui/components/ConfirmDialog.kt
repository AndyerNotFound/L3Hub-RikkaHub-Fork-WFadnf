package me.rerere.ui.components

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun RikkaConfirmDialog(
    show: Boolean,
    title: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: @Composable () -> Unit,
) {
    if (!show) {
        return
    }

    AnimatedAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = text,
        confirmButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen(onConfirm) }) {
                Text(confirmText)
            }
        },
        dismissButton = {
            val dismissThen = rememberDialogDismiss()
            TextButton(onClick = { dismissThen(onDismiss) }) {
                Text(dismissText)
            }
        }
    )
}
