package io.github.eltonmaster.fastshopper.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    // ---- Labels ----

    private val dairy = LabelEntity("dairy", "Dairy", "#1E88E5")
    private val fruit = LabelEntity("fruit", "Fruit", "#43A047")

    private fun item(id: String, label: LabelEntity?) = ItemEntity(
        id = id, listId = "l", quantity = 1.0, note = id, display = "", checked = false, position = 0,
        foodId = null, foodName = null, unitId = null, unitName = null, unitAbbreviation = null,
        unitUseAbbreviation = false, labelId = label?.id, labelName = label?.name, updatedAt = "2026-12-30",
    )

    private val milk = item("milk", dairy)
    private val apple = item("apple", fruit)
    private val soap = item("soap", null)
    private val milkFood = FoodEntity("f-milk", "Milk", null, "dairy")
    private val appleFood = FoodEntity("f-apple", "Apple", "Apples", "fruit")

    private suspend fun cacheLabelledList() {
        dao.upsertList(ListEntity("l", "Groceries"))
        dao.replaceCatalog(listOf(milkFood, appleFood), emptyList(), listOf(dairy, fruit))
        dao.replaceListFromServer(
            "l",
            listOf(milk, apple, soap),
            listOf(LabelOrderEntity("l", "dairy", "Dairy", 0), LabelOrderEntity("l", "fruit", "Fruit", 1)),
            ownItemIds = emptySet(),
            syncedAt = 1,
        )
    }

    private suspend fun items() = dao.itemsOfList("l").associateBy { it.id }

    @Test fun updatingALabelReachesHeadersAndItsItemsOnly() = runBlocking {
        cacheLabelledList()
        dao.updateLabel("dairy", "Milk products", "#E53935")

        assertEquals(
            listOf(fruit, LabelEntity("dairy", "Milk products", "#E53935")),
            dao.observeLabels().first(),
        )
        assertEquals(
            listOf(LabelOrderEntity("l", "dairy", "Milk products", 0), LabelOrderEntity("l", "fruit", "Fruit", 1)),
            dao.observeLabelOrder("l").first(),
        )
        assertEquals(
            mapOf("milk" to milk.copy(labelName = "Milk products"), "apple" to apple, "soap" to soap),
            items(),
        )
    }

    @Test fun forgettingALabelKeepsItsItemsFoodsAndQueuedChanges() = runBlocking {
        cacheLabelledList()
        val queued = PendingOp("milk", OpType.UPDATE, createdAt = 7)
        dao.upsertOp(queued)
        dao.forgetLabel("dairy")

        assertEquals(listOf(fruit), dao.observeLabels().first())
        assertEquals(listOf(LabelOrderEntity("l", "fruit", "Fruit", 1)), dao.observeLabelOrder("l").first())
        assertEquals(
            mapOf("milk" to milk.copy(labelId = null, labelName = null), "apple" to apple, "soap" to soap),
            items(),
        )
        assertEquals(listOf(appleFood, milkFood.copy(labelId = null)), dao.observeFoods().first())
        assertEquals(listOf(queued), dao.pendingOps())
    }

    @Test fun refreshedLabelsReplaceTheCachedOnes() = runBlocking {
        cacheLabelledList()
        val renamed = fruit.copy(name = "Fruit & veg")
        val bakery = LabelEntity("bakery", "Bakery", null)
        dao.replaceLabels(listOf(renamed, bakery, dairy))

        assertEquals(listOf(bakery, dairy, renamed), dao.observeLabels().first())
        assertEquals(mapOf("milk" to milk, "apple" to apple, "soap" to soap), items())
        assertEquals(listOf(appleFood, milkFood), dao.observeFoods().first())
    }

    @Test fun labelMissingFromARefreshIsForgottenEverywhere() = runBlocking {
        cacheLabelledList()
        dao.replaceLabels(listOf(fruit))

        assertEquals(listOf(fruit), dao.observeLabels().first())
        assertEquals(milk.copy(labelId = null, labelName = null), items()["milk"])
        assertEquals(apple, items()["apple"])
        assertNull(dao.food("f-milk")?.labelId)
    }

    @Test fun refreshKeepsAnItemsLabelThatWasNeverCached() = runBlocking {
        cacheLabelledList()
        val frozen = item("peas", LabelEntity("frozen", "Frozen", null))
        dao.upsertItem(frozen)
        dao.replaceLabels(listOf(dairy, fruit))
        assertEquals(frozen, items()["peas"])
    }
}
