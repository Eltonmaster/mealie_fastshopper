package io.github.eltonmaster.fastshopper.ui.labels

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import io.github.eltonmaster.fastshopper.data.LabelEdit
import io.github.eltonmaster.fastshopper.data.LabelTestEnv
import io.github.eltonmaster.fastshopper.data.httpError
import io.github.eltonmaster.fastshopper.data.labelJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** The labels screen with its real view model and repository, against a fake server. */
@RunWith(RobolectricTestRunner::class)
// Tall enough for the dialogs; a wider screen makes text fields in dialogs hang (robolectric#8460).
@Config(qualifiers = "h891dp")
class LabelsScreenTest {
    @get:Rule(order = 0) val env = LabelTestEnv()
    @get:Rule(order = 1) val compose = createComposeRule()

    private fun show() {
        val viewModel = LabelEditViewModel(env.repository)
        compose.setContent { MaterialTheme { LabelsScreen(onBack = {}, viewModel = viewModel) } }
    }

    private fun waitForText(text: String): SemanticsNodeInteraction {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithText(text)
    }

    private fun waitUntilGone(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty() }

    @Test fun loadsTheLabelsAndSavesAnEdit() {
        show()
        waitForText("Dairy").performClick()
        waitForText("Edit label")
        compose.onNodeWithText("Name").performTextReplacement(" Milk products ")
        compose.onNodeWithText("Save").performClick()
        waitUntilGone("Edit label")
        waitForText("Milk products")
        compose.onNodeWithText("Dairy").assertDoesNotExist()
        assertEquals(labelJson("dairy", "Milk products", "#1E88E5"), env.api.labels["dairy"])
    }

    @Test fun savingWithoutAChangeSendsNothing() {
        show()
        waitForText("Dairy").performClick()
        waitForText("Save").performClick()
        waitUntilGone("Edit label")
        assertFalse(env.api.calls.any { it.startsWith("updateLabel") })
    }

    @Test fun rejectedSaveKeepsTheDialogAndInput() {
        env.api.failure = { call -> httpError(403).takeIf { call.startsWith("updateLabel") } }
        show()
        waitForText("Dairy").performClick()
        waitForText("Name").performTextReplacement("Milk products")
        compose.onNodeWithText("Save").performClick()
        waitForText("Your Mealie user isn't allowed to edit labels.")
        compose.onNodeWithText("Milk products").assertExists() // the name field
        compose.onNodeWithText("Dairy").assertExists() // the row behind it
    }

    @Test fun deleteAsksFirst() {
        show()
        waitForText("Dairy").performClick()
        waitForText("Delete label").performScrollTo().performClick()
        waitForText(LabelEdit.deletePrompt("Dairy"))
        assertEquals(setOf("dairy", "fruit"), env.api.labels.keys)
        compose.onNodeWithText("Delete").performClick()
        waitUntilGone("Edit label")
        waitUntilGone("Dairy")
        compose.onNodeWithText("Fruit").assertExists()
        assertEquals(setOf("fruit"), env.api.labels.keys)
    }

    @Test fun failedDeleteIsExplained() {
        env.api.failure = { call -> httpError(403).takeIf { call.startsWith("deleteLabel") } }
        show()
        waitForText("Dairy").performClick()
        waitForText("Delete label").performScrollTo().performClick()
        waitForText("Delete").performClick()
        waitForText("Your Mealie user isn't allowed to delete labels.")
        assertEquals(setOf("dairy", "fruit"), env.api.labels.keys)
    }

    @Test fun loadErrorCanBeRetried() {
        env.api.failure = { IOException("offline") }
        show()
        waitForText("Couldn't reach the server.")
        env.api.failure = { null }
        compose.onNodeWithText("Try again").performClick()
        waitForText("Dairy")
    }

    @Test fun cachedLabelsAreShownWhenOffline() {
        runBlocking { env.cacheEverything() }
        env.api.failure = { IOException("offline") }
        show()
        waitForText("Dairy")
    }

    @Test fun saysWhenThereAreNoLabels() {
        env.api.labels.clear()
        show()
        waitForText("No labels yet. You can create one when adding an item to a list.")
    }
}
