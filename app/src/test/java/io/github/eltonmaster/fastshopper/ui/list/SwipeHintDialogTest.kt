package io.github.eltonmaster.fastshopper.ui.list

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SwipeHintDialogTest {
    @get:Rule val compose = createComposeRule()

    private val answers = mutableListOf<String>()

    @Before fun show() = compose.setContent {
        MaterialTheme {
            SwipeHintDialog(
                onGotIt = { answers += "got it" },
                onTurnOff = { answers += "turn off" },
                onDismiss = { answers += "dismiss" },
            )
        }
    }

    @Test fun explainsBothDirectionsAndTheSetting() {
        listOf("right checks it off", "left deletes it", "Settings").forEach {
            compose.onNodeWithText(it, substring = true).assertIsDisplayed()
        }
    }

    @Test fun gotIt() {
        compose.onNodeWithText("Got it").performClick()
        compose.runOnIdle { assertEquals(listOf("got it"), answers) }
    }

    @Test fun turnOff() {
        compose.onNodeWithText("Turn off").performClick()
        compose.runOnIdle { assertEquals(listOf("turn off"), answers) }
    }
}
