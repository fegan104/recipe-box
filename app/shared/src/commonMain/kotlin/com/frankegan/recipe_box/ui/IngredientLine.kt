package com.frankegan.recipe_box.ui

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * One ingredient as it reads on a recipe card: "flour ··········· 1 ½ cups".
 * The amount (in the typewriter face) never wraps; the name wraps, up to [maxLines]
 * and then ellipsizes. Lines without an amount are just the name.
 */
@Composable
fun IngredientLine(
    item: String,
    amount: String,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    textDecoration: TextDecoration? = null,
    itemColor: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
) {
    val name = @Composable {
        Text(
            item,
            style = MaterialTheme.typography.bodyLarge,
            color = itemColor,
            textDecoration = textDecoration,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (amount.isBlank()) {
        androidx.compose.foundation.layout.Box(modifier) { name() }
        return
    }
    val dots = MaterialTheme.colorScheme.onSurfaceVariant
    LeaderLine(
        modifier = modifier,
        start = name,
        leader = {
            Canvas(Modifier) {
                var x = 0f
                while (x < size.width) {
                    drawCircle(dots, radius = 1.dp.toPx(), center = Offset(x + 1.dp.toPx(), size.height / 2))
                    x += 4.dp.toPx()
                }
            }
        },
        end = {
            Text(
                amount,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                textDecoration = textDecoration,
                maxLines = 1,
            )
        },
    )
}

/**
 * Lays out [start], a dotted [leader] that fills the gap, and [end], with the
 * leader and [end] sitting on the baseline of the last line of [start].
 */
@Composable
private fun LeaderLine(
    modifier: Modifier,
    start: @Composable () -> Unit,
    leader: @Composable () -> Unit,
    end: @Composable () -> Unit,
) {
    Layout(contents = listOf(start, leader, end), modifier = modifier) { (startM, leaderM, endM), constraints ->
        val minLeader = 24.dp.roundToPx()
        val gap = 6.dp.roundToPx()
        val endP = endM.first().measure(constraints.copy(minWidth = 0))
        val startMax = (constraints.maxWidth - endP.width - minLeader - gap * 2).coerceAtLeast(0)
        val startP = startM.first().measure(constraints.copy(minWidth = 0, maxWidth = startMax))
        val leaderWidth = (constraints.maxWidth - startP.width - endP.width - gap * 2).coerceAtLeast(0)
        val dotRow = 4.dp.roundToPx()
        val leaderP = leaderM.first().measure(Constraints.fixed(leaderWidth, dotRow))
        val height = maxOf(startP.height, endP.height)
        layout(constraints.maxWidth, height) {
            val lastBaseline = startP[LastBaseline]
            startP.place(0, 0)
            endP.place(constraints.maxWidth - endP.width, lastBaseline - endP[FirstBaseline])
            leaderP.place(startP.width + gap, lastBaseline - dotRow)
        }
    }
}
