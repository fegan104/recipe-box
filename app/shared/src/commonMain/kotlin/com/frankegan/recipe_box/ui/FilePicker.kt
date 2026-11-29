package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import com.frankegan.recipe_box.model.RecipeFile

/**
 * The system's file picker for photos and PDFs of a recipe, more than one at a time.
 * Calling the result opens it; [onPicked] gets what was chosen, and isn't called if nothing was.
 */
@Composable
expect fun rememberRecipeFilePicker(onPicked: (List<RecipeFile>) -> Unit): () -> Unit
