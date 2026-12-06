package com.frankegan.recipe_box.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class IngredientSheetTest {
    @Test
    fun typingIntoANewIngredientKeepsTheText() = runComposeUiTest {
        var saved: IngredientRow? = null
        setContent { IngredientSheet(initial = null, onSave = { saved = it }, onRemove = null, onDismiss = {}) }

        onNode(hasSetTextAction() and hasText("Ingredient")).performTextInput("flour")
        onNode(hasSetTextAction() and hasText("Amount")).performTextInput("2")
        onNode(hasSetTextAction() and hasText("Unit")).performTextInput("cup")
        onNodeWithText("Done").assertIsEnabled().performClick()

        assertEquals(listOf("flour", "2", "cup"), saved?.let { listOf(it.item, it.amount, it.unit) })
    }
}
