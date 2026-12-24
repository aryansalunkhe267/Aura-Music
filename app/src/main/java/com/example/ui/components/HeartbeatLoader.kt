package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A theme-coloured ECG heartbeat line that traces across while something is loading. */
@Composable
fun HeartbeatLoader(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    width: Dp = 84.dp,
    height: Dp = 28.dp
) {
    val transition = rememberInfiniteTransition(label = "heartbeat")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart),
        label = "heartbeatProgress"
    )

    Canvas(modifier = modifier.width(width).height(height)) {
        val w = size.width
        val h = size.height
        val mid = h / 2f
        // One heartbeat: flat, small bump, sharp spike up, deep dip, back to flat
        val pts = listOf(
            0.00f to 0f, 0.28f to 0f, 0.34f to -0.14f, 0.40f to 0f,
            0.46f to 0f, 0.50f to 0.18f, 0.55f to -0.48f, 0.60f to 0.40f, 0.65f to 0f,
            0.74f to 0f, 0.80f to -0.10f, 0.86f to 0f, 1.00f to 0f
        )
        val path = Path().apply {
            pts.forEachIndexed { i, (x, y) ->
                val px = x * w
                val py = mid + y * h
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
        }
        val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // faint full trace
        drawPath(path, color.copy(alpha = 0.18f), style = stroke)
        // bright part that follows the moving head
        val head = progress * w
        val tail = (head - w * 0.38f).coerceAtLeast(0f)
        clipRect(left = tail, top = 0f, right = head, bottom = h) {
            drawPath(path, color, style = stroke)
        }
        drawCircle(color, radius = 3.dp.toPx(), center = Offset(head, run {
            // y of the path at the head position (linear interpolation)
            val nx = (head / w).coerceIn(0f, 1f)
            var y = 0f
            for (i in 1 until pts.size) {
                if (nx <= pts[i].first) {
                    val (x0, y0) = pts[i - 1]; val (x1, y1) = pts[i]
                    y = y0 + (y1 - y0) * ((nx - x0) / (x1 - x0).coerceAtLeast(0.0001f)); break
                }
            }
            mid + y * h
        }))
    }
}
