package com.pronige.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Liquid backdrop: pure black canvas with slowly drifting white orbs —
 * gives the glass panels something real to float over.
 */
@Composable
fun LiquidBackground(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "liquid")
    val t1 by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val t2 by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(22000, easing = LinearEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val t3 by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(27000, easing = LinearEasing), RepeatMode.Reverse),
        label = "b3"
    )

    Canvas(modifier) {
        drawRect(Color.Black)
        val w = size.width
        val h = size.height

        fun orb(x: Float, y: Float, r: Float, alpha: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = alpha), Color.Transparent),
                    center = Offset(x, y),
                    radius = r
                ),
                radius = r,
                center = Offset(x, y)
            )
        }

        orb(w * (0.15f + 0.10f * t1), h * (0.12f + 0.05f * t2), w * 0.55f, 0.10f)
        orb(w * (0.92f - 0.12f * t2), h * (0.26f + 0.08f * t1), w * 0.45f, 0.07f)
        orb(w * (0.50f + 0.15f * t3), h * (0.85f - 0.10f * t2), w * 0.60f, 0.06f)
    }
}
