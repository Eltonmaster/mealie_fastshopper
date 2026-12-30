package io.github.eltonmaster.fastshopper.ui.list

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import io.github.eltonmaster.fastshopper.data.LabelTestEnv
import io.github.eltonmaster.fastshopper.ui.labels.LabelEditViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Editing labels from the label picker of the sheet, with real view models and a fake server. */
@RunWith(RobolectricTestRunner::class)
// Tall enough for the dialogs; a wider screen makes text fields in dialogs hang (robolectric#8460).
@Config(qualifiers = "h891dp")
class AddItemSheetLabelTest {
    @get:Rule(order = 0) val env = LabelTestEnv()
    @get:Rule(order = 1) val compose = createComposeRule()

    @Before fun cache() = runBlocking { env.cacheEverything() }

    /** Opens the sheet; [editItemId] opens it for editing that item. */
    private fun show(editItemId: String? = null) {
        val viewModel = AddItemViewModel("l", env.repository, editItemId)
        val labelEditor = LabelEditViewModel(env.repository)
        compose.setContent {
            MaterialTheme {
                AddItemSheet(
                    listId = "l",
                    listName = "Groceries",
                    onDismiss = {},
                    onMessage = {},
                    labelEditor = labelEditor,
                    viewModel = viewModel,
                )
            }
        }
    }

    private fun waitForText(text: String): SemanticsNodeInteraction {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithText(text)
    }

    private fun waitUntilGone(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    @Test fun renamingKeepsTheSelectionAndReturnsToThePicker() {
        show()
        waitForText("Label: none").performClick()
        waitForText("Dairy").performClick()
        waitForText("Label: Dairy").performClick()
        waitForText("Dairy").performTouchInput { longClick() }
        waitForText("Name").performTextReplacement("Milk products")
        compose.onNodeWithText("Save").performClick()
        waitUntilGone("Edit label")

        waitForText("Milk products").assertExists()
        compose.onNodeWithContentDescription("Selected").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        waitForText("Label: Milk products")
    }

    private fun deleteDairyFromThePicker() {
        waitForText("Label: Dairy").performClick()
        waitForText("Dairy").performTouchInput { longClick() }
        waitForText("Delete label").performScrollTo().performClick()
        waitForText("Delete").performClick()
        waitUntilGone("Edit label")
        waitForText("Label: none")
    }

    @Test fun deletingTheSelectedLabelSelectsNone() {
        show()
        waitForText("Label: none").performClick()
        waitForText("Dairy").performClick()
        deleteDairyFromThePicker()
    }

    @Test fun deletingTheEditedItemsLabelSelectsNone() {
        show(editItemId = "milk")
        deleteDairyFromThePicker()
    }
}
