package com.frankegan.recipe_box.ui

import androidx.compose.runtime.Composable

/** Keeps the screen from sleeping while this is on screen, so a recipe stays visible while you cook. */
@Composable
expect fun KeepScreenOn()
