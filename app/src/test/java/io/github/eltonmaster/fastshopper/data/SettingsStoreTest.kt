package io.github.eltonmaster.fastshopper.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var store: SettingsStore

    @Before fun create() {
        store = SettingsStore(PreferenceDataStoreFactory.create { File(folder.root, "settings.preferences_pb") })
    }

    @Test fun swipeToCheckIsOnAndUnexplainedAtFirst() = runBlocking {
        assertTrue(store.swipeToCheck.first())
        assertFalse(store.swipeHintDone.first())
    }

    @Test fun signingOutKeepsTheSwipeSettings() = runBlocking {
        store.setDefaultList("groceries")
        store.setSwipeToCheck(false)
        store.setSwipeHintDone()
        store.clear()
        assertNull(store.settings.first().defaultListId)
        assertFalse(store.swipeToCheck.first())
        assertTrue(store.swipeHintDone.first())
    }

    @Test fun signingOutKeepsTheDefaultsToo() = runBlocking {
        store.setDefaultList("groceries")
        store.clear()
        assertTrue(store.swipeToCheck.first())
        assertFalse(store.swipeHintDone.first())
    }

    @Test fun turningItOnAgainDoesNotExplainAgain() = runBlocking {
        store.setSwipeHintDone()
        store.setSwipeToCheck(false)
        store.setSwipeToCheck(true)
        assertEquals(true to true, store.swipeToCheck.first() to store.swipeHintDone.first())
    }
}
