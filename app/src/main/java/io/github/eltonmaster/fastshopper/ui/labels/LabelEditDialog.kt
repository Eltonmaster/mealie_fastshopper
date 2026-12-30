package io.github.eltonmaster.fastshopper.ui.labels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.eltonmaster.fastshopper.data.LabelEdit
import io.github.eltonmaster.fastshopper.data.ListEdit
import io.github.eltonmaster.fastshopper.data.db.LabelEntity

/** Shows the edit dialog, and the delete question on top of it, while [viewModel] has one open. */
@Composable
fun LabelEditDialogs(viewModel: LabelEditViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val label = state.editing ?: return
    // Stays open below the delete question, so going back keeps what was typed.
    LabelEditDialog(
        label = label,
        labels = state.labels,
        working = state.working && !state.confirmingDelete,
        error = state.dialogError.takeUnless { state.confirmingDelete },
        onSave = viewModel::save,
        onDelete = viewModel::askDelete,
        onDismiss = viewModel::dismiss,
    )
    if (state.confirmingDelete) {
        DeleteLabelDialog(
            name = label.name,
            working = state.working,
            error = state.dialogError,
            onConfirm = viewModel::confirmDelete,
            onDismiss = viewModel::cancelDelete,
        )
    }
}

/** Changes a label's name and color. [labels] are all labels, to notice a name that's taken. */
@Composable
fun LabelEditDialog(
    label: LabelEntity,
    labels: List<LabelEntity>,
    working: Boolean,
    error: String?,
    onSave: (name: String, color: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable(label.id) { mutableStateOf(label.name) }
    var color by rememberSaveable(label.id) { mutableStateOf(label.color) }
    val duplicate = LabelEdit.isDuplicate(labels, label, name)
    val canSave = !working && !duplicate && ListEdit.cleanName(name) != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit label") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    enabled = !working,
                    isError = duplicate,
                    supportingText = if (duplicate) {
                        { Text("A label with this name already exists.") }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (canSave) onSave(name, color) }),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                Text("Color", style = MaterialTheme.typography.labelLarge)
                ColorChoice(
                    choices = remember(label.color) { LabelColors.choices(label.color) },
                    selected = color,
                    enabled = !working,
                    onSelect = { color = it },
                )
                TextButton(
                    onClick = onDelete,
                    enabled = !working,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete label") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, color) }, enabled = canSave) {
                if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !working) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorChoice(
    choices: List<LabelColor>,
    selected: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    FlowRow(Modifier.selectableGroup()) {
        choices.forEach { choice ->
            Swatch(
                choice = choice,
                selected = LabelColors.same(choice.hex, selected),
                enabled = enabled,
                onSelect = { onSelect(choice.hex) },
            )
        }
    }
}

@Composable
private fun Swatch(choice: LabelColor, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val color = remember(choice) { LabelColors.parse(choice.hex) } ?: return
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .semantics { contentDescription = choice.name },
    ) {
        Box(Modifier.size(32.dp).background(color, CircleShape))
        if (selected) {
            Box(Modifier.size(40.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
            Icon(
                Icons.Filled.Check,
                contentDescription = null, // "selected" is read out from the swatch itself
                tint = if (color.luminance() > 0.3f) Color.Black else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun DeleteLabelDialog(
    name: String,
    working: Boolean,
    error: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
        title = { Text("Delete label?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(LabelEdit.deletePrompt(name))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = !working,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                if (working) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !working) { Text("Cancel") }
        },
    )
}
