package io.github.eltonmaster.fastshopper.ui.labels

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelColorsTest {
    @Test fun parsesRgb() = assertEquals(Color(0xFFE53935), LabelColors.parse("#E53935"))
    @Test fun parsesRgbWithAlphaLast() = assertEquals(Color(0x80E53935), LabelColors.parse("#E5393580"))
    @Test fun parsesLowercaseWithoutHash() = assertEquals(Color(0xFFE53935), LabelColors.parse(" e53935 "))

    @Test fun rejectsAnythingElse() =
        listOf(null, "", "#", "#FFF", "red", "#GGGGGG").forEach { assertNull(it, LabelColors.parse(it)) }

    @Test fun sameIgnoresHowItIsWritten() {
        assertTrue(LabelColors.same("#e53935", "#E53935FF"))
        assertFalse(LabelColors.same("#E53935", "#E53936"))
        assertFalse(LabelColors.same(null, null))
    }

    @Test fun presetsAreValidAndDistinct() {
        assertEquals(12, LabelColors.presets.size)
        LabelColors.presets.forEach { assertNotNull(it.hex, LabelColors.parse(it.hex)) }
        assertEquals(12, LabelColors.presets.map { it.hex }.toSet().size)
        assertEquals(12, LabelColors.presets.map { it.name }.toSet().size)
    }

    @Test fun offersTheCurrentColorIfItIsNotAPreset() =
        assertEquals(listOf(LabelColor("Current color", "#123456")) + LabelColors.presets, LabelColors.choices("#123456"))

    @Test fun offersOnlyPresetsOtherwise() =
        listOf("#e53935", null, "nonsense").forEach { assertEquals(LabelColors.presets, LabelColors.choices(it)) }
}
