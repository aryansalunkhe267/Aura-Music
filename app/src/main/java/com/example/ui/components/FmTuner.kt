package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.utils.Haptics
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * FM dial 87.5 - 108.0 MHz. Drag the ruler sideways; every 0.1 MHz gives a haptic tick.
 * [onTuned] is called (with the frequency, e.g. "91.1") on every change; the caller debounces.
 */
@Composable
fun FmTuner(
    onTuned: (String) -> Unit,
    modifier: Modifier = Modifier,
    min: Float = 87.5f,
    max: Float = 108.0f
) {
    val context = LocalContext.current
    var freq by remember { mutableFloatStateOf(98.3f) }
    val primary = MaterialTheme.colorScheme.primary
    val pxPerTenth = with(LocalDensity.current) { 9.dp.toPx() }

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = "%.1f MHz".format(freq),
            fontSize = 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = primary
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(top = 4.dp)
                .pointerInput(Unit) {
                    var acc = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { acc = 0f },
                        onHorizontalDrag = { change, drag ->
                            change.consume()
                            acc -= drag // dragging left tunes up, like a real dial
                            val steps = (acc / pxPerTenth).toInt()
                            if (steps != 0) {
                                acc -= steps * pxPerTenth
                                val newTenths = ((freq * 10).roundToInt() + steps)
                                    .coerceIn((min * 10).roundToInt(), (max * 10).roundToInt())
                                val nf = newTenths / 10f
                                if (nf != freq) {
                                    freq = nf
                                    Haptics.tick(context)
                                    onTuned("%.1f".format(nf))
                                }
                            }
                        }
                    )
                }
        ) {
            val cx = size.width / 2f
            val centerTenth = freq * 10f
            val half = (cx / pxPerTenth).toInt() + 2
            val base = centerTenth.roundToInt()
            for (t in (base - half)..(base + half)) {
                if (t < (min * 10).roundToInt() || t > (max * 10).roundToInt()) continue
                val x = cx + (t - centerTenth) * pxPerTenth
                val major = t % 10 == 0
                val mid = t % 5 == 0
                val h = if (major) 26.dp.toPx() else if (mid) 18.dp.toPx() else 11.dp.toPx()
                val fade = (1f - abs(x - cx) / cx).coerceIn(0.15f, 1f)
                drawLine(
                    Color.White.copy(alpha = 0.55f * fade),
                    Offset(x, size.height),
                    Offset(x, size.height - h),
                    strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            drawLine(primary, Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
