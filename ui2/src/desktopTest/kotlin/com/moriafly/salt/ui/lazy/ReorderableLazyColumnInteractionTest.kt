package com.moriafly.salt.ui.lazy

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.UnstableSaltUiApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, UnstableSaltUiApi::class)
class ReorderableLazyColumnInteractionTest {
    @Test
    fun onlyTheHandleMovesAnOccurrenceAndTheNextDragUsesTheVisibleOrder() =
        runDesktopComposeUiTest {
            val original = listOf(0, 1, 2, 3)
            var rows by mutableStateOf(original)
            val changes = mutableListOf<List<Int>>()
            setContent {
                ReorderableLazyColumn(
                    items = rows,
                    key = { it },
                    onReorder = { changes += it },
                    modifier = Modifier.size(260.dp, 360.dp)
                ) { id ->
                    Box(Modifier.fillMaxWidth().height(72.dp).testTag("row-$id")) {
                        BasicText("Same title")
                        Box(
                            Modifier.align(Alignment.CenterEnd).size(48.dp)
                                .testTag("handle-$id").then(dragHandle)
                        )
                    }
                }
            }

            fun bounds(id: Int) = onNodeWithTag("handle-$id").fetchSemanticsNode().boundsInRoot

            fun order() = original.sortedBy { bounds(it).center.y }

            fun drag(from: Int, to: Int, inset: Float) {
                val handle = bounds(from)
                val start = Offset(handle.left + inset, handle.center.y)
                val end = Offset(start.x, bounds(to).center.y)
                onRoot().performTouchInput {
                    down(start)
                    advanceEventTime(700)
                    moveTo(end)
                    up()
                }
                waitForIdle()
            }

            drag(0, 2, -12f)
            assertTrue(changes.isEmpty())
            assertEquals(original, order())
            drag(0, 2, 0f)
            val first = listOf(1, 2, 0, 3)
            assertEquals(first, order())
            drag(3, 1, bounds(3).width / 2)
            val second = listOf(3, 1, 2, 0)
            assertEquals(listOf(first, second), changes)
            assertEquals(second, order())
            runOnIdle { rows = first }
            assertEquals(second, order())
            runOnIdle { rows = second }
            assertEquals(second, order())
            runOnIdle { rows = original }
            assertEquals(original, order())
        }

    @Test
    fun crossingSeveralRowsOnlySignalsPickupAndRelease() = runDesktopComposeUiTest {
        val feedback = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                feedback += hapticFeedbackType
            }
        }
        var order by mutableStateOf(listOf(1, 2, 3))
        setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorder) {
                ReorderableLazyColumn(
                    items = order,
                    key = { it },
                    onReorder = { order = it }
                ) { id ->
                    Box(Modifier.size(72.dp).testTag("row-$id").then(dragHandle))
                }
            }
        }

        fun center(id: Int) = onNodeWithTag("row-$id").fetchSemanticsNode().boundsInRoot.center
        val first = center(1)
        val second = center(2)
        val third = center(3)
        onRoot().performTouchInput {
            down(first)
            advanceEventTime(700)
            moveTo(second)
            moveTo(third)
            up()
        }
        waitForIdle()
        assertEquals(listOf(2, 3, 1), order)
        assertEquals(listOf(HapticFeedbackType.LongPress, HapticFeedbackType.GestureEnd), feedback)
    }

    @Test
    fun removingTheHeldRowDoesNotSubmitTheStaleOrder() = runDesktopComposeUiTest {
        var rows by mutableStateOf(listOf(1, 2, 3))
        val changes = mutableListOf<List<Int>>()
        setContent {
            ReorderableLazyColumn(items = rows, key = { it }, onReorder = { changes += it }) { id ->
                Box(Modifier.fillMaxWidth().height(64.dp).testTag("row-$id").then(dragHandle))
            }
        }

        fun center(id: Int) = onNodeWithTag("row-$id").fetchSemanticsNode().boundsInRoot.center
        val from = center(3)
        val to = center(1)
        mainClock.autoAdvance = false
        try {
            onRoot().performTouchInput {
                down(from)
                advanceEventTime(700)
                moveTo(to)
            }
            mainClock.advanceTimeBy(64)
            runOnIdle { rows = listOf(1, 2) }
            mainClock.advanceTimeBy(64)
            onRoot().performTouchInput { up() }
        } finally {
            mainClock.autoAdvance = true
        }
        onNodeWithTag("row-3").assertDoesNotExist()
        assertTrue(center(1).y < center(2).y)
        assertTrue(changes.isEmpty())
    }

    @Test
    fun altArrowMovesOnceAndStopsAtTheBoundary() = runDesktopComposeUiTest {
        val changes = mutableListOf<List<Int>>()
        var rows by mutableStateOf(listOf(1, 2, 3))
        setContent {
            ReorderableLazyColumn(items = rows, key = { it }, onReorder = {
                changes += it
                rows = it
            }) { id ->
                Box(Modifier.size(72.dp).testTag("row-$id").then(dragHandle).focusable())
            }
        }
        val item = onNodeWithTag("row-2")
        item.requestFocus()
        repeat(2) {
            item.performKeyInput {
                keyDown(Key.AltLeft)
                pressKey(Key.DirectionUp)
                keyUp(Key.AltLeft)
            }
            waitForIdle()
        }
        assertEquals(listOf(listOf(2, 1, 3)), changes)
        val first = item.fetchSemanticsNode().boundsInRoot
        assertTrue(first.bottom <= onNodeWithTag("row-1").fetchSemanticsNode().boundsInRoot.top)
    }
}
