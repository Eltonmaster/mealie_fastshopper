package io.github.eltonmaster.fastshopper.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SwipeToCheckSettingTest {
    @get:Rule val compose = createComposeRule()

    private var enabled by mutableStateOf<Boolean?>(null)

    @Test fun switchesOnceLoaded() {
        compose.setContent { MaterialTheme { SwipeToCheckSetting(enabled, onChange = { enabled = it }) } }
        val row = compose.onNodeWithText("Swipe right to check off")
        row.assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        row.assertIsOn().performClick()
        row.assertIsOff().performClick()
        row.assertIsOn()
    }
}
