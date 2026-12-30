package io.github.eltonmaster.fastshopper.data

import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import retrofit2.HttpException

/** Pure helpers for editing and deleting labels. */
object LabelEdit {
    /**
     * The body for Mealie's label PUT, built from the label exactly as Mealie returned it: the PUT
     * needs fields this app doesn't store (`groupId`). Only the name changes, and the color unless
     * [color] is null.
     */
    fun updated(label: JsonObject, name: String, color: String?): JsonObject {
        val renamed = label + ("name" to JsonPrimitive(name))
        return JsonObject(if (color == null) renamed else renamed + ("color" to JsonPrimitive(color)))
    }

    /**
     * Whether another label already has this name. The label's own current name is always fine, so
     * its color can still be changed when Mealie holds two names that differ only in case.
     */
    fun isDuplicate(labels: List<LabelEntity>, label: LabelEntity, name: String): Boolean {
        val typed = name.trim()
        if (typed == label.name.trim()) return false
        return labels.any { it.id != label.id && it.name.trim().equals(typed, ignoreCase = true) }
    }

    /** The question asked before deleting a label. */
    fun deletePrompt(name: String): String =
        "Delete $name? Items and foods with this label stay, but lose it. " +
            "This applies to everyone in your Mealie group and can't be undone."

    fun saveError(e: Throwable): String = when ((e as? HttpException)?.code()) {
        403 -> "Your Mealie user isn't allowed to edit labels."
        404 -> "This label was deleted meanwhile."
        409 -> "A label with this name already exists."
        else -> "Couldn't save the label. ${e.toUserMessage()}"
    }

    fun deleteError(e: Throwable): String = when {
        e is UnsentChangesException -> e.toUserMessage()
        e is HttpException && e.code() == 403 -> "Your Mealie user isn't allowed to delete labels."
        else -> "Couldn't delete the label. ${e.toUserMessage()}"
    }
}
