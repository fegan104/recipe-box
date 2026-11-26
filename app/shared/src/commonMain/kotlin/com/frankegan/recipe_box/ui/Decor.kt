package com.frankegan.recipe_box.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.random.Random

/** Each box keeps the same accent color everywhere, picked from its id. */
fun accentFor(id: String): Color = Kitchen.accents[(id.hashCode() and Int.MAX_VALUE) % Kitchen.accents.size]

/**
 * Terrazzo speckle: small chips of the other accent colors scattered over a
 * surface. [seed] keeps the pattern the same each time it's drawn.
 */
@Composable
fun Terrazzo(modifier: Modifier, seed: Int, base: Color) {
    val chips = (Kitchen.accents - base) + Kitchen.Ink + Color.White
    Canvas(modifier) {
        val random = Random(seed)
        val count = (size.width * size.height / (22.dp.toPx() * 22.dp.toPx())).toInt()
        repeat(count) {
            val color = chips[random.nextInt(chips.size)].copy(alpha = 0.45f)
            val center = Offset(random.nextFloat() * size.width, random.nextFloat() * size.height)
            val radius = (0.8f + random.nextFloat() * 1.8f) * density
            if (random.nextBoolean()) {
                drawCircle(color, radius, center)
            } else {
                drawRect(color, center, Size(radius * 1.6f, radius * 1.1f))
            }
        }
    }
}

/**
 * A little kitchen still life on the counter — a cobalt saucepan, a tomato, a
 * wedge of cheese and a pink mug of something warm — drawn flat with ink
 * outlines. Used to make empty screens feel like someone's kitchen.
 */
@Composable
fun KitchenStillLife(modifier: Modifier = Modifier) {
    // Objects are outlined in ink in both modes; on the dark counter that reads as a soft seam.
    // Lines drawn straight on the counter (steam, the counter's edge) use a quieter line color.
    val ink = Kitchen.Ink
    val counterLine = Kitchen.counterLine()
    val counter = MaterialTheme.colorScheme.background
    Canvas(modifier.size(width = 270.dp, height = 104.dp)) {
        fun d(value: Float) = value.dp.toPx()
        fun o(x: Float, y: Float) = Offset(d(x), d(y))
        val line = Stroke(width = d(2f))
        val base = 102f

        // Saucepan, with a dark handle.
        drawRect(counterLine, o(68f, 46f), Size(d(34f), d(6f)))
        drawRect(Kitchen.Cobalt, o(0f, 52f), Size(d(64f), d(base - 52f)))
        drawRect(ink, o(0f, 52f), Size(d(64f), d(base - 52f)), style = line)
        drawRect(Kitchen.Cobalt, o(-3f, 44f), Size(d(70f), d(9f)))
        drawRect(ink, o(-3f, 44f), Size(d(70f), d(9f)), style = line)

        // Tomato, with a little star of a stem.
        val tomato = o(134f, base - 21f)
        drawCircle(Kitchen.Tomato, d(21f), tomato)
        drawCircle(ink, d(21f), tomato, style = line)
        val top = o(134f, base - 42f)
        for (end in listOf(o(124f, base - 46f), o(144f, base - 46f), o(134f, base - 50f), o(127f, base - 38f), o(141f, base - 38f))) {
            drawLine(counterLine, top, end, strokeWidth = d(2.5f))
        }

        // Cheese wedge with holes.
        val wedge = Path().apply {
            moveTo(d(166f), d(base)); lineTo(d(220f), d(base)); lineTo(d(220f), d(64f)); close()
        }
        drawPath(wedge, Kitchen.Mustard)
        for ((center, r) in listOf(o(207f, 90f) to 4.5f, o(196f, 97f) to 2.5f, o(214f, 76f) to 3f)) {
            drawCircle(counter, d(r), center)
            drawCircle(ink, d(r), center, style = Stroke(d(1.5f)))
        }
        drawPath(wedge, ink, style = line)

        // Mug with steam, the steam squiggling like the counter's pattern.
        val handle = o(259f, 81f)
        drawCircle(Kitchen.Pink, d(10f), handle, style = Stroke(d(7f)))
        drawCircle(ink, d(13.5f), handle, style = line)
        drawRect(Kitchen.Pink, o(230f, 62f), Size(d(30f), d(base - 62f)))
        drawRect(ink, o(230f, 62f), Size(d(30f), d(base - 62f)), style = line)
        for (x in listOf(238f, 251f)) {
            val steam = Path().apply {
                moveTo(d(x), d(56f))
                quadraticTo(d(x - 5f), d(50f), d(x), d(44f))
                quadraticTo(d(x + 5f), d(38f), d(x), d(32f))
            }
            drawPath(steam, counterLine, style = Stroke(d(2f)))
        }

        // The counter edge.
        drawLine(counterLine, o(-6f, base), o(276f, base), strokeWidth = d(2f))
    }
}
