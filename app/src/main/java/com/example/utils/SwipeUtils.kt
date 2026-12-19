package com.example.utils

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

/**
 * Jio Saavn style track gesture:
 * swipe LEFT  -> next song in the queue
 * swipe RIGHT -> previous song
 * Gives a short haptic tick when the swipe is accepted.
 */
fun Modifier.swipeToChangeTrack(
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
    thresholdDp: Float = 72f
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val thresholdPx = with(LocalDensity.current) { thresholdDp.dp.toPx() }
    val currentLeft by rememberUpdatedState(onSwipeLeft)
    val currentRight by rememberUpdatedState(onSwipeRight)

    pointerInput(thresholdPx) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                when {
                    total <= -thresholdPx -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentLeft()
                    }
                    total >= thresholdPx -> {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentRight()
                    }
                }
                total = 0f
            },
            onDragCancel = { total = 0f },
            onHorizontalDrag = { change, dragAmount ->
                change.consume()
                total += dragAmount
            }
        )
    }
}
