package io.github.eltonmaster.fastshopper.ui.list

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Explains the right swipe the first time someone does it, before anything is checked. */
@Composable
fun SwipeHintDialog(onGotIt: () -> Unit, onTurnOff: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Swipe to check off") },
        text = {
            Text(
                "Swiping an item to the right checks it off. Swiping it to the left deletes it. " +
                    "You can turn swiping right off in Settings."
            )
        },
        confirmButton = { TextButton(onClick = onGotIt) { Text("Got it") } },
        dismissButton = { TextButton(onClick = onTurnOff) { Text("Turn off") } },
    )
}
