package io.github.eltonmaster.fastshopper.data

import io.github.eltonmaster.fastshopper.data.api.FoodCreate
import io.github.eltonmaster.fastshopper.data.api.FoodRef
import io.github.eltonmaster.fastshopper.data.api.ItemWrite
import io.github.eltonmaster.fastshopper.data.api.LabelCreate
import io.github.eltonmaster.fastshopper.data.api.LabelRef
import io.github.eltonmaster.fastshopper.data.api.MealieApi
import io.github.eltonmaster.fastshopper.data.api.Page
import io.github.eltonmaster.fastshopper.data.api.ShoppingList
import io.github.eltonmaster.fastshopper.data.api.ShoppingListCreate
import io.github.eltonmaster.fastshopper.data.api.ShoppingListSummary
import io.github.eltonmaster.fastshopper.data.api.UnitCreate
import io.github.eltonmaster.fastshopper.data.api.UnitRef
import io.github.eltonmaster.fastshopper.data.api.UserSelf
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

fun httpError(code: Int) = HttpException(Response.error<Any>(code, "".toResponseBody()))

fun labelJson(id: String, name: String, color: String) = JsonObject(
    mapOf("name" to name, "color" to color, "groupId" to "g1", "id" to id).mapValues { JsonPrimitive(it.value) }
)

/** A Mealie server in memory, as far as labels go; other calls answer empty or aren't supported. */
class FakeMealieApi(vararg labels: JsonObject) : MealieApi {
    val labels = labels.associateBy { it.text("id")!! }.toMutableMap()
    val foods = mutableListOf<FoodRef>()

    /** Every call in order, e.g. "deleteLabel dairy". */
    val calls = mutableListOf<String>()
    val updatedLabels = mutableListOf<JsonObject>()
    val createdFoods = mutableListOf<FoodCreate>()
    val sentItems = mutableListOf<ItemWrite>()

    /** Makes a call fail, by its name in [calls]. */
    var failure: (String) -> Exception? = { null }

    /** Runs once after [getLabels] read its answer but before it arrives. */
    var whileLabelsAreOnTheirWay: (suspend () -> Unit)? = null

    private fun call(name: String) {
        calls += name
        failure(name)?.let { throw it }
    }

    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull
    private fun ok(): ResponseBody = "{}".toResponseBody()

    override suspend fun getLabels(page: Int, perPage: Int): Page<LabelRef> {
        call("getLabels")
        val answer = labels.values.map { LabelRef(it.text("id")!!, it.text("name")!!, it.text("color")) }
        whileLabelsAreOnTheirWay?.let { action ->
            whileLabelsAreOnTheirWay = null
            action()
        }
        return Page(answer)
    }

    override suspend fun createLabel(label: LabelCreate): LabelRef {
        call("createLabel ${label.name}")
        val id = "new-${label.name}"
        labels[id] = labelJson(id, label.name, label.color)
        return LabelRef(id, label.name, label.color)
    }

    override suspend fun getLabelJson(id: String): JsonObject {
        call("getLabelJson $id")
        return labels[id] ?: throw httpError(404)
    }

    override suspend fun updateLabel(id: String, label: JsonObject): ResponseBody {
        call("updateLabel $id")
        if (id !in labels) throw httpError(404)
        if (label.text("groupId") == null) throw httpError(422)
        updatedLabels += label
        labels[id] = label
        return ok()
    }

    override suspend fun deleteLabel(id: String): ResponseBody {
        call("deleteLabel $id")
        labels.remove(id) ?: throw httpError(404)
        return ok()
    }

    override suspend fun getFoods(page: Int, perPage: Int): Page<FoodRef> {
        call("getFoods")
        return Page(foods.toList())
    }

    override suspend fun createFood(food: FoodCreate): FoodRef {
        call("createFood ${food.name}")
        createdFoods += food
        return FoodRef("new-${food.name}", food.name, labelId = food.labelId).also { foods += it }
    }

    override suspend fun getUnits(page: Int, perPage: Int): Page<UnitRef> {
        call("getUnits")
        return Page()
    }

    override suspend fun createItem(item: ItemWrite): ResponseBody {
        call("createItem ${item.id}")
        sentItems += item
        return ok()
    }

    override suspend fun updateItems(items: List<ItemWrite>): ResponseBody {
        call("updateItems ${items.joinToString { it.id }}")
        sentItems += items
        return ok()
    }

    override suspend fun deleteItems(ids: List<String>): ResponseBody {
        call("deleteItems ${ids.joinToString()}")
        return ok()
    }

    override suspend fun getShoppingLists(
        page: Int, perPage: Int, orderBy: String, orderDirection: String,
    ): Page<ShoppingListSummary> {
        call("getShoppingLists")
        return Page()
    }

    override suspend fun getSelf(): UserSelf = unsupported()
    override suspend fun getShoppingList(id: String): ShoppingList = unsupported()
    override suspend fun createUnit(unit: UnitCreate): UnitRef = unsupported()
    override suspend fun createShoppingList(list: ShoppingListCreate): ShoppingListSummary = unsupported()
    override suspend fun getShoppingListJson(id: String): JsonObject = unsupported()
    override suspend fun updateShoppingList(id: String, list: JsonObject): ResponseBody = unsupported()
    override suspend fun deleteShoppingList(id: String): ResponseBody = unsupported()

    private fun unsupported(): Nothing = throw UnsupportedOperationException("Not part of the fake")
}
