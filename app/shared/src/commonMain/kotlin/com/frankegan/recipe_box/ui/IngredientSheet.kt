package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.frankegan.recipe_box.model.Ingredient
import com.frankegan.recipe_box.model.withAmount

/**
 * Edits one ingredient in a sheet: the name gets the full width, with amount and
 * unit side by side below it. [initial] is null when adding a new one; [onRemove]
 * is null then too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IngredientSheet(
    initial: IngredientRow?,
    onSave: (IngredientRow) -> Unit,
    onRemove: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    // Keyed on the row being edited; a new row's key is only made on save, so typing never resets it.
    var item by rememberSaveable(initial?.key) { mutableStateOf(initial?.item.orEmpty()) }
    var amount by rememberSaveable(initial?.key) { mutableStateOf(initial?.amount.orEmpty()) }
    var unit by rememberSaveable(initial?.key) { mutableStateOf(initial?.unit.orEmpty()) }
    val amountOk = Ingredient(item).withAmount(amount) != null
    val canSave = item.isNotBlank() && amountOk
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (initial == null) nameFocus.requestFocus() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial == null) "ADD INGREDIENT" else "EDIT INGREDIENT", style = MaterialTheme.typography.labelLarge)
            KitchenTextField(
                value = item,
                onValueChange = { item = it },
                label = { Text("Ingredient") },
                placeholder = { Text("all-purpose flour, sifted") },
                modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Next),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KitchenTextField(
                    value = amount,
                    onValueChange = { amount = it },
                    label = { Text("Amount") },
                    placeholder = { Text("1 ½") },
                    singleLine = true,
                    isError = !amountOk,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                KitchenTextField(
                    value = unit,
                    onValueChange = { unit = it },
                    label = { Text("Unit") },
                    placeholder = { Text("cup") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                )
            }
            Text(
                if (amountOk) "Amount is a number so the recipe can scale. No number, like “salt to taste”? Leave Amount and Unit empty and write it all in Ingredient." else "Amount needs a number, like 2, 1 ½, 1/2 or 2–3. For “to taste”, write it in Ingredient instead.",
                style = MaterialTheme.typography.bodySmall,
                color = if (amountOk) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            )
            Row {
                onRemove?.let {
                    TextButton(onClick = it) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { onSave((initial ?: IngredientRow()).copy(item = item.trim(), amount = amount.trim(), unit = unit.trim())) },
                    enabled = canSave,
                    shape = MaterialTheme.shapes.small,
                ) { Text("Done") }
            }
        }
    }
}
