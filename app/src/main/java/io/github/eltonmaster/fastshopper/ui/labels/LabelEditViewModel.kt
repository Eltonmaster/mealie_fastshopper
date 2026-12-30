package io.github.eltonmaster.fastshopper.ui.labels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.eltonmaster.fastshopper.data.LabelEdit
import io.github.eltonmaster.fastshopper.data.ListEdit
import io.github.eltonmaster.fastshopper.data.MealieRepository
import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import io.github.eltonmaster.fastshopper.data.toUserMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LabelEditUiState(
    val loading: Boolean = true,
    val labels: List<LabelEntity> = emptyList(),
    /** Why the labels couldn't be loaded. */
    val error: String? = null,
    /** The label whose edit dialog is open, as it was when it opened. */
    val editing: LabelEntity? = null,
    /** The "Delete …?" question is open on top of the edit dialog. */
    val confirmingDelete: Boolean = false,
    /** A save or delete is waiting for the server. */
    val working: Boolean = false,
    val dialogError: String? = null,
)

/** Edits and deletes labels, for the labels screen and the label picker of the add/edit sheet. */
class LabelEditViewModel(private val repository: MealieRepository) : ViewModel() {
    private val own = MutableStateFlow(LabelEditUiState())

    val state: StateFlow<LabelEditUiState> =
        combine(own, repository.observeLabels()) { s, labels -> s.copy(labels = labels) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LabelEditUiState())

    /** Reloads the labels from Mealie; called whenever the screen or the picker opens. */
    fun refresh() {
        own.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            val error = repository.refreshLabels().exceptionOrNull()
            own.update { it.copy(loading = false, error = error?.toUserMessage()) }
        }
    }

    fun edit(label: LabelEntity) {
        if (own.value.working) return
        own.update { it.copy(editing = label, confirmingDelete = false, dialogError = null) }
    }

    fun dismiss() {
        if (own.value.working) return
        own.update { it.copy(editing = null, confirmingDelete = false, dialogError = null) }
    }

    fun save(name: String, color: String?) {
        val label = own.value.editing ?: return
        val newName = ListEdit.cleanName(name) ?: return
        // Leave an untouched color to the server, in case someone else changed it meanwhile.
        val newColor = color?.takeIf { it != label.color }
        if (newName == label.name && newColor == null) return dismiss()
        submit(LabelEdit::saveError) { repository.updateLabel(label.id, newName, newColor) }
    }

    fun askDelete() {
        if (own.value.working) return
        own.update { it.copy(confirmingDelete = true, dialogError = null) }
    }

    /** Back from the delete question to the edit dialog. */
    fun cancelDelete() {
        if (own.value.working) return
        own.update { it.copy(confirmingDelete = false, dialogError = null) }
    }

    fun confirmDelete() {
        val label = own.value.editing ?: return
        submit(LabelEdit::deleteError) { repository.deleteLabel(label.id) }
    }

    /** Runs a server change for the open dialog: closes it on success, shows the error otherwise. */
    private fun submit(errorMessage: (Throwable) -> String, block: suspend () -> Result<Unit>) {
        if (own.value.working) return
        own.update { it.copy(working = true, dialogError = null) }
        viewModelScope.launch {
            block()
                .onSuccess { own.update { it.copy(working = false, editing = null, confirmingDelete = false) } }
                .onFailure { e -> own.update { it.copy(working = false, dialogError = errorMessage(e)) } }
        }
    }
}
