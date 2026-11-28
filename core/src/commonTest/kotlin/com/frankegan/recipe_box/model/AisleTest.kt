package com.frankegan.recipe_box.model

import kotlin.test.Test
import kotlin.test.assertEquals

class AisleTest {
    @Test
    fun keysIgnoreAmountsAndMeasures() {
        assertEquals("flour", aisleKey("1 ½ cups flour"))
        assertEquals("flour", aisleKey("2 lb Flour"))
        assertEquals("lemons", aisleKey("2 lemons"))
        assertEquals("garlic", aisleKey("3 cloves garlic, minced"))
        assertEquals("chicken thighs", aisleKey("1.5 lbs chicken thighs (boneless)"))
        assertEquals("olive oil", aisleKey("Olive oil"))
    }

    @Test
    fun aLineThatIsAllMeasuresKeepsItsWords() {
        assertEquals("dozen", aisleKey("1 dozen"))
    }
}
