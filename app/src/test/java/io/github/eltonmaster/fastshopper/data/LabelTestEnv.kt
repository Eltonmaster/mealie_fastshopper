package io.github.eltonmaster.fastshopper.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.eltonmaster.fastshopper.data.api.FoodRef
import io.github.eltonmaster.fastshopper.data.db.AppDatabase
import io.github.eltonmaster.fastshopper.data.db.FoodEntity
import io.github.eltonmaster.fastshopper.data.db.ItemEntity
import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import io.github.eltonmaster.fastshopper.data.db.LabelOrderEntity
import io.github.eltonmaster.fastshopper.data.db.ListEntity
import org.junit.rules.ExternalResource

/** The real repository on an in-memory database and a [FakeMealieApi], with two labels in both. */
class LabelTestEnv : ExternalResource() {
    val api = FakeMealieApi(labelJson("dairy", "Dairy", "#1E88E5"), labelJson("fruit", "Fruit", "#43A047"))
        .apply { foods += milkRef }
    lateinit var repository: MealieRepository
        private set
    lateinit var settingsStore: SettingsStore
        private set
    private lateinit var database: AppDatabase
    val dao get() = database.shoppingDao()

    override fun before() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        settingsStore = SettingsStore(context)
        repository = MealieRepository(settingsStore, dao, scheduleSync = {}, apiOverride = api)
    }

    override fun after() = database.close()

    /** Caches the labels, a food and a list "l" with one item, all labelled Dairy. */
    suspend fun cacheEverything() {
        dao.upsertList(ListEntity("l", "Groceries"))
        dao.replaceCatalog(listOf(milkFood), emptyList(), listOf(dairy, fruit))
        dao.replaceListFromServer("l", listOf(milk), listOf(dairyOrder), ownItemIds = emptySet(), syncedAt = 1)
    }

    companion object {
        val dairy = LabelEntity("dairy", "Dairy", "#1E88E5")
        val fruit = LabelEntity("fruit", "Fruit", "#43A047")
        val dairyOrder = LabelOrderEntity("l", "dairy", "Dairy", 0)
        val milkFood = FoodEntity("f-milk", "Milk", null, "dairy")
        private val milkRef = FoodRef("f-milk", "Milk", labelId = "dairy")
        val milk = ItemEntity(
            id = "milk", listId = "l", quantity = 1.0, note = "", display = "", checked = false, position = 0,
            foodId = "f-milk", foodName = "Milk", unitId = null, unitName = null, unitAbbreviation = null,
            unitUseAbbreviation = false, labelId = "dairy", labelName = "Dairy", updatedAt = "2026-12-30",
        )
    }
}
