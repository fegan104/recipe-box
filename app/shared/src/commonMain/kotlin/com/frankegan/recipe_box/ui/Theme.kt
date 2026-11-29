package com.frankegan.recipe_box.ui

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import recipe_box.app.shared.generated.resources.Res
import recipe_box.app.shared.generated.resources.lekton_bold
import recipe_box.app.shared.generated.resources.lekton_regular
import recipe_box.app.shared.generated.resources.montserrat_bold
import recipe_box.app.shared.generated.resources.montserrat_medium
import recipe_box.app.shared.generated.resources.montserrat_regular
import recipe_box.app.shared.generated.resources.montserrat_semibold

/*
 * The kitchen counter: a warm terrazzo countertop, ink-black type and outlines,
 * and four bold objects sitting on it — tomato, mustard, cobalt and pink.
 * Type pairs Montserrat with Lekton, a typewriter face, like a typed recipe card.
 * Corners are square and nothing casts a shadow, after Material's Basil study.
 */

/** The four accent "objects". Boxes and step markers cycle through them. */
object Kitchen {
    val Tomato = Color(0xFFC8362A)
    val Mustard = Color(0xFFF2BE2C)
    val Cobalt = Color(0xFF2F5DA8)
    val Pink = Color(0xFFF2A7B5)
    val Ink = Color(0xFF1B1B1B)
    val Counter = Color(0xFFF6F1E7)
    val Night = Color(0xFF1E1B18)
    /** Paper, for labels stuck on things. */
    val Label = Color(0xFFFFFDF8)

    val accents = listOf(Tomato, Mustard, Cobalt, Pink)

    /** Lines drawn straight on the counter: ink by day, a muted warm gray at night so they don't glare. */
    @Composable
    fun counterLine(): Color = if (MaterialTheme.colorScheme.background == Night) Color(0xFF6E665C) else Ink

    /** Text that reads on each accent. */
    fun onAccent(accent: Color): Color = if (accent == Tomato || accent == Cobalt) Color.White else Ink
}

private val LightColors = lightColorScheme(
    primary = Kitchen.Tomato,
    onPrimary = Color.White,
    primaryContainer = Kitchen.Mustard,
    onPrimaryContainer = Kitchen.Ink,
    secondary = Kitchen.Ink,
    onSecondary = Kitchen.Counter,
    secondaryContainer = Color(0xFFECE4D6),
    onSecondaryContainer = Kitchen.Ink,
    tertiary = Kitchen.Cobalt,
    onTertiary = Color.White,
    tertiaryContainer = Kitchen.Pink,
    onTertiaryContainer = Kitchen.Ink,
    background = Kitchen.Counter,
    onBackground = Kitchen.Ink,
    surface = Kitchen.Counter,
    onSurface = Kitchen.Ink,
    surfaceVariant = Color(0xFFECE4D6),
    onSurfaceVariant = Color(0xFF4A453F),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color(0xFFFFFDF8),
    surfaceContainerLow = Color(0xFFFBF7EF),
    surfaceContainer = Color(0xFFFBF7EF),
    surfaceContainerHigh = Color(0xFFFFFDF8),
    surfaceContainerHighest = Color(0xFFECE4D6),
    outline = Kitchen.Ink,
    outlineVariant = Color(0xFFD8CFC0),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFF0675A),
    onPrimary = Kitchen.Ink,
    primaryContainer = Kitchen.Mustard,
    onPrimaryContainer = Kitchen.Ink,
    secondary = Color(0xFFF3ECE0),
    onSecondary = Kitchen.Night,
    secondaryContainer = Color(0xFF2E2A25),
    onSecondaryContainer = Color(0xFFF3ECE0),
    tertiary = Color(0xFF9DB8F2),
    onTertiary = Color(0xFF0F2350),
    tertiaryContainer = Kitchen.Pink,
    onTertiaryContainer = Kitchen.Ink,
    background = Kitchen.Night,
    onBackground = Color(0xFFF3ECE0),
    surface = Kitchen.Night,
    onSurface = Color(0xFFF3ECE0),
    surfaceVariant = Color(0xFF2E2A25),
    onSurfaceVariant = Color(0xFFCFC6B8),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color(0xFF171512),
    surfaceContainerLow = Color(0xFF24211D),
    surfaceContainer = Color(0xFF24211D),
    surfaceContainerHigh = Color(0xFF2A2622),
    surfaceContainerHighest = Color(0xFF34302A),
    outline = Color(0xFFCFC6B8),
    outlineVariant = Color(0xFF3D3832),
    error = Color(0xFFF2B8B5),
)

@Composable
private fun montserrat() = FontFamily(
    Font(Res.font.montserrat_regular, FontWeight.Normal),
    Font(Res.font.montserrat_medium, FontWeight.Medium),
    Font(Res.font.montserrat_semibold, FontWeight.SemiBold),
    Font(Res.font.montserrat_bold, FontWeight.Bold),
)

/** Lekton, the typewriter face, for amounts, times and labels. */
@Composable
fun typewriter() = FontFamily(
    Font(Res.font.lekton_regular, FontWeight.Normal),
    Font(Res.font.lekton_bold, FontWeight.Bold),
)

@Composable
private fun kitchenTypography(): Typography {
    val sans = montserrat()
    val typed = typewriter()
    val base = Typography()
    fun TextStyle.sans(weight: FontWeight) = copy(fontFamily = sans, fontWeight = weight)
    fun TextStyle.typed() = copy(fontFamily = typed, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
    return Typography(
        displayLarge = base.displayLarge.sans(FontWeight.Bold),
        displayMedium = base.displayMedium.sans(FontWeight.Bold),
        displaySmall = base.displaySmall.sans(FontWeight.Bold).copy(lineHeight = 40.sp),
        headlineLarge = base.headlineLarge.sans(FontWeight.Bold),
        headlineMedium = base.headlineMedium.sans(FontWeight.Bold),
        headlineSmall = base.headlineSmall.sans(FontWeight.Bold),
        titleLarge = base.titleLarge.sans(FontWeight.Bold),
        titleMedium = base.titleMedium.sans(FontWeight.SemiBold),
        titleSmall = base.titleSmall.sans(FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.sans(FontWeight.Normal),
        bodyMedium = base.bodyMedium.sans(FontWeight.Normal),
        bodySmall = base.bodySmall.sans(FontWeight.Normal),
        labelLarge = base.labelLarge.typed().copy(fontSize = 16.sp),
        labelMedium = base.labelMedium.typed().copy(fontSize = 14.sp),
        labelSmall = base.labelSmall.typed().copy(fontSize = 12.sp),
    )
}

/** Square corners everywhere, like index cards. */
private val Square = RoundedCornerShape(0.dp)
private val KitchenShapes = Shapes(extraSmall = Square, small = Square, medium = Square, large = Square, extraLarge = Square)

@Composable
fun KitchenTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = kitchenTypography(),
        shapes = KitchenShapes,
        content = content,
    )
}

/** A strip of black-and-white checkerboard, the counter's one bit of pattern. */
@Composable
fun Checkerboard(modifier: Modifier = Modifier, square: Dp = 6.dp) {
    val ink = MaterialTheme.colorScheme.onBackground
    // Clipped, so the last partial square stops at the edge instead of spilling past a border.
    Canvas(modifier.fillMaxWidth().height(square * 2).clipToBounds()) {
        val side = square.toPx()
        val columns = (size.width / side).toInt() + 1
        for (row in 0..1) for (column in 0 until columns) {
            if ((row + column) % 2 == 0) drawRect(ink, Offset(column * side, row * side), Size(side, side))
        }
    }
}

/** Basil-style flatness: an ink outline instead of a shadow. */
@Composable
fun Modifier.flatOutline(): Modifier = border(1.5.dp, MaterialTheme.colorScheme.outline)

/**
 * The app's text field: Material's outlined field, but focus is drawn in ink
 * rather than tomato red, so a focused field never looks like an error.
 */
@Composable
fun KitchenTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    isError: Boolean = false,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    androidx.compose.material3.OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label,
        placeholder = placeholder,
        singleLine = singleLine,
        isError = isError,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        trailingIcon = trailingIcon,
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = ink,
            focusedLabelColor = ink,
            cursorColor = ink,
        ),
    )
}
