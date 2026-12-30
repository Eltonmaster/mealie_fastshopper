package io.github.eltonmaster.fastshopper.data

import io.github.eltonmaster.fastshopper.data.db.LabelEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LabelEditTest {
    private val fetched = Json.parseToJsonElement(
        """{"name": "Dairy", "color": "#1E88E5", "groupId": "g1", "id": "l1", "extras": {"a": [1, null]}}"""
    ).jsonObject

    @Test fun updateChangesOnlyNameAndColor() {
        val body = LabelEdit.updated(fetched, "Milk products", "#E53935")
        assertEquals(JsonPrimitive("Milk products"), body["name"])
        assertEquals(JsonPrimitive("#E53935"), body["color"])
        assertEquals(fetched.keys, body.keys)
        (fetched.keys - "name" - "color").forEach { key -> assertEquals(key, fetched[key], body[key]) }
    }

    @Test fun updateWithoutColorKeepsTheServersColor() {
        val body = LabelEdit.updated(fetched, "Milk products", null)
        assertEquals(fetched + ("name" to JsonPrimitive("Milk products")), body.toMap())
    }

    // ---- Duplicate names ----

    private val dairy = LabelEntity("1", "Dairy", null)
    private val fruit = LabelEntity("2", "Fruit", null)
    private val labels = listOf(dairy, fruit)

    @Test fun anotherLabelsNameIsADuplicate() = assertTrue(LabelEdit.isDuplicate(labels, dairy, " fruit "))
    @Test fun freeNameIsNoDuplicate() = assertFalse(LabelEdit.isDuplicate(labels, dairy, "Fruits"))
    @Test fun ownNameIsNoDuplicate() = assertFalse(LabelEdit.isDuplicate(labels, dairy, "Dairy"))
    @Test fun ownNameInOtherCaseIsNoDuplicate() = assertFalse(LabelEdit.isDuplicate(labels, dairy, "DAIRY"))

    @Test fun unchangedNameIsFineEvenIfAnotherDiffersOnlyInCase() =
        assertFalse(LabelEdit.isDuplicate(labels + LabelEntity("3", "dairy", null), dairy, "Dairy"))

    // ---- Texts ----

    @Test fun deletePrompt() = assertEquals(
        "Delete Dairy? Items and foods with this label stay, but lose it. " +
            "This applies to everyone in your Mealie group and can't be undone.",
        LabelEdit.deletePrompt("Dairy"),
    )

    @Test fun saveErrors() {
        assertEquals("Your Mealie user isn't allowed to edit labels.", LabelEdit.saveError(httpError(403)))
        assertEquals("This label was deleted meanwhile.", LabelEdit.saveError(httpError(404)))
        assertEquals("A label with this name already exists.", LabelEdit.saveError(httpError(409)))
        assertEquals("Couldn't save the label. Couldn't reach the server.", LabelEdit.saveError(IOException()))
    }

    @Test fun deleteErrors() {
        assertEquals("Your Mealie user isn't allowed to delete labels.", LabelEdit.deleteError(httpError(403)))
        assertEquals("Couldn't delete the label. Couldn't reach the server.", LabelEdit.deleteError(IOException()))
        // Not the label's fault, even when sending the queued changes was refused with a 403.
        val unsent = LabelEdit.deleteError(UnsentChangesException(httpError(403)))
        assertTrue(unsent, unsent.startsWith("Your latest changes couldn't be sent to Mealie yet"))
    }
}
