package com.neoanime.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class NeoPalette(
    val darkMode: Boolean,
    val bg: Color,
    val paper: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val shadow: Color,
    val accent: Color,
    val cobalt: Color = Color(0xFF2545E8),
    val yellow: Color = Color(0xFFFFD02E),
    val pink: Color = Color(0xFFFF8FBE),
    val green: Color = Color(0xFF35C759),
    val red: Color = Color(0xFFFF4B3E),
    val pad: Dp = 14.dp,
    val rowHeight: Dp = 48.dp
)

fun buildNeoPalette(darkMode: Boolean, accentHex: String, density: String): NeoPalette {
    val accentCol = try {
        Color(android.graphics.Color.parseColor(accentHex))
    } catch (_: Exception) {
        Color(0xFFFF6B1A)
    }
    val pad = when (density) {
        "compact" -> 10.dp
        "roomy" -> 18.dp
        else -> 14.dp
    }
    val rowH = when (density) {
        "compact" -> 42.dp
        "roomy" -> 56.dp
        else -> 48.dp
    }
    return if (darkMode) {
        NeoPalette(
            darkMode = true,
            bg = Color(0xFF171512),
            paper = Color(0xFF23201B),
            ink = Color(0xFFF7F0DC),
            muted = Color(0xFFC9BFA4),
            line = Color(0xFFF7F0DC),
            shadow = Color(0xFF000000),
            accent = accentCol,
            pad = pad,
            rowHeight = rowH
        )
    } else {
        NeoPalette(
            darkMode = false,
            bg = Color(0xFFFFF3D6),
            paper = Color(0xFFFFFAF0),
            ink = Color(0xFF111111),
            muted = Color(0xFF4A4234),
            line = Color(0xFF111111),
            shadow = Color(0xFF111111),
            accent = accentCol,
            pad = pad,
            rowHeight = rowH
        )
    }
}

fun Modifier.neoSurface(
    bg: Color,
    line: Color,
    shadow: Color,
    shadowOffset: Dp = 4.dp,
    borderWidth: Dp = 2.5.dp
): Modifier = this
    .padding(end = shadowOffset, bottom = shadowOffset)
    .drawBehind {
        val off = shadowOffset.toPx()
        drawRect(
            color = shadow,
            topLeft = Offset(off, off),
            size = size
        )
    }
    .background(bg)
    .border(borderWidth, line)

@Composable
fun NeoDotBackground(palette: NeoPalette, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(palette.bg)
        val step = 22.dp.toPx()
        val dotColor = palette.line.copy(alpha = if (palette.darkMode) 0.16f else 0.18f)
        val r = 1.dp.toPx()
        var y = 10f
        while (y < size.height) {
            var x = 10f
            while (x < size.width) {
                drawCircle(color = dotColor, radius = r, center = Offset(x, y))
                x += step
            }
            y += step
        }
    }
}

@Composable
fun NeoSectionHeader(
    title: String,
    bgColor: Color,
    textColor: Color,
    palette: NeoPalette,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .graphicsLayer { rotationZ = -1.2f }
            .neoSurface(bgColor, palette.line, palette.shadow, shadowOffset = 4.dp, borderWidth = 2.5.dp)
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Text(
            text = title,
            color = textColor,
            fontWeight = FontWeight.Black,
            fontSize = 20.sp
        )
    }
}

@Composable
fun NeoStripedBar(progress: Float, palette: NeoPalette, modifier: Modifier = Modifier) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(16.dp)
            .background(palette.paper)
            .border(2.5.dp, palette.line)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val fillW = size.width * clamped
            if (fillW > 0f) {
                drawRect(color = palette.accent, size = Size(fillW, size.height))
                val stripeStep = 12.dp.toPx()
                val stripeW = 3.dp.toPx()
                var x = -size.height
                while (x < fillW + size.height) {
                    val path = Path().apply {
                        moveTo(x.coerceIn(0f, fillW), size.height)
                        lineTo((x + size.height).coerceIn(0f, fillW), 0f)
                        lineTo((x + size.height + stripeW).coerceIn(0f, fillW), 0f)
                        lineTo((x + stripeW).coerceIn(0f, fillW), size.height)
                        close()
                    }
                    drawPath(path, color = Color(0xFF111111))
                    x += stripeStep
                }
            }
        }
    }
}

@Composable
fun NeoSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: NeoPalette
) {
    Box(
        modifier = Modifier
            .width(60.dp)
            .height(34.dp)
            .neoSurface(
                bg = if (checked) palette.green else palette.paper,
                line = palette.line,
                shadow = palette.shadow,
                shadowOffset = 3.dp,
                borderWidth = 2.5.dp
            )
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp)
    ) {
        Box(
            modifier = Modifier
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .size(22.dp)
                .background(if (checked) Color(0xFF111111) else palette.ink)
        )
    }
}
