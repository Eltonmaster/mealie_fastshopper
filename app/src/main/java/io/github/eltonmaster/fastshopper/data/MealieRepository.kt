package io.github.eltonmaster.fastshopper.data

import io.github.eltonmaster.fastshopper.data.api.FoodCreate
import io.github.eltonmaster.fastshopper.data.api.ItemWrite
import io.github.eltonmaster.fastshopper.data.api.LabelCreate
import io.github.eltonmaster.fastshopper.data.api.UnitCreate
import io.github.eltonmaster.fastshopper.data.api.MealieApi
import io.github.eltonmaster.fastshopper.data.api.MealieClient
import io.github.eltonmaster.fastshopper.data.api.ShoppingList
import io.github.eltonmaster.fastshopper.data.api.ShoppingListCreate
import io.github.eltonmaster.fastshopper.data.api.ShoppingListItem
import io.github.eltonmaster.fastshopper.data.api.ShoppingListSummary
import io.github.eltonmaster.fastshopper.data.api.UserSelf
import io.github.eltonmaster.fastshopper.data.db.ContainerHistory
import io.github.eltonmaster.fastshopper.data.db.FoodEntity
import io.github.eltonmaster.fastshopper.data.db.ItemEntity
import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import io.github.eltonmaster.fastshopper.data.db.UnitEntity
import io.github.eltonmaster.fastshopper.data.db.LabelOrderEntity
import io.github.eltonmaster.fastshopper.data.db.ListEntity
import io.github.eltonmaster.fastshopper.data.db.OpType
import io.github.eltonmaster.fastshopper.data.db.PendingOp
import io.github.eltonmaster.fastshopper.data.db.ShoppingDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import retrofit2.HttpException
import java.io.IOException
import java.net.UnknownHostException
import java.util.UUID
import javax.net.ssl.SSLException

data class AddRequest(
    val listId: String,
    /** An existing Mealie food, or null together with [newFoodName]. */
    val foodId: String?,
    val newFoodName: String?,
    val quantity: Double,
    val unitId: String?,
    val newUnitName: String?,
    val labelId: String?,
)

data class EditRequest(
    val itemId: String,
    /** An existing Mealie food, or null together with [newFoodName] (or neither for a plain note item). */
    val foodId: String?,
    val newFoodName: String?,
    val quantity: Double,
    val unitId: String?,
    val newUnitName: String?,
    val labelId: String?,
    val note: String,
)

data class AddResult(
    /** Set when a new food or unit couldn't be created on the server and went into the note instead. */
    val fellBackToNote: Boolean,
)

/** A list's unseen "new"/"changed" items, for its notification. */
data class ListChanges(val listId: String, val listName: String, val items: List<ItemEntity>)

class NotConfiguredException : IllegalStateException("App is not connected to a Mealie server")

/** Queued changes had to be sent before a label can be deleted, but couldn't be. */
class UnsentChangesException(cause: Throwable? = null) : IllegalStateException(
    "Your latest changes couldn't be sent to Mealie yet, so the label wasn't deleted. " +
        "Check your connection and try again.",
    cause,
)

class MealieRepository(
    private val settingsStore: SettingsStore,
    private val dao: ShoppingDao,
    private val scheduleSync: () -> Unit,
    /** Stands in for the server in tests; by default the app connects with the saved login. */
    private val apiOverride: MealieApi? = null,
) {
    private val apiLock = Mutex()
    private val syncLock = Mutex()
    private var cachedKey: Pair<String, String>? = null
    private var cachedApi: MealieApi? = null

    private suspend fun api(): MealieApi = apiOverride ?: apiLock.withLock {
        val settings = settingsStore.settings.first()
        val url = settings.serverUrl
        val token = settings.token
        if (url.isNullOrBlank() || token.isNullOrBlank()) throw NotConfiguredException()
        val key = url to token
        cachedApi?.takeIf { cachedKey == key } ?: MealieClient.create(url, token).also {
            cachedApi = it
            cachedKey = key
        }
    }

    // ---- Setup -------------------------------------------------------------------------------

    /** Checks a server URL + token pair without saving it. */
    suspend fun verify(serverUrl: String, token: String): Result<UserSelf> =
        runCatching { MealieClient.create(serverUrl, token).getSelf() }

    suspend fun signOut() {
        dao.clearAll()
        settingsStore.clear()
    }

    // ---- Reading -----------------------------------------------------------------------------

    fun observeLists(): Flow<List<ListEntity>> = dao.observeLists()
    fun observeItems(listId: String): Flow<List<ItemEntity>> = dao.observeItems(listId)
    fun observeLabelOrder(listId: String): Flow<List<LabelOrderEntity>> = dao.observeLabelOrder(listId)
    fun observePendingCount(): Flow<Int> = dao.observePendingCount()

    suspend fun shoppingLists(): Result<List<ShoppingListSummary>> = runCatching {
        val lists = api().getShoppingLists().items
        dao.replaceLists(lists.map { ListEntity(it.id, it.name ?: "Unnamed list") })
        lists
    }

    /** Sends queued changes, then pulls the list from the server into the local cache. */
    suspend fun sync(listId: String): Result<Unit> = runCatching {
        syncLock.withLock {
            // Changes this phone sends now are its own, not someone else's: never mark them.
            val own = dao.pendingItemIds().toSet()
            flushLocked()
            val list = api().getShoppingList(listId)
            val known = dao.itemIds(listId).toSet()
            val items = list.toItemEntities()
            dao.replaceListFromServer(listId, items, list.toLabelOrder(), own, System.currentTimeMillis())
            // Learn the usual container from items we haven't seen before, whoever added them.
            val now = System.currentTimeMillis()
            items.filter { it.id !in known && it.foodId != null }
                .forEach { recordHistory(it.foodId!!, it.unitId, now) }
            clearExpiredLocked(listId)
        }
    }

    // ---- Catalog for the add sheet ----------------------------------------------------------

    fun observeFoods(): Flow<List<FoodEntity>> = dao.observeFoods()
    fun observeUnits(): Flow<List<UnitEntity>> = dao.observeUnits()
    fun observeLabels(): Flow<List<LabelEntity>> = dao.observeLabels()
    fun observeHistory(): Flow<List<ContainerHistory>> = dao.observeHistory()

    @Volatile private var catalogLoadedAt = 0L

    /** Reloads foods, units and labels from Mealie, at most once a day unless forced. */
    suspend fun refreshCatalog(force: Boolean = false): Result<Unit> = runCatching {
        val fresh = System.currentTimeMillis() - catalogLoadedAt < CATALOG_MAX_AGE_MS
        if (!force && fresh && dao.foodCount() > 0) return@runCatching
        val api = api()
        reloadLabels(
            fetch = {
                Triple(
                    api.getFoods().items.map { FoodEntity(it.id, it.name, it.pluralName, it.labelId) },
                    api.getUnits().items.map { UnitEntity(it.id, it.name, it.abbreviation, it.useAbbreviation) },
                    api.fetchLabels(),
                )
            },
            store = { (foods, units, labels) -> dao.replaceCatalog(foods, units, labels) },
        )
        catalogLoadedAt = System.currentTimeMillis()
    }

    /**
     * Creates a label in Mealie and caches it. Needs the server: Mealie hands out the label's id,
     * so unlike items it can't be queued offline.
     */
    suspend fun createLabel(name: String): Result<LabelEntity> = runCatching {
        val trimmed = name.trim()
        val created = api().createLabel(LabelCreate(name = trimmed))
        LabelEntity(created.id, created.name.ifBlank { trimmed }, created.color)
            .also { label -> storeLabelChange { dao.upsertLabel(label) } }
    }

    private suspend fun recordHistory(foodId: String, unitId: String?, at: Long) {
        val existing = dao.history(foodId)
        dao.upsertHistory(
            ContainerHistory(
                foodId = foodId,
                lastUnitId = unitId ?: existing?.lastUnitId,
                timesAdded = (existing?.timesAdded ?: 0) + 1,
                lastAddedAt = maxOf(at, existing?.lastAddedAt ?: 0L),
            )
        )
    }

    /** The food and unit an add or edit ends up with, after creating new ones in Mealie. */
    private data class Resolved(
        val food: FoodEntity?,
        val unit: UnitEntity?,
        /** Names that couldn't be created on the server and go into the note instead. */
        val noteParts: List<String>,
    )

    private suspend fun resolve(
        foodId: String?,
        newFoodName: String?,
        unitId: String?,
        newUnitName: String?,
        labelId: String?,
    ): Resolved {
        var food = foodId?.let { dao.food(it) }
        var unit = unitId?.let { dao.unit(it) }
        val noteParts = mutableListOf<String>()

        newFoodName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
            // Only a label that still exists; it may have been deleted since it was chosen.
            val knownLabelId = labelId?.let { dao.label(it) }?.id
            runCatching { api().createFood(FoodCreate(name = name, labelId = knownLabelId)) }
                .onSuccess { created ->
                    food = FoodEntity(created.id, created.name.ifBlank { name }, created.pluralName, created.labelId)
                    dao.upsertFood(food!!)
                }
                .onFailure { noteParts += name }
        }
        newUnitName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
            runCatching { api().createUnit(UnitCreate(name = name)) }
                .onSuccess { created ->
                    unit = UnitEntity(created.id, created.name.ifBlank { name }, created.abbreviation, created.useAbbreviation)
                    dao.upsertUnit(unit!!)
                }
                .onFailure { noteParts += name }
        }
        return Resolved(food, unit, noteParts)
    }

    /**
     * Adds an item locally right away and queues it for the server. New foods and units are
     * created in Mealie first; if that fails (offline, no permission) the text goes into the note.
     */
    suspend fun addItem(request: AddRequest): AddResult {
        val (food, unit, noteParts) = resolve(
            request.foodId, request.newFoodName, request.unitId, request.newUnitName, request.labelId,
        )
        val label = request.labelId?.let { dao.label(it) }
        val item = ItemEntity(
            id = UUID.randomUUID().toString(),
            listId = request.listId,
            quantity = request.quantity,
            note = noteParts.joinToString(" "),
            display = "",
            checked = false,
            position = (dao.maxPosition(request.listId) ?: -1) + 1,
            foodId = food?.id,
            foodName = food?.name,
            unitId = unit?.id,
            unitName = unit?.name,
            unitAbbreviation = unit?.abbreviation,
            unitUseAbbreviation = unit?.useAbbreviation ?: false,
            labelId = label?.id,
            labelName = label?.name,
            updatedAt = null,
        )
        dao.upsertItem(item)
        dao.upsertOp(PendingOp(item.id, OpType.CREATE, System.currentTimeMillis()))
        scheduleSync()
        food?.let { recordHistory(it.id, unit?.id, System.currentTimeMillis()) }
        return AddResult(fellBackToNote = noteParts.isNotEmpty())
    }

    /** The current local copy of an item, or null if it's gone or waiting to be deleted. */
    suspend fun item(itemId: String): ItemEntity? = dao.item(itemId)?.takeUnless { it.pendingDelete }

    /**
     * Changes an item locally right away and queues the update. New foods and units are created
     * like in [addItem]. Returns null when the item no longer exists (e.g. deleted meanwhile).
     */
    suspend fun editItem(request: EditRequest): AddResult? {
        val original = item(request.itemId) ?: return null
        val (food, unit, noteParts) = resolve(
            request.foodId, request.newFoodName, request.unitId, request.newUnitName, request.labelId,
        )
        val label = request.labelId?.let { dao.label(it) }
        // Re-read: a sync may have refreshed the item while new foods/units were being created.
        val current = item(request.itemId) ?: return null
        // A food, unit or label the item already had but the local catalog doesn't know (yet)
        // is kept as it is rather than dropped.
        val keepFood = food == null && request.foodId != null && request.foodId == current.foodId
        val keepUnit = unit == null && request.unitId != null && request.unitId == current.unitId
        val keepLabel = label == null && request.labelId != null && request.labelId == current.labelId
        val updated = current.copy(
            remoteChange = null,
            quantity = request.quantity,
            note = (noteParts + request.note.trim()).filter { it.isNotEmpty() }.joinToString(" "),
            display = "",
            foodId = if (keepFood) current.foodId else food?.id,
            foodName = if (keepFood) current.foodName else food?.name,
            unitId = if (keepUnit) current.unitId else unit?.id,
            unitName = if (keepUnit) current.unitName else unit?.name,
            unitAbbreviation = if (keepUnit) current.unitAbbreviation else unit?.abbreviation,
            unitUseAbbreviation = if (keepUnit) current.unitUseAbbreviation else unit?.useAbbreviation ?: false,
            labelId = if (keepLabel) current.labelId else label?.id,
            labelName = if (keepLabel) current.labelName else label?.name,
        )
        dao.upsertItem(updated)
        queue(updated.id, OpType.UPDATE)
        val now = System.currentTimeMillis()
        when {
            food == null -> Unit
            food.id != original.foodId -> recordHistory(food.id, unit?.id, now)
            unit?.id != original.unitId -> dao.history(food.id)?.let { dao.upsertHistory(it.copy(lastUnitId = unit?.id)) }
                ?: recordHistory(food.id, unit?.id, now)
        }
        return AddResult(fellBackToNote = noteParts.isNotEmpty())
    }

    // ---- Local changes (instant, synced later) -----------------------------------------------

    suspend fun setChecked(itemId: String, checked: Boolean) {
        val item = dao.item(itemId) ?: return
        dao.upsertItem(item.copy(checked = checked, remoteChange = null))
        queue(itemId, OpType.UPDATE)
    }

    /** Hides the item right away; returns false if it doesn't exist locally. */
    suspend fun delete(itemId: String): Boolean {
        val item = dao.item(itemId) ?: return false
        val existing = dao.op(itemId)
        if (existing?.type == OpType.CREATE) {
            // Never reached the server: just forget it.
            dao.deleteOp(itemId)
            dao.deleteItem(itemId)
            return true
        }
        dao.upsertItem(item.copy(pendingDelete = true))
        dao.upsertOp(PendingOp(itemId, OpType.DELETE, System.currentTimeMillis()))
        scheduleSync()
        return true
    }

    /** Brings back a deleted item if the delete hasn't been sent yet. */
    suspend fun undoDelete(itemId: String): Boolean {
        val item = dao.item(itemId) ?: return false
        if (dao.op(itemId)?.type != OpType.DELETE) return false
        dao.upsertItem(item.copy(pendingDelete = false))
        dao.upsertOp(PendingOp(itemId, OpType.UPDATE, System.currentTimeMillis()))
        scheduleSync()
        return true
    }

    private suspend fun queue(itemId: String, type: String) {
        val existing = dao.op(itemId)
        // A not-yet-created item stays a CREATE: the create sends its latest state anyway.
        val newType = if (existing?.type == OpType.CREATE) OpType.CREATE else type
        dao.upsertOp(PendingOp(itemId, newType, System.currentTimeMillis()))
        scheduleSync()
    }

    // ---- Quantity stepper --------------------------------------------------------------------

    private val quantityLock = Mutex()

    /**
     * Changes an open item's quantity by [delta] (+1 or −1) locally and queues an UPDATE. Quick
     * taps collapse into one request, because the outbox keeps one pending change per item.
     * The lock keeps two quick taps from reading the same old quantity.
     */
    suspend fun changeQuantity(itemId: String, delta: Int) = quantityLock.withLock {
        val item = item(itemId)?.takeUnless { it.checked } ?: return@withLock
        val next = QuantityStep.step(item.quantity, delta) ?: return@withLock
        dao.upsertItem(item.copy(quantity = next, remoteChange = null))
        queue(itemId, OpType.UPDATE)
    }

    // ---- Reordering --------------------------------------------------------------------------

    /**
     * Saves a new order after a drag. [orderedOpenIds] are the list's open items in display order
     * (sections in order, then items); they're numbered 0 to n−1 and only the items whose position
     * changed get an UPDATE. New items still land at the end.
     */
    suspend fun reorder(listId: String, orderedOpenIds: List<String>) {
        val current = dao.itemsOfList(listId).associate { it.id to it.position }
        val changes = ItemOrder.renumber(orderedOpenIds, current)
        if (changes.isEmpty()) return
        dao.applyPositions(changes, System.currentTimeMillis())
        scheduleSync()
    }

    // ---- Auto-clear --------------------------------------------------------------------------

    fun observeAutoClearDelay(): Flow<AutoClearDelay> = settingsStore.autoClearDelay

    /**
     * Deletes items that were checked longer ago than the delay chosen in Settings, then sends the
     * deletes. The setting is read on every sync, so a change applies right away.
     */
    private suspend fun clearExpiredLocked(listId: String) {
        val delay = settingsStore.autoClearDelay.first()
        if (delay == AutoClearDelay.NEVER) return
        val now = java.time.Instant.now()
        val pending = dao.pendingItemIds().toSet()
        val expired = dao.itemsOfList(listId).filter {
            it.id !in pending && AutoClear.isExpired(it.checked, it.updatedAt, now, delay)
        }
        if (expired.isEmpty()) return
        val queuedAt = System.currentTimeMillis()
        expired.forEach {
            dao.upsertItem(it.copy(pendingDelete = true))
            dao.upsertOp(PendingOp(it.id, OpType.DELETE, queuedAt))
        }
        flushLocked()
    }

    /** Syncs every cached list; used by the periodic background job so lists stay tidy. */
    suspend fun syncAllCachedLists(): Boolean {
        var ok = true
        dao.cachedListIds().forEach { id -> if (sync(id).isFailure) ok = false }
        return ok
    }

    // ---- "New" markers -----------------------------------------------------------------------

    /** Per list id, how many open items someone else added or changed that you haven't seen. */
    fun observeRemoteChangeCounts(): Flow<Map<String, Int>> =
        dao.observeRemoteChangeCounts().map { rows -> rows.associate { it.listId to it.count } }

    /** Forgets the "new"/"changed" markers of these items, once you've seen them. */
    suspend fun clearRemoteChanges(itemIds: Collection<String>) {
        if (itemIds.isNotEmpty()) dao.clearRemoteChanges(itemIds.toList())
    }

    // ---- Change notifications ----------------------------------------------------------------

    /** Syncs every list opened on this phone before; true when all of them worked. */
    suspend fun syncWatchedLists(): Boolean {
        var ok = true
        dao.watchedListIds().forEach { id -> if (sync(id).isFailure) ok = false }
        return ok
    }

    /** Per list with something a notification hasn't mentioned yet: all its unseen changes. */
    suspend fun changesToNotify(): List<ListChanges> {
        val names = dao.allLists().associate { it.id to it.name }
        return dao.unseenChangesToNotify().groupBy { it.listId }.map { (listId, items) ->
            ListChanges(listId, names[listId] ?: "Shopping list", items)
        }
    }

    /** Remembers that a notification told you about these items, so it doesn't again. */
    suspend fun markNotified(itemIds: Collection<String>) {
        if (itemIds.isNotEmpty()) dao.markRemoteChangesNotified(itemIds.toList())
    }

    // ---- Outbox ------------------------------------------------------------------------------

    /** Sends all queued changes. Returns true when nothing is left to send. */
    suspend fun flush(): Boolean = syncLock.withLock { flushLocked() }

    private suspend fun flushLocked(): Boolean {
        val ops = dao.pendingOps()
        if (ops.isEmpty()) return true
        val api = api()
        for (op in ops) {
            val item = dao.item(op.itemId)
            try {
                when (op.type) {
                    OpType.DELETE -> {
                        api.deleteItems(listOf(op.itemId)).close()
                        if (dao.deleteOpIfUnchanged(op.itemId, op.createdAt) > 0) dao.deleteItem(op.itemId)
                    }
                    OpType.CREATE -> {
                        if (item != null) api.createItem(item.toWrite()).close()
                        dao.deleteOpIfUnchanged(op.itemId, op.createdAt)
                    }
                    else -> {
                        if (item != null) api.updateItems(listOf(item.toWrite())).close()
                        dao.deleteOpIfUnchanged(op.itemId, op.createdAt)
                    }
                }
            } catch (e: IOException) {
                return false // offline: keep everything for later
            } catch (e: HttpException) {
                if (e.code() == 401 || e.code() == 403) throw e
                // A 4xx means the server will never accept this change (e.g. the item was
                // deleted elsewhere); give up on it. Server errors get a few retries.
                if (e.code() in 400..499 || op.attempts + 1 >= MAX_ATTEMPTS) {
                    dao.deleteOpIfUnchanged(op.itemId, op.createdAt)
                    if (op.type == OpType.DELETE) dao.deleteItem(op.itemId)
                } else {
                    dao.upsertOp(op.copy(attempts = op.attempts + 1))
                    return false
                }
            }
        }
        return dao.pendingOps().isEmpty()
    }

    // ---- List management ---------------------------------------------------------------------
    // These need the server: Mealie hands out list ids, and a rename has to send the list's
    // current items back. Offline they fail and change nothing.

    /** Creates a list in Mealie and caches it. */
    suspend fun createList(name: String): Result<ShoppingListSummary> = runCatching {
        val created = api().createShoppingList(ShoppingListCreate(name = name))
        dao.upsertList(ListEntity(created.id, created.name ?: name))
        created
    }

    /**
     * Renames a list. Mealie's PUT replaces the whole list including its items, so this fetches
     * the list fresh and sends it back with only the name changed (see [ListEdit.renamed]).
     */
    suspend fun renameList(listId: String, name: String): Result<Unit> = runCatching {
        // Under the sync lock so our own outbox can't change an item between the read and the
        // write (the write would undo it). Queued changes go out first so the copy is current.
        syncLock.withLock {
            flushLocked()
            val api = api()
            val body = ListEdit.renamed(api.getShoppingListJson(listId), name)
                ?: throw SerializationException("The list came back without its items")
            api.updateShoppingList(listId, body).close()
            dao.renameList(listId, name)
        }
    }

    /** Deletes a list in Mealie, then forgets it locally and unsets it as the default list. */
    suspend fun deleteList(listId: String): Result<Unit> = runCatching {
        syncLock.withLock {
            try {
                api().deleteShoppingList(listId).close()
            } catch (e: HttpException) {
                if (e.code() != 404) throw e // already deleted elsewhere: just clean up
            }
            dao.forgetList(listId)
        }
        if (settingsStore.settings.first().defaultListId == listId) settingsStore.setDefaultList(null)
    }

    /** How many items a list has on the server, checked ones included. */
    suspend fun listItemCount(listId: String): Result<Int> = runCatching {
        api().getShoppingList(listId).listItems.size
    }

    // ---- Editing labels ----------------------------------------------------------------------
    // These need the server too, and run under the sync lock so a sync can't bring back the old
    // label from a list it fetched just before.

    private val labelsLock = Mutex()

    /** Counts the label changes made on this phone, see [reloadLabels]. */
    @Volatile private var labelChanges = 0

    /** Caches a label change the server has accepted. */
    private suspend fun storeLabelChange(store: suspend () -> Unit) = labelsLock.withLock {
        labelChanges++
        store()
    }

    /**
     * Caches what [fetch] loads. If a label was created, changed or deleted here meanwhile, the
     * answer may be from before that, so it's thrown away and fetched again.
     */
    private suspend fun <T> reloadLabels(fetch: suspend () -> T, store: suspend (T) -> Unit) {
        while (true) {
            val before = labelChanges
            val fetched = fetch()
            val stored = labelsLock.withLock {
                (labelChanges == before).also { current -> if (current) store(fetched) }
            }
            if (stored) return
        }
    }

    private suspend fun MealieApi.fetchLabels(): List<LabelEntity> =
        getLabels().items.map { LabelEntity(it.id, it.name, it.color) }

    /** Reloads only the labels. On failure the cached ones stay. */
    suspend fun refreshLabels(): Result<Unit> = runCatching {
        val api = api()
        reloadLabels(fetch = { api.fetchLabels() }, store = { dao.replaceLabels(it) })
    }

    /**
     * Changes a label's name, and its color unless [color] is null. Mealie's PUT needs fields the
     * app doesn't store, so this fetches the label fresh and sends it back (see [LabelEdit.updated]).
     */
    suspend fun updateLabel(labelId: String, name: String, color: String?): Result<Unit> = runCatching {
        syncLock.withLock {
            val api = api()
            val body = try {
                LabelEdit.updated(api.getLabelJson(labelId), name, color)
                    .also { api.updateLabel(labelId, it).close() }
            } catch (e: HttpException) {
                if (e.code() == 404) refreshLabels() // deleted elsewhere: drop it here too
                throw e
            }
            val newColor = (body["color"] as? JsonPrimitive)?.contentOrNull
            storeLabelChange { dao.updateLabel(labelId, name, newColor) }
        }
    }

    /**
     * Deletes a label in Mealie, then forgets it locally; items and foods stay without it. Queued
     * changes go out first, so none that still names the label can reach Mealie after it's gone.
     */
    suspend fun deleteLabel(labelId: String): Result<Unit> = runCatching {
        syncLock.withLock {
            val sent = try {
                flushLocked()
            } catch (e: HttpException) {
                throw UnsentChangesException(e)
            }
            if (!sent) throw UnsentChangesException()
            try {
                api().deleteLabel(labelId).close()
            } catch (e: HttpException) {
                if (e.code() != 404) throw e // already deleted elsewhere: just clean up
            }
            storeLabelChange { dao.forgetLabel(labelId) }
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val CATALOG_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    }
}

private fun ItemEntity.toWrite() = ItemWrite(
    id = id,
    shoppingListId = listId,
    checked = checked,
    position = position,
    quantity = quantity,
    note = note,
    foodId = foodId,
    unitId = unitId,
    labelId = labelId,
)

private fun ShoppingList.toLabelOrder(): List<LabelOrderEntity> = labelSettings.map {
    LabelOrderEntity(listId = id, labelId = it.labelId, name = it.label?.name.orEmpty(), position = it.position)
}

private fun ShoppingList.toItemEntities(): List<ItemEntity> = listItems.map { it.toEntity(id) }

private fun ShoppingListItem.toEntity(listId: String) = ItemEntity(
    id = id,
    listId = shoppingListId ?: listId,
    quantity = quantity,
    note = note.orEmpty(),
    display = display.orEmpty(),
    checked = checked,
    position = position,
    foodId = foodId ?: food?.id,
    foodName = food?.name,
    unitId = unitId ?: unit?.id,
    unitName = unit?.name,
    unitAbbreviation = unit?.abbreviation,
    unitUseAbbreviation = unit?.useAbbreviation ?: false,
    labelId = labelId ?: label?.id,
    labelName = label?.name,
    updatedAt = updatedAt,
)

/** Human-readable message for errors coming from the Mealie API. */
fun Throwable.toUserMessage(): String = when (this) {
    is NotConfiguredException -> "Not connected to a Mealie server."
    is HttpException -> when (code()) {
        401, 403 -> "The server rejected the API token."
        404 -> "Not found. Check the server URL (including any sub-path)."
        in 500..599 -> "The Mealie server had an error (HTTP ${code()})."
        else -> "Request failed (HTTP ${code()})."
    }
    is UnknownHostException -> "Offline or server not found."
    is SSLException -> "Secure connection failed. Check the server's HTTPS certificate."
    is SerializationException -> "Unexpected answer from the server. Is this a Mealie server?"
    is IOException -> "Couldn't reach the server."
    else -> message ?: "Something went wrong."
}
