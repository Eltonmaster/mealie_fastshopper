package io.github.eltonmaster.fastshopper.ui.list

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    private val bread = milk.copy(id = "bread", title = "Bread")

    private var toggles by mutableIntStateOf(0)
    private var edits by mutableIntStateOf(0)
    private var deletes by mutableIntStateOf(0)
    private var checks by mutableIntStateOf(0)

    /**
     * A row that counts its callbacks. Every count gives the row new lambdas, like a sync does on
     * the real screen, and a callback that is out of date fails the test.
     */
    @Composable
    private fun CountingRow(
        item: RowItem = milk,
        swipeToCheck: Boolean = true,
        stepper: StepperState? = null,
        dragHandle: Modifier? = null,
        afterDelete: () -> Unit = {},
    ) {
        val current = listOf(toggles, edits, deletes, checks)
        val upToDate = { check(current == listOf(toggles, edits, deletes, checks)) { "Outdated callback" } }
        SwipeableRow(
            item = item,
            onToggle = { upToDate(); toggles++ },
            onEdit = { upToDate(); edits++ },
            onDelete = { upToDate(); deletes++; afterDelete() },
            onSwipeCheck = if (swipeToCheck) {
                { upToDate(); checks++ }
            } else null,
            stepper = stepper,
            onStep = {},
            dragHandle = dragHandle,
        )
    }

    private fun showRow(content: @Composable () -> Unit) = compose.setContent { MaterialTheme { content() } }

    private fun assertCalls(toggles: Int = 0, edits: Int = 0, deletes: Int = 0, checks: Int = 0) =
        compose.runOnIdle {
            assertEquals(
                "toggles, edits, deletes, checks",
                listOf(toggles, edits, deletes, checks),
                listOf(this.toggles, this.edits, this.deletes, this.checks),
            )
        }

    /** Drags the row sideways by a share of its width (negative is left) and keeps the finger down. */
    private fun drag(share: Float, title: String = "Milk", from: Float = 0.5f) {
        compose.onNodeWithText(title).performTouchInput { down(Offset(width * from, centerY)) }
        dragOn(share, title)
    }

    private fun dragOn(share: Float, title: String = "Milk") {
        compose.onNodeWithText(title).performTouchInput {
            repeat(10) { moveBy(Offset(width * share / 10, 0f)) }
        }
        compose.waitForIdle()
    }

    private fun release(title: String = "Milk") {
        compose.onNodeWithText(title).performTouchInput { up() }
        compose.waitForIdle()
    }

    /** Long enough for a swiped row that wasn't removed to slide back. */
    private fun waitForReturn() {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    private fun left(title: String = "Milk") = compose.onNodeWithText(title).fetchSemanticsNode().positionInRoot.x

    private fun assertInPlace(title: String = "Milk") = assertEquals("left edge of the row", 0f, left(title), 0.5f)

    @Test fun longPressOpensTheItemForEditing() {
        showRow { CountingRow() }
        compose.onNodeWithText("Milk").performTouchInput { longClick() }
        assertCalls(edits = 1)
        // The second one must reach the callback of the current composition.
        compose.onNodeWithText("Milk").performTouchInput { longClick() }
        assertCalls(edits = 2)
    }

    @Test fun screenReadersGetEditButNoTapOnTheRow() {
        showRow { CountingRow() }
        compose.onNodeWithText("Milk")
            .assertHasNoClickAction()
            .performSemanticsAction(SemanticsActions.OnLongClick)
        assertCalls(edits = 1)
    }

    @Test fun tappingAnOpenRowDoesNothing() {
        showRow { CountingRow() }
        compose.onNodeWithText("Milk").performTouchInput { click() }
        assertCalls()
    }

    @Test fun tappingACheckedRowDoesNothing() {
        showRow { CountingRow(milk.copy(checked = true)) }
        compose.onNodeWithText("Milk").performTouchInput { click() }
        assertCalls()
    }

    @Test fun checkboxTogglesOnce() {
        showRow { CountingRow() }
        compose.onNodeWithContentDescription("Milk").assertIsOff().performTouchInput { click() }
        assertCalls(toggles = 1)
    }

    @Test fun checkboxOfACheckedItemTogglesOnce() {
        showRow { CountingRow(milk.copy(checked = true)) }
        compose.onNodeWithContentDescription("Milk").performTouchInput { click() }
        assertCalls(toggles = 1)
    }

    @Test fun tappingTheAmountShowsTheStepper() {
        showRow { CountingRow(milk.copy(amount = "2", quantity = 2.0), stepper = StepperState()) }
        compose.onNodeWithText("2").performClick()
        compose.onNodeWithContentDescription("Increase amount").assertIsDisplayed()
        assertCalls()
    }

    @Test fun swipeRightChecksOnceAndTheRowReturns() {
        showRow { CountingRow() }
        drag(0.8f, from = 0.1f)
        release()
        assertCalls(checks = 1)
        waitForReturn()
        assertCalls(checks = 1)
        assertInPlace()
        // The row still works afterwards.
        drag(0.8f, from = 0.1f)
        release()
        assertCalls(checks = 2)
    }

    @Test fun swipeRightNeedsTheFingerToLetGo() {
        showRow { CountingRow() }
        drag(0.8f, from = 0.1f)
        assertTrue("the row follows the finger", left() > 0f)
        compose.onNodeWithContentDescription("Check off").assertExists()
        compose.onNodeWithContentDescription("Delete").assertDoesNotExist()
        assertCalls()
        dragOn(-0.7f)
        release()
        waitForReturn()
        assertCalls()
        assertInPlace()
    }

    @Test fun swipeAboveTheThresholdButBelowHalfCounts() {
        showRow { CountingRow() }
        // Touch slop takes a little off the distance: this moves the row by 40 to 50 %.
        drag(0.5f, from = 0.1f)
        val moved = left() / compose.onNodeWithText("Milk").fetchSemanticsNode().size.width
        assertTrue("moved by $moved", moved > 0.4f && moved < 0.5f)
        release()
        assertCalls(checks = 1)
    }

    @Test fun shortSwipeRightDoesNothing() {
        showRow { CountingRow() }
        drag(0.35f)
        assertTrue("the row follows the finger", left() > 0f)
        release()
        waitForReturn()
        assertCalls()
        assertInPlace()
    }

    @Test fun shortQuickFlicksDoNothing() {
        showRow { CountingRow() }
        listOf(0.35f, -0.35f).forEach { share ->
            compose.onNodeWithText("Milk").performTouchInput {
                down(center)
                repeat(4) { moveBy(Offset(width * share / 4, 0f), delayMillis = 8) }
                up()
            }
            waitForReturn()
            assertCalls()
            assertInPlace()
        }
    }

    @Test fun swipeRightDoesNothingWhenTurnedOff() {
        showRow { CountingRow(swipeToCheck = false) }
        assertRightSwipeDoesNothing()
    }

    @Test fun swipeRightDoesNothingOnACheckedItem() {
        showRow { CountingRow(milk.copy(checked = true)) }
        assertRightSwipeDoesNothing()
    }

    private fun assertRightSwipeDoesNothing() {
        drag(0.8f, from = 0.1f)
        assertInPlace()
        release()
        waitForReturn()
        assertCalls()
        assertInPlace()
    }

    @Test fun reorderModeIgnoresEverything() {
        showRow { CountingRow(dragHandle = Modifier) }
        assertRightSwipeDoesNothing()
        drag(-0.8f, from = 0.9f)
        assertInPlace()
        release()
        compose.onNodeWithText("Milk").performTouchInput { longClick() }
        compose.onNodeWithText("Milk").performTouchInput { click(Offset(28.dp.toPx(), centerY)) }
        waitForReturn()
        assertCalls()
    }

    @Test fun swipeLeftDeletesOnce() {
        showRow { CountingRow() }
        drag(-0.8f, from = 0.9f)
        compose.onNodeWithContentDescription("Delete").assertExists()
        compose.onNodeWithContentDescription("Check off").assertDoesNotExist()
        assertCalls()
        release()
        assertCalls(deletes = 1)
        // Nothing removed the row here, as when a delete fails: it has to come back.
        waitForReturn()
        assertCalls(deletes = 1)
        assertInPlace()
    }

    @Test fun swipeLeftDeletesWhenSwipeToCheckIsOff() {
        showRow { CountingRow(swipeToCheck = false) }
        drag(-0.8f, from = 0.9f)
        release()
        waitForReturn()
        assertCalls(deletes = 1)
    }

    @Test fun swipeLeftDeletesACheckedItem() {
        showRow { CountingRow(milk.copy(checked = true)) }
        drag(-0.8f, from = 0.9f)
        release()
        waitForReturn()
        assertCalls(deletes = 1)
    }

    @Test fun undoneDeleteShowsANormalRow() {
        var rows by mutableStateOf(listOf(milk, bread))
        showRow {
            LazyColumn {
                items(rows, key = { it.id }) { item ->
                    CountingRow(item, afterDelete = { rows = rows - item })
                }
            }
        }
        drag(-0.8f, from = 0.9f)
        release()
        assertCalls(deletes = 1)
        compose.onNodeWithText("Milk").assertDoesNotExist()
        compose.onNodeWithText("Bread").assertIsDisplayed()

        compose.runOnIdle { rows = listOf(milk, bread) }
        compose.onNodeWithText("Milk").assertIsDisplayed()
        assertInPlace()
        waitForReturn()
        assertCalls(deletes = 1)
        compose.onNodeWithText("Milk").assertIsDisplayed()

        // And it can be deleted again.
        drag(-0.8f, from = 0.9f)
        release()
        assertCalls(deletes = 2)
    }
}
