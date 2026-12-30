package io.github.eltonmaster.fastshopper.ui.labels

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** A color to choose for a label; [name] is read out by screen readers. */
data class LabelColor(val name: String, val hex: String)

/** Label colors: reading Mealie's format and the ones offered when editing (unit-tested). */
object LabelColors {
    val presets = listOf(
        LabelColor("Red", "#E53935"),
        LabelColor("Orange", "#FB8C00"),
        LabelColor("Yellow", "#FDD835"),
        LabelColor("Lime", "#C0CA33"),
        LabelColor("Green", "#43A047"),
        LabelColor("Teal", "#00897B"),
        LabelColor("Blue", "#1E88E5"),
        LabelColor("Indigo", "#3949AB"),
        LabelColor("Purple", "#8E24AA"),
        LabelColor("Pink", "#D81B60"),
        LabelColor("Brown", "#6D4C41"),
        LabelColor("Gray", "#959595"), // Mealie's own default
    )

    /** The presets, preceded by the label's [current] color when it isn't one of them. */
    fun choices(current: String?): List<LabelColor> =
        if (current == null || parse(current) == null || presets.any { same(it.hex, current) }) presets
        else listOf(LabelColor("Current color", current)) + presets

    /** Whether both are the same color, however they're written. */
    fun same(a: String?, b: String?): Boolean = parse(a).let { it != null && it == parse(b) }

    /** Mealie stores label colors as "#RRGGBB" (sometimes "#RRGGBBAA"). */
    fun parse(hex: String?): Color? {
        val digits = hex?.trim()?.removePrefix("#") ?: return null
        val value = digits.toLongOrNull(16) ?: return null
        return when (digits.length) {
            6 -> Color(0xFF000000 or value)
            8 -> Color(((value and 0xFF) shl 24) or (value ushr 8))
            else -> null
        }
    }
}

@Composable
fun ColorDot(hex: String?) {
    val color = remember(hex) { LabelColors.parse(hex) } ?: MaterialTheme.colorScheme.outlineVariant
    Box(Modifier.size(12.dp).background(color, CircleShape))
}
