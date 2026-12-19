package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Progress line for the mini player. The played part is a flowing wavy line while music is
 * playing, and it smoothly flattens into a straight line when paused.
 */
@Composable
fun WavyProgressLine(
    progress: Float,
    isPlaying: Boolean,
    color: Color,
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val twoPi = (2.0 * PI).toFloat()
    var phase by remember { mutableFloatStateOf(0f) }

    // Only animate while playing so a paused player does not redraw every frame
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val seconds = (now - last) / 1_000_000_000f
                phase = (phase + seconds * twoPi * 0.8f) % twoPi
                last = now
            }
        }
    }

    val amplitude by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(400),
        label = "wave_amplitude"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
    ) {
        val width = size.width
        val midY = size.height / 2f
        val amplitudePx = 2.5.dp.toPx() * amplitude
        val wavelengthPx = 28.dp.toPx()
        val strokePx = 2.5.dp.toPx()
        val progressX = width * progress.coerceIn(0f, 1f)

        // Remaining (unplayed) part: flat track
        if (progressX < width) {
            drawLine(
                color = trackColor,
                start = Offset(progressX, midY),
                end = Offset(width, midY),
                strokeWidth = strokePx,
                cap = StrokeCap.Round
            )
        }

        // Played part: wavy line
        if (progressX > 0f) {
            val path = Path()
            var x = 0f
            path.moveTo(0f, midY + amplitudePx * sin(-phase))
            while (x < progressX) {
                x = (x + 3f).coerceAtMost(progressX)
                path.lineTo(x, midY + amplitudePx * sin(twoPi * x / wavelengthPx - phase))
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}
