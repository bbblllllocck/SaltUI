/*
 * SaltUI
 * Copyright (C) 2025 Moriafly
 * Copyright 2020 The Android Open Source Project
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

@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.moriafly.salt.ui.gestures

import androidx.compose.foundation.gestures.DragEvent
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.TouchSlopDetector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.fastForEach
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

// Same horizontal cone as Compose Foundation's DragGestureNode, measured from the x axis.
private const val HORIZONTAL_ANGLE_UPPER_BOUND = 30f

/**
 * One vertical drag for all the touches on this scrollable. Only the last finger
 * can fling, using its own velocity. A touch claimed by a child (e.g. reordering)
 * leaves the gesture independently of the other fingers.
 */
internal class VerticalTouchDrag(
    private val horizontalParentWaiting: () -> Boolean,
    private val dispatch: (DragEvent) -> Unit
) {
    private class Finger(
        down: PointerInputChange
    ) {
        val slop = TouchSlopDetector(Orientation.Vertical)
        val velocity = VelocityTracker().apply { addPointerInputChange(down) }
        var scrolling = false
    }

    private val fingers = mutableMapOf<PointerId, Finger>()
    var dragging = false
        private set

    val hasTouches: Boolean get() = fingers.isNotEmpty()

    fun onInitial(event: PointerEvent) {
        event.changes.fastForEach { change ->
            when {
                change.isConsumed -> fingers.remove(change.id)
                change.changedToDownIgnoreConsumed() -> fingers[change.id] = Finger(change)
                // A resting finger must not click the row after another finger scrolled it.
                dragging && change.changedToUpIgnoreConsumed() && change.id in fingers ->
                    change.consume()
            }
        }
    }

    fun onMain(event: PointerEvent, config: ViewConfiguration) {
        var up = 0f
        var down = 0f
        var release = Velocity.Zero
        event.changes.fastForEach { change ->
            val finger = fingers[change.id] ?: return@fastForEach
            if (change.changedToDownIgnoreConsumed()) return@fastForEach
            if (!change.pressed) {
                fingers.remove(change.id)
                if (dragging && finger.scrolling && fingers.isEmpty()) {
                    finger.velocity.addPointerInputChange(change)
                    val max = config.maximumFlingVelocity
                    release = finger.velocity.calculateVelocity(Velocity(max, max))
                }
                return@fastForEach
            }
            if (change.isConsumed) {
                fingers.remove(change.id)
                return@fastForEach
            }

            val movement = change.positionChange()
            var delta = movement.y
            if (movement != Offset.Zero) finger.velocity.addPointerInputChange(change)
            if (!finger.scrolling) {
                val overSlop = finger.slop.getPostSlopOffset(movement, config.touchSlop)
                if (!overSlop.isSpecified) return@fastForEach

                // Yield only when a horizontal parent can actually take this motion.
                val travel = finger.slop.totalPositionChange
                val angle = atan2(abs(travel.y), abs(travel.x)) * (180f / PI).toFloat()
                if (angle <= HORIZONTAL_ANGLE_UPPER_BOUND && horizontalParentWaiting()) {
                    return@fastForEach
                }

                delta = overSlop.y
                finger.scrolling = true
                if (!dragging) {
                    dragging = true
                    dispatch(DragEvent.DragStarted(change.position - overSlop))
                }
            }

            // Keep an accepted finger even when only another finger moved this frame.
            change.consume()
            // Count each direction once. A resting finger neither slows nor amplifies a swipe.
            up = minOf(up, delta)
            down = maxOf(down, delta)
        }
        if (up + down != 0f) {
            dispatch(DragEvent.DragDelta(Offset(0f, up + down), false))
        }
        if (dragging && fingers.isEmpty()) {
            dragging = false
            dispatch(DragEvent.DragStopped(release, false))
        }
    }

    fun onFinal(event: PointerEvent) {
        // A parent may have claimed a pending move after our Main pass.
        event.changes.fastForEach { change ->
            if (change.previousPressed && change.pressed && change.isConsumed &&
                fingers[change.id]?.scrolling == false
            ) {
                fingers.remove(change.id)
            }
        }
        if (dragging && !hasTouches) cancel()
    }

    fun cancel() {
        fingers.clear()
        if (dragging) dispatch(DragEvent.DragCancelled)
        dragging = false
    }
}
