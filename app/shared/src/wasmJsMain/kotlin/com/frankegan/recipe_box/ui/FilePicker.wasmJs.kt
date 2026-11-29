@file:OptIn(ExperimentalWasmJsInterop::class)

package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.frankegan.recipe_box.model.RecipeFile
import kotlinx.serialization.json.Json

@Composable
actual fun rememberRecipeFilePicker(onPicked: (List<RecipeFile>) -> Unit): () -> Unit = remember(onPicked) {
    {
        openFilePicker { json ->
            val files = Json.decodeFromString<List<RecipeFile>>(json)
            if (files.isNotEmpty()) onPicked(files)
        }
    }
}

/**
 * Opens the browser's file picker and calls [onPicked] with the chosen files as JSON
 * ([RecipeFile]s, each read as base64). Not called if the picker is closed without a choice.
 */
private fun openFilePicker(onPicked: (String) -> Unit): Unit = js(
    """{
    const input = document.createElement('input');
    input.type = 'file';
    input.multiple = true;
    input.accept = 'image/*,application/pdf';
    input.onchange = async () => {
        const read = (file) => new Promise((resolve, reject) => {
            const reader = new FileReader();
            reader.onload = () => resolve({ name: file.name, mimeType: file.type, data: reader.result.split(',')[1] });
            reader.onerror = () => reject(reader.error);
            reader.readAsDataURL(file);
        });
        const files = await Promise.all(Array.from(input.files).map(read));
        if (files.length > 0) onPicked(JSON.stringify(files));
    };
    input.click();
}"""
)
