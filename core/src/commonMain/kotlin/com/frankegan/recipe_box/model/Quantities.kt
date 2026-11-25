package com.frankegan.recipe_box.model

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Returns this ingredient with its amounts multiplied by [factor]. Lines without an amount are unchanged. */
fun Ingredient.scaledBy(factor: Double): Ingredient =
    copy(quantity = quantity?.times(factor), quantityMax = quantityMax?.times(factor))

/** The amount as people write it: "1 ½", "2–3", or null when there is none. */
fun Ingredient.amountText(): String? {
    val min = quantity ?: return null
    val max = quantityMax?.takeIf { it > min }
    return if (max == null) formatAmount(min, unit) else "${formatAmount(min, unit)}–${formatAmount(max, unit)}"
}

/** "1 ½ cups flour", with the unit pluralised to match the amount. */
fun Ingredient.displayText(): String {
    val amount = amountText() ?: return item
    val unitText = unit?.let { unitFor(it, quantityMax ?: quantity!!) }
    return listOfNotNull(amount, unitText, item).joinToString(" ")
}

/**
 * Parses an amount the way people type it ("2", "1.5", "1 1/2", "1½", "2-3", "2 to 3")
 * and returns this ingredient with it. Blank text clears the amount. Returns null if
 * the text isn't an amount.
 */
fun Ingredient.withAmount(text: String): Ingredient? {
    if (text.isBlank()) return copy(quantity = null, quantityMax = null)
    val parts = text.trim().split(rangeSeparator)
    if (parts.size > 2) return null
    val min = parseNumber(parts[0]) ?: return null
    val max = parts.getOrNull(1)?.let { parseNumber(it) ?: return null }
    if (max != null && max < min) return null
    return copy(quantity = min, quantityMax = max)
}

private val rangeSeparator = Regex("""\s*(?:-|–|—|\bto\b)\s*""")

private val unicodeFractions = mapOf(
    '½' to 1.0 / 2, '⅓' to 1.0 / 3, '⅔' to 2.0 / 3, '¼' to 1.0 / 4, '¾' to 3.0 / 4,
    '⅛' to 1.0 / 8, '⅜' to 3.0 / 8, '⅝' to 5.0 / 8, '⅞' to 7.0 / 8,
)

/** "2", "1.5", "1/2", "1 1/2", "½", "1½" or "1 ½". */
private fun parseNumber(text: String): Double? {
    var total = 0.0
    val spaced = text.trim().map { if (it in unicodeFractions) " $it" else "$it" }.joinToString("")
    val tokens = spaced.split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty() || tokens.size > 2) return null
    for (token in tokens) {
        total += unicodeFractions[token.singleOrNull()]
            ?: token.split("/").let { fraction ->
                when (fraction.size) {
                    1 -> fraction[0].toDoubleOrNull()
                    2 -> {
                        val numerator = fraction[0].toIntOrNull()
                        val denominator = fraction[1].toIntOrNull()?.takeIf { it > 0 }
                        if (numerator == null || denominator == null) null else numerator.toDouble() / denominator
                    }
                    else -> null
                }
            }
            ?: return null
    }
    return total.takeIf { it > 0 }
}

private val metricUnits = setOf("g", "gram", "grams", "kg", "mg", "ml", "milliliter", "milliliters", "l", "liter", "liters")

/**
 * Formats an amount for cooking. Metric amounts use decimals ("250", "1.5");
 * everything else uses the nearest kitchen fraction ("1 ½", "⅓").
 */
fun formatAmount(value: Double, unit: String?): String =
    if (unit?.lowercase() in metricUnits) formatDecimal(value) else formatFraction(value)

private fun formatDecimal(value: Double): String =
    if (value >= 10) value.roundToLong().toString()
    else {
        val tenths = (value * 10).roundToInt()
        if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    }

private val kitchenFractions = listOf(
    0.0 to "", 1.0 / 8 to "⅛", 1.0 / 4 to "¼", 1.0 / 3 to "⅓", 3.0 / 8 to "⅜", 1.0 / 2 to "½",
    5.0 / 8 to "⅝", 2.0 / 3 to "⅔", 3.0 / 4 to "¾", 7.0 / 8 to "⅞", 1.0 to "",
)

private fun formatFraction(value: Double): String {
    if (value >= 10) return value.roundToLong().toString()
    var whole = floor(value).toLong()
    val (fraction, glyph) = kitchenFractions.minBy { abs(it.first - (value - whole)) }
    if (fraction == 1.0) whole += 1
    return when {
        whole == 0L && glyph.isEmpty() -> "⅛" // Never round a real amount down to nothing.
        whole == 0L -> glyph
        glyph.isEmpty() -> "$whole"
        else -> "$whole $glyph"
    }
}

private val unitPlurals = mapOf(
    "cup" to "cups", "tablespoon" to "tablespoons", "teaspoon" to "teaspoons",
    "pound" to "pounds", "ounce" to "ounces", "clove" to "cloves", "can" to "cans",
    "slice" to "slices", "stick" to "sticks", "pinch" to "pinches", "dash" to "dashes",
    "pint" to "pints", "quart" to "quarts", "sprig" to "sprigs", "bunch" to "bunches",
    "head" to "heads", "piece" to "pieces", "package" to "packages",
    "gram" to "grams", "liter" to "liters", "milliliter" to "milliliters",
)
private val unitSingulars = unitPlurals.entries.associate { (singular, plural) -> plural to singular }

/** "cup" or "cups" to match [amount]. Abbreviations like "tbsp" are left alone. */
private fun unitFor(unit: String, amount: Double): String {
    val lower = unit.lowercase()
    return when {
        amount > 1 -> unitPlurals[lower] ?: unit
        else -> unitSingulars[lower] ?: unit
    }
}
