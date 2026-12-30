package io.github.eltonmaster.fastshopper.ui.list

import android.content.Context
import androidx.activity.ComponentDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.eltonmaster.fastshopper.data.MealieRepository
import io.github.eltonmaster.fastshopper.data.SettingsStore
import io.github.eltonmaster.fastshopper.data.db.AppDatabase
import io.github.eltonmaster.fastshopper.data.db.ItemEntity
import io.github.eltonmaster.fastshopper.ui.notify.NotificationHintViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import java.io.File

/** Swiping on the real list screen, with a real (in-memory) database and settings file. */
@RunWith(RobolectricTestRunner::class)
class SwipeToCheckScreenTest {
    private lateinit var settings: SettingsStore
    private lateinit var database: AppDatabase
    private val viewModels = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    // Outer rules, so the screen is gone before its database and settings are.
    @get:Rule(order = 0) val folder = TemporaryFolder()

    @get:Rule(order = 1) val data = object : ExternalResource() {
        override fun before() {
            settings = SettingsStore(PreferenceDataStoreFactory.create { File(folder.root, "test.preferences_pb") })
            database = Room.inMemoryDatabaseBuilder(
                ApplicationProvider.getApplicationContext<Context>(),
                AppDatabase::class.java,
            ).build()
            runBlocking { database.shoppingDao().upsertItem(milk) }
        }

        override fun after() {
            viewModels.viewModelStore.clear()
            database.close()
        }
    }

    @get:Rule(order = 2) val compose = createComposeRule()

    private val milk = ItemEntity(
        id = "milk", listId = "list", quantity = 1.0, note = "Milk", display = "Milk", checked = false,
        position = 0, foodId = null, foodName = null, unitId = null, unitName = null,
        unitAbbreviation = null, unitUseAbbreviation = false, labelId = null, labelName = null,
        updatedAt = null,
    )

    private fun showScreen() {
        val repository = MealieRepository(settings, database.shoppingDao(), scheduleSync = {})
        val factory = viewModelFactory {
            initializer { ShoppingListViewModel("list", repository, settings) }
            initializer { NotificationHintViewModel(settings) }
        }
        val viewModel = ViewModelProvider(viewModels, factory).let { provider ->
            // Put in the store up front: the hint would otherwise look for the app's container.
            provider[NotificationHintViewModel::class.java]
            provider[ShoppingListViewModel::class.java]
        }
        compose.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides viewModels) {
                MaterialTheme {
                    ShoppingListScreen("list", onAllLists = {}, onSwitchList = {}, viewModel = viewModel)
                }
            }
        }
        waitForText("Milk")
        waitFor { viewModel.swipeToCheck.value == expectedMode() }
    }

    private fun expectedMode(): SwipeToCheck = runBlocking {
        when {
            !settings.swipeToCheck.first() -> SwipeToCheck.OFF
            !settings.swipeHintDone.first() -> SwipeToCheck.EXPLAIN
            else -> SwipeToCheck.ON
        }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(timeoutMillis = 10_000) {
        compose.waitForIdle()
        condition()
    }

    private fun isShown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun waitForText(text: String) = waitFor { isShown(text) }

    private fun swipeRight() {
        compose.onNodeWithText("Milk").performTouchInput {
            down(Offset(width * 0.1f, centerY))
            repeat(10) { moveBy(Offset(width * 0.08f, 0f)) }
            up()
        }
    }

    private fun isChecked() = runBlocking { database.shoppingDao().item("milk")!!.checked }
    private fun isOn() = runBlocking { settings.swipeToCheck.first() }
    private fun isExplained() = runBlocking { settings.swipeHintDone.first() }

    @Test fun firstSwipeExplainsAndGotItChecks() {
        showScreen()
        swipeRight()
        waitForText("Got it")
        assertEquals(false, isChecked())

        compose.onNodeWithText("Got it").performClick()
        waitForText("Checked Milk")
        assertEquals(true, isChecked())
        waitFor { isExplained() }
        assertEquals(true, isOn())
        assertEquals(false, isShown("Got it"))
    }

    @Test fun goingBackChangesNothingAndExplainsAgainNextTime() {
        showScreen()
        swipeRight()
        waitForText("Got it")
        compose.runOnIdle {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        waitFor { !isShown("Got it") }
        waitFor { compose.onNodeWithText("Milk").fetchSemanticsNode().positionInRoot.x == 0f }
        assertEquals(listOf(false, true, false), listOf(isChecked(), isOn(), isExplained()))

        swipeRight()
        waitForText("Got it")
        assertEquals(false, isChecked())
    }

    @Test fun turnOffLeavesTheItemAndStopsTheGesture() {
        showScreen()
        swipeRight()
        waitForText("Turn off")
        compose.onNodeWithText("Turn off").performClick()
        waitFor { !isOn() && isExplained() }

        // The row is back in place and no longer follows a right swipe.
        waitFor { compose.onNodeWithText("Milk").fetchSemanticsNode().positionInRoot.x == 0f }
        swipeRight()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(false, isShown("Got it"))
        assertEquals(false, isShown("Checked Milk"))
        assertEquals(false, isChecked())
    }

    @Test fun laterSwipesCheckRightAwayAndUndoUnchecks() {
        runBlocking { settings.setSwipeHintDone() }
        showScreen()
        swipeRight()
        waitForText("Checked Milk")
        assertEquals(true, isChecked())
        assertEquals(false, isShown("Got it"))

        compose.onNodeWithText("Undo").performClick()
        waitFor { !isChecked() }
        waitForText("Milk")
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals("not checked again", false, isChecked())
        assertEquals(0f, compose.onNodeWithText("Milk").fetchSemanticsNode().positionInRoot.x)
    }

    @Test fun nothingHappensWhenTurnedOff() {
        runBlocking { settings.setSwipeToCheck(false) }
        showScreen()
        swipeRight()
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertEquals(false, isShown("Got it"))
        assertEquals(false, isChecked())
    }
}
