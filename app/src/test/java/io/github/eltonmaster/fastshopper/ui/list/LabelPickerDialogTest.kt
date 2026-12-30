package io.github.eltonmaster.fastshopper.ui.list

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Tall enough for the dialogs; a wider screen makes text fields in dialogs hang (robolectric#8460).
@Config(qualifiers = "h891dp")
class LabelPickerDialogTest {
    @get:Rule val compose = createComposeRule()

    private val dairy = LabelEntity("1", "Dairy", "#1E88E5")
    private val fruit = LabelEntity("2", "Fruit", "#43A047")
    private val picked = mutableListOf<String?>()
    private val edited = mutableListOf<LabelEntity>()

    private fun show() = compose.setContent {
        MaterialTheme {
            LabelPickerDialog(
                labels = listOf(dairy, fruit),
                selectedId = null,
                creating = false,
                error = null,
                onPick = { picked += it },
                onCreate = {},
                onEdit = { edited += it },
                onDismiss = {},
            )
        }
    }

    private val hasEditLongPress = SemanticsMatcher("has a long press labelled Edit") {
        it.config.getOrNull(SemanticsActions.OnLongClick)?.label == "Edit"
    }
    private val hasNoLongPress = SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick)

    @Test fun longPressEditsWithoutPicking() {
        show()
        compose.onNodeWithText("Long press a label to edit it.").assertExists()
        compose.onNodeWithText("Dairy").assert(hasEditLongPress).performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(listOf(dairy), edited)
            assertEquals(emptyList<String?>(), picked)
        }
    }

    @Test fun tapPicks() {
        show()
        compose.onNodeWithText("Fruit").performClick()
        compose.runOnIdle {
            assertEquals(listOf<String?>("2"), picked)
            assertEquals(emptyList<LabelEntity>(), edited)
        }
    }

    @Test fun noLabelCannotBeEdited() {
        show()
        compose.onNodeWithText("No label").assert(hasNoLongPress).performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(emptyList<LabelEntity>(), edited) }
    }

    @Test fun createCannotBeEdited() {
        show()
        compose.onNodeWithText("Search or create a label").performTextInput("Bakery")
        compose.onNodeWithText("Create “Bakery”").assert(hasNoLongPress)
    }
}
