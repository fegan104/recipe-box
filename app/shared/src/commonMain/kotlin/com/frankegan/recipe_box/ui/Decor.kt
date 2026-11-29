package com.frankegan.recipe_box.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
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

/**
 * The shopping list's still life, a companion to [KitchenStillLife]: a mustard paper grocery bag with the
 * counter's checkerboard band, a baguette and a cobalt milk carton poking out, a tomato and a lemon that
 * rolled free, and a shopping note with one thing ticked off. Flat, with ink outlines.
 */
@Composable
fun GroceryStillLife(modifier: Modifier = Modifier) {
    val ink = Kitchen.Ink
    val counterLine = Kitchen.counterLine()
    Canvas(modifier.size(width = 270.dp, height = 118.dp)) {
        fun d(value: Float) = value.dp.toPx()
        fun o(x: Float, y: Float) = Offset(d(x), d(y))
        val line = Stroke(width = d(2f))
        val thin = Stroke(width = d(1.5f))
        val base = 116f

        // The shopping note, leaning a little, with lines of writing and one box ticked.
        rotate(-7f, o(30f, base - 26f)) {
            drawRect(Kitchen.Label, o(10f, base - 54f), Size(d(40f), d(52f)))
            drawRect(ink, o(10f, base - 54f), Size(d(40f), d(52f)), style = line)
            for ((i, y) in listOf(base - 44f, base - 32f, base - 20f).withIndex()) {
                drawRect(ink, o(16f, y - 3f), Size(d(6f), d(6f)), style = thin)
                drawLine(ink, o(26f, y), o(if (i == 1) 38f else 44f, y), strokeWidth = d(1.5f))
            }
            // The first one's done.
            drawLine(Kitchen.Tomato, o(16f, base - 44f), o(19f, base - 41f), strokeWidth = d(2f))
            drawLine(Kitchen.Tomato, o(19f, base - 41f), o(24f, base - 49f), strokeWidth = d(2f))
        }

        // A tomato that rolled out, with a star of a stem.
        val tomato = o(74f, base - 16f)
        drawCircle(Kitchen.Tomato, d(16f), tomato)
        drawCircle(ink, d(16f), tomato, style = line)
        val stem = o(74f, base - 32f)
        for (end in listOf(o(66f, base - 35f), o(82f, base - 35f), o(74f, base - 38f))) {
            drawLine(counterLine, stem, end, strokeWidth = d(2.5f))
        }

        // Behind the bag: a baguette with its scores, leaning out to the right...
        rotate(32f, o(160f, 50f)) {
            drawRoundRect(Kitchen.Label, o(152f, 4f), Size(d(17f), d(78f)), CornerRadius(d(8.5f)))
            drawRoundRect(ink, o(152f, 4f), Size(d(17f), d(78f)), CornerRadius(d(8.5f)), style = line)
            for (y in listOf(16f, 30f, 44f)) drawLine(ink, o(156f, y + 6f), o(165f, y), strokeWidth = d(1.5f))
        }
        // ...and a milk carton with a gabled top and a paper label.
        val carton = Path().apply {
            moveTo(d(106f), d(54f)); lineTo(d(106f), d(26f)); lineTo(d(117f), d(14f)); lineTo(d(128f), d(26f)); lineTo(d(128f), d(54f)); close()
        }
        drawPath(carton, Kitchen.Cobalt)
        drawRect(Kitchen.Label, o(106f, 32f), Size(d(22f), d(10f)))
        drawPath(carton, ink, style = line)
        drawLine(ink, o(106f, 26f), o(128f, 26f), strokeWidth = d(1.5f))

        // The bag: mustard paper, a zigzag top edge, and the counter's checkerboard as a band.
        val top = 50f
        val bag = Path().apply {
            moveTo(d(96f), d(base)); lineTo(d(96f), d(top))
            var x = 96f
            var up = true
            while (x < 172f) { x += 4f; lineTo(d(minOf(x, 172f)), d(if (up) top - 3f else top)); up = !up }
            lineTo(d(172f), d(base)); close()
        }
        drawPath(bag, Kitchen.Mustard)
        val band = base - 30f
        var column = 0
        var x = 96f
        while (x < 172f) {
            for (row in 0..1) if ((row + column) % 2 == 0) {
                drawRect(ink, o(x, band + row * 4f), Size(d(minOf(4f, 172f - x)), d(4f)))
            }
            x += 4f; column++
        }
        drawPath(bag, ink, style = line)

        // A lemon, rolled off to the right.
        val lemon = Path().apply {
            moveTo(d(206f), d(base - 12f))
            quadraticTo(d(206f), d(base - 26f), d(224f), d(base - 26f))
            quadraticTo(d(242f), d(base - 26f), d(244f), d(base - 12f))
            quadraticTo(d(242f), d(base), d(224f), d(base))
            quadraticTo(d(206f), d(base), d(206f), d(base - 12f))
            close()
        }
        drawPath(lemon, Kitchen.Mustard)
        drawPath(lemon, ink, style = line)
        // A little nub at each end.
        drawLine(counterLine, o(244f, base - 12f), o(249f, base - 13f), strokeWidth = d(2f))
        drawLine(counterLine, o(201f, base - 11f), o(206f, base - 12f), strokeWidth = d(2f))

        // The counter edge.
        drawLine(counterLine, o(-6f, base), o(276f, base), strokeWidth = d(2f))
    }
}
