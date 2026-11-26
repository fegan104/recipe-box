package com.frankegan.recipe_box.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuantitiesTest {
    private val flour = Ingredient(item = "flour", quantity = 0.75, unit = "cup")

    private fun amount(text: String) = Ingredient("x").withAmount(text)?.let { it.quantity to it.quantityMax }

    @Test
    fun parsesTheWaysPeopleWriteAmounts() {
        assertEquals(2.0 to null, amount("2"))
        assertEquals(1.5 to null, amount("1.5"))
        assertEquals(0.5 to null, amount("1/2"))
        assertEquals(1.5 to null, amount("1 1/2"))
        assertEquals(1.5 to null, amount("1½"))
        assertEquals(1.5 to null, amount("1 ½"))
        assertEquals(0.25 to null, amount("¼"))
        assertEquals(2.0 to 3.0, amount("2-3"))
        assertEquals(2.0 to 3.0, amount("2–3"))
        assertEquals(2.0 to 3.0, amount("2 to 3"))
        assertEquals(null to null, amount("  "))
    }

    @Test
    fun rejectsThingsThatArentAmounts() {
        assertNull(amount("some"))
        assertNull(amount("1/0"))
        assertNull(amount("3-2"))
        assertNull(amount("1 2 3"))
        assertNull(amount("0"))
    }

    @Test
    fun scalingUsesKitchenFractionsAndPluralUnits() {
        assertEquals("¾ cup flour", flour.displayText())
        assertEquals("1 ½ cups flour", flour.scaledBy(2.0).displayText())
        assertEquals("⅜ cup flour", flour.scaledBy(0.5).displayText())
        assertEquals("⅓ cup sugar", Ingredient("sugar", 1.0, unit = "cup").scaledBy(1.0 / 3).displayText())
        assertEquals("½ cup milk", Ingredient("milk", 1.0, unit = "cups").scaledBy(0.5).displayText())
    }

    @Test
    fun metricUsesDecimals() {
        assertEquals("375 g butter", Ingredient("butter", 250.0, unit = "g").scaledBy(1.5).displayText())
        assertEquals("1.5 l stock", Ingredient("stock", 1.0, unit = "l").scaledBy(1.5).displayText())
    }

    @Test
    fun rangesAndUnscalableLines() {
        assertEquals("2–3 cloves garlic", Ingredient("garlic", 2.0, 3.0, "clove").displayText())
        assertEquals("4–6 cloves garlic", Ingredient("garlic", 2.0, 3.0, "clove").scaledBy(2.0).displayText())
        val salt = Ingredient("salt to taste")
        assertEquals(salt, salt.scaledBy(2.0))
        assertEquals("salt to taste", salt.displayText())
        assertEquals("pinch black pepper", Ingredient("black pepper", unit = "pinch").scaledBy(3.0).displayText())
    }

    @Test
    fun tinyAmountsNeverRoundToNothing() {
        assertEquals("⅛ tsp salt", Ingredient("salt", 0.25, unit = "tsp").scaledBy(0.25).displayText())
    }

    @Test
    fun amountTextRoundTripsThroughWithAmount() {
        val garlic = Ingredient("garlic", 1.5, 2.5, "clove")
        assertEquals(garlic, garlic.withAmount(garlic.amountText()!!))
    }
}
