/*
 * SaltUI
 * Copyright (C) 2026 Moriafly
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.moriafly.salt.ui

import androidx.compose.animation.core.generateDecayAnimationSpec
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.gestures.LocalFlingPressThresholdDpPerSecond
import com.moriafly.salt.ui.gestures.cupertino.CupertinoFlingBehavior
import com.moriafly.salt.ui.gestures.cupertino.CupertinoOverscrollEffectFactory
import com.moriafly.salt.ui.gestures.cupertino.CupertinoScrollDecayAnimationSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, UnstableSaltUiApi::class)
class VerticalTouchScrollTest {
    @Test
    fun defaultPressOnlyStopsEvenASlowFling() = checkFlingPress(null, expectedClicks = 0)

    @Test
    fun configuredThresholdLetsASlowFlingStopAndClick() = checkFlingPress(16f, expectedClicks = 1)

    @Test
    fun lowerThresholdKeepsTheSamePressForBraking() = checkFlingPress(2f, expectedClicks = 0)

    private fun checkFlingPress(threshold: Float?, expectedClicks: Int) =
        runDesktopComposeUiTest {
            val state = ScrollState(0)
            val decay = CupertinoScrollDecayAnimationSpec().generateDecayAnimationSpec<Float>()
            val fling = CupertinoFlingBehavior(decay)
            var clicks = 0
            setContent {
                CompositionLocalProvider(LocalFlingPressThresholdDpPerSecond provides threshold) {
                    val list = Modifier.size(240.dp).testTag("list")
                    Column(list.verticalScroll(state, flingBehavior = fling)) {
                        Box(Modifier.size(240.dp, 2000.dp).clickable { clicks++ })
                    }
                }
            }
            val list = onNodeWithTag("list")
            mainClock.autoAdvance = false
            list.performTouchInput {
                down(center)
                repeat(5) { moveBy(Offset(0f, -height * .07f), delayMillis = 16) }
                up()
            }
            // The same fling is still moving slowly when the user taps.
            mainClock.advanceTimeBy(2400)
            assertTrue(state.isScrollInProgress)
            list.performTouchInput {
                down(center)
                up()
            }
            mainClock.advanceTimeBy(64)
            val stopped = state.value
            mainClock.advanceTimeBy(400)
            assertEquals(stopped, state.value)
            assertEquals(expectedClicks, clicks)
            mainClock.autoAdvance = true
        }

    @Test
    fun defaultOverscrollKeepsTheTouchBoundaryAtTheViewportEdge() =
        runDesktopComposeUiTest {
            val state = ScrollState(0)
            setContent {
                CompositionLocalProvider(
                    LocalOverscrollFactory provides CupertinoOverscrollEffectFactory()
                ) {
                    Column(Modifier.size(260.dp, 300.dp).testTag("page")) {
                        Box(Modifier.height(60.dp))
                        Column(Modifier.size(240.dp).verticalScroll(state)) {
                            Box(Modifier.size(240.dp, 900.dp).testTag("content"))
                        }
                    }
                }
            }
            val page = onNodeWithTag("page")

            fun top() = onNodeWithTag("content").fetchSemanticsNode().boundsInRoot.top
            val edge = top()
            mainClock.autoAdvance = false
            page.performTouchInput {
                down(0, center)
                moveBy(0, Offset(0f, 100.dp.toPx()))
            }
            mainClock.advanceTimeBy(48)
            val pulled = top()
            assertTrue(pulled > edge)

            // The empty space above the list still belongs to the page.
            page.performTouchInput {
                down(1, Offset(center.x, edge - 1f))
                moveBy(1, Offset(0f, 60.dp.toPx()))
                up(1)
            }
            mainClock.advanceTimeBy(48)
            assertEquals(pulled, top(), 1f)

            // The first pixel inside the viewport must scroll even when no row is there.
            page.performTouchInput {
                down(1, Offset(center.x, edge))
                moveBy(1, Offset(0f, 60.dp.toPx()))
            }
            mainClock.advanceTimeBy(48)
            assertTrue(top() > pulled)
            page.performTouchInput {
                up(1)
                up(0)
            }
            mainClock.advanceTimeBy(1200)
            assertEquals(edge, top(), 1f)
            mainClock.autoAdvance = true
        }

    @Test
    fun verticalSlopCountsOnlyVerticalMotionWithoutAHorizontalParent() =
        runDesktopComposeUiTest {
            val state = ScrollState(0)
            var slop = 0f
            setContent {
                slop = LocalViewConfiguration.current.touchSlop
                Column(Modifier.size(240.dp).testTag("list").verticalScroll(state)) {
                    Box(Modifier.height(1800.dp))
                }
            }
            val list = onNodeWithTag("list")
            list.performTouchInput {
                down(center)
                moveBy(Offset(3f * slop, -slop / 2))
            }
            runOnIdle { assertEquals(0, state.value) }
            list.performTouchInput { moveBy(Offset(0f, -slop / 2)) }
            runOnIdle { assertEquals(0, state.value) }
            list.performTouchInput { moveBy(Offset(0f, -slop)) }
            runOnIdle { assertEquals(slop, state.value.toFloat(), 1f) }
            list.performTouchInput { up() }
        }

    @Test
    fun twoFingersShareOneScrollUntilTheLastTouchLifts() =
        runDesktopComposeUiTest {
            val state = ScrollState(0)
            setContent {
                Column(Modifier.size(240.dp).testTag("list").verticalScroll(state)) {
                    Box(Modifier.height(1800.dp))
                }
            }
            val list = onNodeWithTag("list")
            mainClock.autoAdvance = false
            list.performTouchInput {
                down(0, Offset(width * .25f, height * .9f))
                down(1, Offset(width * .75f, height * .9f))
                repeat(3) {
                    updatePointerBy(0, Offset(0f, -height * .08f))
                    updatePointerBy(1, Offset(0f, -height * .08f))
                    move()
                }
            }
            mainClock.advanceTimeBy(32)
            val start = state.value
            assertTrue(start > 0)
            list.performTouchInput {
                updatePointerBy(0, Offset(0f, -height * .1f))
                updatePointerBy(1, Offset(0f, -height * .1f))
                move()
            }
            mainClock.advanceTimeBy(32)
            val together = state.value
            list.performTouchInput {
                moveBy(1, Offset(0f, -height * .1f))
                up(1)
            }
            mainClock.advanceTimeBy(32)
            val held = state.value
            assertTrue(together > start)
            assertEquals((together - start).toFloat(), (held - together).toFloat(), 1f)
            mainClock.advanceTimeBy(320)
            assertEquals(held, state.value)
            list.performTouchInput {
                repeat(3) { moveBy(0, Offset(0f, -height * .07f)) }
            }
            mainClock.advanceTimeBy(32)
            val beforeRelease = state.value
            assertTrue(beforeRelease > held)
            list.performTouchInput { up(0) }
            mainClock.advanceTimeBy(96)
            assertTrue(state.value > beforeRelease)
            mainClock.autoAdvance = true
        }
}
