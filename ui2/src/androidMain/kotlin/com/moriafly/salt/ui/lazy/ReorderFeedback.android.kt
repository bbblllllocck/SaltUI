package com.moriafly.salt.ui.lazy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat

@Composable
internal actual fun rememberReorderFeedback(): (ReorderFeedback) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { feedback ->
            val type = when (feedback) {
                ReorderFeedback.Start -> HapticFeedbackConstantsCompat.DRAG_START
                ReorderFeedback.Tick -> HapticFeedbackConstantsCompat.SEGMENT_FREQUENT_TICK
                ReorderFeedback.End -> HapticFeedbackConstantsCompat.GESTURE_END
            }
            ViewCompat.performHapticFeedback(view, type)
        }
    }
}
