package com.moriafly.salt.ui.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

@Composable
internal actual fun rememberReorderFeedback(): (ReorderFeedback) -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) {
        { feedback ->
            val type = when (feedback) {
                ReorderFeedback.Start -> HapticFeedbackType.LongPress
                ReorderFeedback.Tick -> HapticFeedbackType.SegmentFrequentTick
                ReorderFeedback.End -> HapticFeedbackType.GestureEnd
            }
            haptic.performHapticFeedback(type)
        }
    }
}
