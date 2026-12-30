package io.github.eltonmaster.fastshopper.ui.list

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ItemRowTest {
    @get:Rule val compose = createComposeRule()

    private val milk = RowItem(
        id = "milk", title = "Milk", subtitle = null, amount = "", quantity = 1.0, checked = false,
    )

    @Test fun longPressOpensTheItemForEditing() {
        var edits = 0
        compose.setContent {
            MaterialTheme { SwipeableRow(milk, onToggle = {}, onEdit = { edits++ }, onDelete = {}) }
        }
        compose.onNodeWithText("Milk").performTouchInput { longClick() }
        compose.runOnIdle { assertEquals(1, edits) }
    }
}
