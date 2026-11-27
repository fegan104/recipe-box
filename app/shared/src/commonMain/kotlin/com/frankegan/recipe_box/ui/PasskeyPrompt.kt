package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable
import com.frankegan.recipe_box.data.Passkeys

/** This platform's passkey prompts. */
@Composable
expect fun rememberPasskeys(): Passkeys
