package io.github.eltonmaster.fastshopper.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ShoppingDaoTest {
    private lateinit var database: AppDatabase
    private lateinit var dao: ShoppingDao

    @Before fun open() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        dao = database.shoppingDao()
    }

    @After fun close() = database.close()

    @Test fun replacingListsKeepsWhenTheyWereSynced() = runBlocking {
        dao.upsertList(ListEntity("l", "Groceries", lastSyncedAt = 42))
        dao.replaceLists(listOf(ListEntity("l", "Weekly shop")))
        assertEquals(listOf(ListEntity("l", "Weekly shop", lastSyncedAt = 42)), dao.allLists())
    }
}
