package io.github.eltonmaster.fastshopper.ui.labels

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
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
class LabelEditDialogTest {
    @get:Rule val compose = createComposeRule()

    private val dairy = LabelEntity("1", "Dairy", "#123456")
    private val fruit = LabelEntity("2", "Fruit", "#43A047")
    private val saved = mutableListOf<Pair<String, String?>>()
    private var deletes = 0
    private var working by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    private fun show() = compose.setContent {
        MaterialTheme {
            LabelEditDialog(
                label = dairy,
                labels = listOf(dairy, fruit),
                working = working,
                error = error,
                onSave = { name, color -> saved += name to color },
                onDelete = { deletes++ },
                onDismiss = {},
            )
        }
    }

    private fun typeName(name: String) = compose.onNodeWithText("Name").performTextReplacement(name)

    @Test fun savesNameAndPickedColor() {
        show()
        compose.onNodeWithContentDescription("Current color").assertIsSelected()
        typeName("Milk products")
        compose.onNodeWithContentDescription("Red").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Red").assertIsSelected()
        compose.onNodeWithContentDescription("Current color").assertIsNotSelected()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(listOf<Pair<String, String?>>("Milk products" to "#E53935"), saved) }
    }

    @Test fun duplicateNameCannotBeSaved() {
        show()
        typeName("fruit")
        compose.onNodeWithText("A label with this name already exists.").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Name").performImeAction()
        typeName("Fruits")
        compose.onNodeWithText("A label with this name already exists.").assertDoesNotExist()
        compose.onNodeWithText("Save").assertIsEnabled()
        compose.runOnIdle { assertEquals(emptyList<Pair<String, String?>>(), saved) }
    }

    @Test fun blankNameCannotBeSaved() {
        show()
        typeName("   ")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Name").performImeAction()
        compose.runOnIdle { assertEquals(emptyList<Pair<String, String?>>(), saved) }
    }

    @Test fun failureKeepsWhatWasTyped() {
        show()
        typeName("Milk products")
        working = true
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
        compose.onNodeWithText("Save").assertDoesNotExist() // the spinner took its place
        working = false
        error = "Couldn't reach the server."
        compose.onNodeWithText("Couldn't reach the server.").assertExists()
        compose.onNodeWithText("Milk products").assertExists()
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    @Test fun deleteButtonOnlyAsks() {
        show()
        compose.onNodeWithText("Delete label").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, deletes) }
    }
}
