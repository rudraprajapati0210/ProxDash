package com.proxdash.ui

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import android.graphics.Paint
import android.graphics.Typeface
import com.proxdash.data.BackgroundBudget
import com.proxdash.data.PaletteChoice
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.cos
import kotlin.math.sin

/** A single draw surface; animation state is read only by Canvas, not the Compose tree. */
@Composable
internal fun LiveBackground(budget: BackgroundBudget, visible: Boolean, palette: PaletteChoice,
                            modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val base = scheme.background
    val dark = base.luminance() < 0.20f
    // Native interpretations of CSS Mesh's "dreamy" (light) and "twilightDark" (dark).
    val colors = when {
        palette == PaletteChoice.VERY_PERI && !dark -> listOf(
            Color(0xFFFFAFCB), Color(0xFFB9A8F1), Color(0xFFFFC7A7))
        palette == PaletteChoice.VERY_PERI && dark -> listOf(
            Color(0xFF7655A8), Color(0xFF34477D), Color(0xFF9D4E77))
        palette == PaletteChoice.CLASSIC_BLUE && dark -> listOf(
            Color(0xFF497BA9), Color(0xFF284776), Color(0xFF786A9F))
        dark -> listOf(scheme.primary, scheme.primaryContainer, scheme.secondary)
        else -> listOf(lerp(scheme.primary, Color.White, 0.50f),
            lerp(scheme.secondary, Color.White, 0.48f),
            lerp(scheme.primaryContainer, Color.White, 0.25f))
    }
    val tint = if (dark) 0.24f else 0.42f
    val rainPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 18f
    } }
    var seconds by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(budget.framesPerSecond, visible) {
        if (!visible || budget.framesPerSecond == 0) { seconds = 0f; return@LaunchedEffect }
        val start = SystemClock.elapsedRealtime()
        while (isActive) {
            seconds = (SystemClock.elapsedRealtime() - start) / 1000f
            delay(1000L / budget.framesPerSecond)
        }
    }
    Canvas(modifier.fillMaxSize()) {
        drawRect(base)
        if (budget.layers == 0) return@Canvas
        if (palette == PaletteChoice.MATRIX) {
            val columns = (size.width / 30f).toInt().coerceIn(8, 48)
            val rows = (size.height / 32f).toInt().coerceIn(8, 36)
            val glyphs = "01ABCDEF[]{}<>/"
            for (column in 0 until columns) {
                val drift = if (visible) (seconds * (9 + column % 5)).toInt() else 0
                for (row in 0 until rows) {
                    val head = (drift + column * 7) % rows
                    val distance = (row - head + rows) % rows
                    if (distance > 9) continue
                    rainPaint.color = android.graphics.Color.argb(
                        if (distance == 0) 115 else (60 - distance * 5).coerceAtLeast(8),
                        75, 236, 113)
                    val char = glyphs[(column * 17 + row * 13 + drift / 3) % glyphs.length].toString()
                    drawContext.canvas.nativeCanvas.drawText(char, column * size.width / columns,
                        row * size.height / rows, rainPaint)
                }
            }
            return@Canvas
        }
        val time = seconds
        val span = maxOf(size.width, size.height)
        repeat(budget.layers) { index ->
            val phase = index * 2.15f
            val x = size.width * (0.16f + index * 0.34f + sin(time * 0.017f + phase) * 0.08f)
            val y = size.height * (0.28f + (index % 2) * 0.38f + cos(time * 0.014f + phase) * 0.08f)
            drawRect(Brush.radialGradient(
                colors = listOf(colors[index].copy(alpha = tint), Color.Transparent),
                center = Offset(x, y), radius = span * 0.72f,
            ))
        }
    }
}
