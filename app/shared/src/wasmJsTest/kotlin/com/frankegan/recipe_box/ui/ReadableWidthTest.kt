package com.frankegan.recipe_box.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class ReadableWidthTest {
    /** On a wide screen the page scrolls with the pointer in the margin, not only over the text. */
    @Test
    fun aWideListScrollsFromItsMargin() = runComposeUiTest {
        val list = LazyListState()
        var inset = 0.dp
        setContent {
            inset = readableInset(max = 300.dp)
            LazyColumn(
                Modifier.fillMaxSize().testTag("list"),
                state = list,
                contentPadding = PaddingValues(start = inset, end = inset),
            ) {
                items(100) { Text("Line $it", Modifier.height(40.dp)) }
            }
        }
        assertTrue(inset > 0.dp, "The test window should be wider than the reading width, but the inset is $inset")

        onNodeWithTag("list").performMouseInput {
            moveTo(Offset(5f, centerY)) // in the left margin, outside the text
            scroll(400f)
        }
        waitForIdle()
        assertTrue(list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0, "The list didn't scroll")
    }
}
