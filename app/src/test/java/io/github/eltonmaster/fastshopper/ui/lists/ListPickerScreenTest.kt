package io.github.eltonmaster.fastshopper.ui.lists

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.eltonmaster.fastshopper.data.LabelTestEnv
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ListPickerScreenTest {
    @get:Rule(order = 0) val env = LabelTestEnv()
    @get:Rule(order = 1) val compose = createComposeRule()

    @Test fun menuOpensTheLabels() {
        var opened = 0
        val viewModel = ListPickerViewModel(env.repository, env.settingsStore)
        compose.setContent {
            MaterialTheme {
                ListPickerScreen(
                    onOpenList = {},
                    onSignedOut = {},
                    onOpenSettings = {},
                    onOpenLabels = { opened++ },
                    viewModel = viewModel,
                )
            }
        }
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Edit labels").performClick()
        compose.runOnIdle { assertEquals(1, opened) }
    }
}
