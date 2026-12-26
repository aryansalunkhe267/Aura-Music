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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Solace sound-wave loader: a row of rounded bars that dance like an equaliser, painted in the
 * logo's teal -> blue -> purple gradient. (Name kept so existing call sites keep working.)
 */
@Composable
fun HeartbeatLoader(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    width: Dp = 96.dp,
    height: Dp = 40.dp
) {
    val transition = rememberInfiniteTransition(label = "wave")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "waveT"
    )
    val brush = Brush.horizontalGradient(
        listOf(Color(0xFF4DD0C1), Color(0xFF5B9BD5), Color(0xFFB65FB0))
    )
    Canvas(modifier = modifier.width(width).height(height)) {
        val bars = 13
        val gap = size.width / bars
        val barW = gap * 0.52f
        for (i in 0 until bars) {
            // envelope: taller in the middle like the logo, plus two travelling sine phases
            val env = 0.35f + 0.65f * sin(PI * (i + 0.5) / bars).toFloat()
            val wave = 0.5f + 0.5f * sin(2 * PI * (t * 1f + i * 0.11)).toFloat()
            val wave2 = 0.5f + 0.5f * sin(2 * PI * (t * 2f - i * 0.19)).toFloat()
            val h = size.height * (0.16f + 0.84f * env * (0.6f * wave + 0.4f * wave2)).coerceIn(0.12f, 1f)
            val x = i * gap + (gap - barW) / 2f
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}
