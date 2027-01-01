package com.moriafly.salt.ui.lazy

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

@Composable
internal actual fun rememberReorderFeedback(): (ReorderFeedback) -> Unit {
    val view = LocalView.current
    return remember(view) {
        { feedback ->
            when (feedback) {
                ReorderFeedback.Start -> if (Build.VERSION.SDK_INT >= 34) {
                    view.performHapticFeedback(HapticFeedbackConstants.DRAG_START)
                }
                ReorderFeedback.End -> if (Build.VERSION.SDK_INT >= 30) {
                    view.performHapticFeedback(HapticFeedbackConstants.GESTURE_END)
                }
            }
        }
    }
}
