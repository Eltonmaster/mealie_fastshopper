package io.github.eltonmaster.fastshopper.data

import io.github.eltonmaster.fastshopper.data.LabelTestEnv.Companion.dairy
import io.github.eltonmaster.fastshopper.data.LabelTestEnv.Companion.dairyOrder
import io.github.eltonmaster.fastshopper.data.LabelTestEnv.Companion.fruit
import io.github.eltonmaster.fastshopper.data.LabelTestEnv.Companion.milk
import io.github.eltonmaster.fastshopper.data.LabelTestEnv.Companion.milkFood
import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import io.github.eltonmaster.fastshopper.data.db.OpType
import io.github.eltonmaster.fastshopper.data.db.PendingOp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class MealieRepositoryLabelTest {
    @get:Rule val env = LabelTestEnv()
    private val api get() = env.api
    private val dao get() = env.dao
    private val repository get() = env.repository

    @Before fun cache() = runBlocking { env.cacheEverything() }

    private suspend fun labels() = dao.observeLabels().first()

    private suspend fun assertNothingChangedLocally() {
        assertEquals(listOf(dairy, fruit), labels())
        assertEquals(listOf(dairyOrder), dao.observeLabelOrder("l").first())
        assertEquals(milk, dao.item("milk"))
        assertEquals(milkFood, dao.food("f-milk"))
    }

    // ---- Update ----

    @Test fun updateSendsTheWholeLabelBackAndCachesIt() = runBlocking {
        repository.updateLabel("dairy", "Milk products", "#E53935").getOrThrow()

        assertEquals(listOf(labelJson("dairy", "Milk products", "#E53935")), api.updatedLabels)
        assertEquals(listOf(fruit, LabelEntity("dairy", "Milk products", "#E53935")), labels())
        assertEquals("Milk products", dao.item("milk")?.labelName)
        assertEquals("Milk products", dao.observeLabelOrder("l").first().single().name)
    }

    @Test fun renameTakesOverAColorChangedElsewhere() = runBlocking {
        api.labels["dairy"] = labelJson("dairy", "Dairy", "#000000")
        repository.updateLabel("dairy", "Milk products", null).getOrThrow()

        assertEquals(listOf(labelJson("dairy", "Milk products", "#000000")), api.updatedLabels)
        assertEquals("#000000", dao.label("dairy")?.color)
    }

    @Test fun rejectedUpdateChangesNothing() = runBlocking {
        for (code in listOf(403, 409)) {
            api.failure = { call -> httpError(code).takeIf { call.startsWith("updateLabel") } }
            val error = repository.updateLabel("dairy", "Milk products", null).exceptionOrNull()
            assertEquals(code, (error as HttpException).code())
            assertNothingChangedLocally()
        }
    }

    @Test fun offlineUpdateChangesNothing() = runBlocking {
        api.failure = { IOException("offline") }
        assertTrue(repository.updateLabel("dairy", "Milk products", null).exceptionOrNull() is IOException)
        assertNothingChangedLocally()
    }

    @Test fun updateOfADeletedLabelFailsAndForgetsIt() = runBlocking {
        api.labels.remove("dairy")
        val error = repository.updateLabel("dairy", "Milk products", null).exceptionOrNull()
        assertEquals(404, (error as HttpException).code())
        assertEquals(listOf(fruit), labels())
        assertNull(dao.item("milk")?.labelId)
    }

    // ---- Delete ----

    private suspend fun assertDairyIsForgotten() {
        assertEquals(listOf(fruit), labels())
        assertTrue(dao.observeLabelOrder("l").first().isEmpty())
        assertEquals(milk.copy(labelId = null, labelName = null), dao.item("milk"))
        assertEquals(milkFood.copy(labelId = null), dao.food("f-milk"))
    }

    @Test fun deleteForgetsTheLabel() = runBlocking {
        repository.deleteLabel("dairy").getOrThrow()
        assertEquals(setOf("fruit"), api.labels.keys)
        assertDairyIsForgotten()
    }

    @Test fun deletingAnAlreadyDeletedLabelSucceeds() = runBlocking {
        api.labels.remove("dairy")
        repository.deleteLabel("dairy").getOrThrow()
        assertDairyIsForgotten()
    }

    @Test fun forbiddenDeleteChangesNothing() = runBlocking {
        api.failure = { httpError(403) }
        assertEquals(403, (repository.deleteLabel("dairy").exceptionOrNull() as HttpException).code())
        assertNothingChangedLocally()
    }

    @Test fun offlineDeleteChangesNothing() = runBlocking {
        api.failure = { IOException("offline") }
        assertTrue(repository.deleteLabel("dairy").exceptionOrNull() is IOException)
        assertNothingChangedLocally()
    }

    @Test fun deleteSendsQueuedChangesFirst() = runBlocking {
        dao.upsertOp(PendingOp("milk", OpType.UPDATE, createdAt = 1))
        repository.deleteLabel("dairy").getOrThrow()
        assertEquals(listOf("updateItems milk", "deleteLabel dairy"), api.calls)
        assertTrue(dao.pendingOps().isEmpty())
        assertDairyIsForgotten()
    }

    @Test fun deleteDoesNotRunWhenQueuedChangesCannotBeSent() = runBlocking {
        val queued = PendingOp("milk", OpType.UPDATE, createdAt = 1)
        dao.upsertOp(queued)
        for (failure in listOf(IOException("offline"), httpError(403))) {
            api.failure = { call -> failure.takeIf { call.startsWith("updateItems") } }
            assertTrue(repository.deleteLabel("dairy").exceptionOrNull() is UnsentChangesException)
        }
        assertFalse(api.calls.any { it.startsWith("deleteLabel") })
        assertEquals(listOf(queued), dao.pendingOps())
        assertNothingChangedLocally()
    }

    // ---- Refresh ----

    @Test fun refreshLoadsOnlyTheLabels() = runBlocking {
        api.labels["bakery"] = labelJson("bakery", "Bakery", "#6D4C41")
        repository.refreshLabels().getOrThrow()
        assertEquals(listOf("getLabels"), api.calls)
        assertEquals(listOf(LabelEntity("bakery", "Bakery", "#6D4C41"), dairy, fruit), labels())
    }

    @Test fun failedRefreshKeepsTheLabels() = runBlocking {
        api.failure = { IOException("offline") }
        assertTrue(repository.refreshLabels().isFailure)
        assertNothingChangedLocally()
    }

    @Test fun staleRefreshDoesNotUndoARename() = runBlocking {
        api.whileLabelsAreOnTheirWay = { repository.updateLabel("dairy", "Milk products", null).getOrThrow() }
        repository.refreshLabels().getOrThrow()
        assertEquals(listOf(fruit, dairy.copy(name = "Milk products")), labels())
    }

    @Test fun staleCatalogDoesNotBringBackADeletedLabel() = runBlocking {
        api.whileLabelsAreOnTheirWay = {
            repository.deleteLabel("dairy").getOrThrow()
            api.foods.replaceAll { it.copy(labelId = null) } // what Mealie does with the foods
        }
        repository.refreshCatalog(force = true).getOrThrow()
        assertDairyIsForgotten()
    }

    @Test fun staleRefreshKeepsALabelCreatedMeanwhile() = runBlocking {
        api.whileLabelsAreOnTheirWay = { repository.createLabel("Bakery").getOrThrow() }
        repository.refreshLabels().getOrThrow()
        assertEquals(listOf("Bakery", "Dairy", "Fruit"), labels().map { it.name })
    }

    // ---- Deleted labels are never sent ----

    @Test fun addingWithADeletedLabelSendsNone() = runBlocking {
        repository.deleteLabel("dairy").getOrThrow()
        repository.addItem(
            AddRequest("l", foodId = null, newFoodName = "Yoghurt", quantity = 1.0, unitId = null, newUnitName = null, labelId = "dairy")
        )
        assertNull(api.createdFoods.single().labelId)
        repository.flush()
        assertNull(api.sentItems.single().labelId)
    }

    @Test fun editingWithADeletedLabelSendsNone() = runBlocking {
        repository.deleteLabel("dairy").getOrThrow()
        repository.editItem(
            EditRequest("milk", "f-milk", null, quantity = 2.0, unitId = null, newUnitName = null, labelId = "dairy", note = "")
        )
        repository.flush()
        val sent = api.sentItems.single()
        assertEquals(2.0, sent.quantity, 0.0)
        assertNull(sent.labelId)
    }
}
