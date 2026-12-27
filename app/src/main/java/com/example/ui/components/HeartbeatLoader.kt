package com.example.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Plain white spinning circle (name kept so existing call sites keep working). */
@Composable
fun HeartbeatLoader(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    width: Dp = 36.dp,
    height: Dp = 36.dp
) {
    CircularProgressIndicator(
        modifier = modifier.size(36.dp),
        color = if (color == Color.Unspecified) Color.White else color,
        strokeWidth = 3.dp
    )
}
