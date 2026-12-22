package com.example.ui.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.HudCleanDateFontFamily

/**
 * Exact reference-image Time & Date HUD Widget:
 * - Huge wide-spaced Anurati minimalist geometric stencil uppercase weekday ("T U E S D A Y")
 *   drawn as crisp matte-white vector glyphs so every weekday matches the exact broken-stroke aesthetic.
 * - Clean light geometric date directly beneath ("26 NOVEMBER,  2024.")
 * - Clean hyphenated 12h/24h time directly beneath ("- 02:08 PM -").
 */
@Composable
fun AnuratiHudClock(
    weekdayText: String,
    fullDateText: String,
    timeText: String,
    isLandscape: Boolean,
    modifier: Modifier = Modifier
) {
    val cleanWeekday = weekdayText.trim().uppercase().ifBlank { "FRIDAY" }
    val glyphHeight = if (isLandscape) 42.dp else 30.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxWidth()
            .testTag("desktop_hero_clock")
    ) {
        AnuratiStencilWord(
            word = cleanWeekday,
            glyphHeight = glyphHeight,
            color = Color(0xFFF6F8FA),
            modifier = Modifier
                .fillMaxWidth(if (isLandscape) 0.68f else 0.88f)
                .height(glyphHeight)
        )

        Spacer(Modifier.height(if (isLandscape) 16.dp else 11.dp))

        Text(
            text = fullDateText,
            style = TextStyle(
                fontFamily = HudCleanDateFontFamily,
                fontSize = if (isLandscape) 18.sp else 14.sp,
                fontWeight = FontWeight.Normal,
                color = Color(0xFFDDE5EE),
                letterSpacing = if (isLandscape) 2.0.sp else 1.4.sp
            ),
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("desktop_kernel_subtitle")
        )

        Spacer(Modifier.height(if (isLandscape) 14.dp else 9.dp))

        Text(
            text = timeText,
            style = TextStyle(
                fontFamily = HudCleanDateFontFamily,
                fontSize = if (isLandscape) 19.sp else 15.sp,
                fontWeight = FontWeight.Normal,
                color = Color(0xFFD5DFE9),
                letterSpacing = if (isLandscape) 1.6.sp else 1.2.sp
            ),
            maxLines = 1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AnuratiStencilWord(
    word: String,
    glyphHeight: Dp,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val letters = word.filter { it in 'A'..'Z' }
        if (letters.isEmpty()) return@Canvas

        val h = size.height
        val count = letters.length
        // Tight, balanced horizontal tracking for the Anurati stencil weekday display
        val maxGlyphW = h * 0.78f
        val idealSpacing = h * 0.14f
        val totalIdealW = count * maxGlyphW + (count - 1) * idealSpacing
        val scale = if (totalIdealW > size.width && totalIdealW > 0f) size.width / totalIdealW else 1f

        val gw = maxGlyphW * scale
        val gh = h * scale
        val gap = idealSpacing * scale
        val totalW = count * gw + (count - 1) * gap
        val startX = (size.width - totalW) / 2f
        val startY = (size.height - gh) / 2f
        val strokeW = (gh * 0.155f).coerceAtLeast(2.2f)

        letters.forEachIndexed { idx, ch ->
            val ox = startX + idx * (gw + gap)
            drawAnuratiGlyph(
                ch = ch,
                ox = ox,
                oy = startY,
                w = gw,
                h = gh,
                strokeW = strokeW,
                color = color
            )
        }
    }
}

private fun DrawScope.drawAnuratiGlyph(
    ch: Char,
    ox: Float,
    oy: Float,
    w: Float,
    h: Float,
    strokeW: Float,
    color: Color
) {
    val stroke = Stroke(width = strokeW, cap = StrokeCap.Butt, join = StrokeJoin.Miter)
    val pad = strokeW * 0.5f
    val x0 = ox + pad
    val x1 = ox + w - pad
    val y0 = oy + pad
    val y1 = oy + h - pad
    val xm = ox + w * 0.5f
    val ym = oy + h * 0.5f

    when (ch) {
        // Exact Anurati 'T': left vertical stem + short top bar going right (┌)
        'T' -> {
            val p = Path().apply {
                moveTo(ox + w * 0.24f, y1)
                lineTo(ox + w * 0.24f, y0)
                lineTo(ox + w * 0.78f, y0)
            }
            drawPath(p, color = color, style = stroke)
        }

        // Exact Anurati 'U': full left vertical stem curving smoothly around bottom & stopping mid-right
        'U' -> {
            val leftX = ox + w * 0.16f
            val rightX = ox + w * 0.84f
            val arcRadius = (rightX - leftX) * 0.5f
            val arcTopY = y1 - arcRadius * 2f
            val p = Path().apply {
                moveTo(leftX, y0)
                lineTo(leftX, y1 - arcRadius)
                arcTo(
                    rect = Rect(leftX, arcTopY, rightX, y1),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = -180f,
                    forceMoveTo = false
                )
            }
            drawPath(p, color = color, style = stroke)
        }

        // Exact Anurati 'E': three crisp parallel horizontal bars (≡), no vertical spine
        'E' -> {
            val lx = ox + w * 0.14f
            val rx = ox + w * 0.86f
            drawLine(color, Offset(lx, y0), Offset(rx, y0), strokeWidth = strokeW)
            drawLine(color, Offset(lx, ym), Offset(rx, ym), strokeWidth = strokeW)
            drawLine(color, Offset(lx, y1), Offset(rx, y1), strokeWidth = strokeW)
        }

        // Exact Anurati 'S': clean upper-left C-hook joining lower-right curved tail
        'S' -> {
            val topR = (y1 - y0) * 0.25f
            val leftArcX = ox + w * 0.22f
            val rightArcX = ox + w * 0.78f
            val p = Path().apply {
                // Upper curve from top-center-right curving left down to mid-left
                moveTo(ox + w * 0.66f, y0)
                lineTo(leftArcX + topR, y0)
                arcTo(
                    rect = Rect(leftArcX, y0, leftArcX + topR * 2f, ym),
                    startAngleDegrees = -90f,
                    sweepAngleDegrees = -180f,
                    forceMoveTo = false
                )
                // Horizontal center bridge to right arc
                lineTo(rightArcX - topR, ym)
                arcTo(
                    rect = Rect(rightArcX - topR * 2f, ym, rightArcX, y1),
                    startAngleDegrees = -90f,
                    sweepAngleDegrees = 180f,
                    forceMoveTo = false
                )
            }
            drawPath(p, color = color, style = stroke)
        }

        // Exact Anurati 'D': open-left D arc (no left vertical bar)
        'D' -> {
            val lx = ox + w * 0.18f
            val rx = ox + w * 0.86f
            val r = (y1 - y0) * 0.5f
            val p = Path().apply {
                moveTo(lx, y0)
                lineTo(rx - r, y0)
                arcTo(
                    rect = Rect(rx - r * 2f, y0, rx, y1),
                    startAngleDegrees = -90f,
                    sweepAngleDegrees = 180f,
                    forceMoveTo = false
                )
                lineTo(lx, y1)
            }
            drawPath(p, color = color, style = stroke)
        }

        // Exact Anurati 'A': inverted V chevron with crisp stencil cut in lower-right leg, no crossbar
        'A' -> {
            val p1 = Path().apply {
                moveTo(ox + w * 0.10f, y1)
                lineTo(xm, y0 + strokeW * 0.35f)
                lineTo(ox + w * 0.72f, oy + h * 0.62f)
            }
            drawPath(p1, color = color, style = stroke)
            // Lower-right detached foot segment
            drawLine(
                color = color,
                start = Offset(ox + w * 0.80f, oy + h * 0.78f),
                end = Offset(ox + w * 0.90f, y1),
                strokeWidth = strokeW
            )
        }

        // Exact Anurati 'Y': full sleek diagonal from top-right to bottom-left + short top-left stub
        'Y' -> {
            drawLine(
                color = color,
                start = Offset(ox + w * 0.86f, y0),
                end = Offset(ox + w * 0.24f, y1),
                strokeWidth = strokeW
            )
            drawLine(
                color = color,
                start = Offset(ox + w * 0.14f, y0),
                end = Offset(ox + w * 0.42f, oy + h * 0.44f),
                strokeWidth = strokeW
            )
        }

        // Anurati 'F': left stem + top bar + detached short mid bar
        'F' -> {
            val lx = ox + w * 0.22f
            val p = Path().apply {
                moveTo(lx, y1)
                lineTo(lx, y0)
                lineTo(ox + w * 0.82f, y0)
            }
            drawPath(p, color = color, style = stroke)
            drawLine(color, Offset(ox + w * 0.42f, ym), Offset(ox + w * 0.76f, ym), strokeWidth = strokeW)
        }

        // Anurati 'R': open-left top bowl + detached diagonal leg
        'R' -> {
            val lx = ox + w * 0.20f
            val rx = ox + w * 0.82f
            val bowlH = (y1 - y0) * 0.54f
            val r = bowlH * 0.5f
            val p = Path().apply {
                moveTo(lx, y0)
                lineTo(rx - r, y0)
                arcTo(
                    rect = Rect(rx - r * 2f, y0, rx, y0 + bowlH),
                    startAngleDegrees = -90f,
                    sweepAngleDegrees = 180f,
                    forceMoveTo = false
                )
                lineTo(lx + w * 0.10f, y0 + bowlH)
            }
            drawPath(p, color = color, style = stroke)
            drawLine(
                color = color,
                start = Offset(ox + w * 0.56f, oy + h * 0.62f),
                end = Offset(ox + w * 0.84f, y1),
                strokeWidth = strokeW
            )
        }

        // Anurati 'I': clean vertical pillar
        'I' -> {
            drawLine(color, Offset(xm, y0), Offset(xm, y1), strokeWidth = strokeW)
        }

        // Anurati 'M': geometric V with left full leg and stenciled right leg
        'M' -> {
            val p = Path().apply {
                moveTo(x0, y1)
                lineTo(x0, y0)
                lineTo(xm, oy + h * 0.56f)
                lineTo(x1, y0)
            }
            drawPath(p, color = color, style = stroke)
            drawLine(color, Offset(x1, oy + h * 0.34f), Offset(x1, y1), strokeWidth = strokeW)
        }

        // Anurati 'O': open-top-left geometric circle
        'O' -> {
            val d = minOf(x1 - x0, y1 - y0)
            val left = ox + (w - d) / 2f
            val top = oy + (h - d) / 2f
            drawArc(
                color = color,
                startAngle = -55f,
                sweepAngle = 295f,
                useCenter = false,
                topLeft = Offset(left, top),
                size = Size(d, d),
                style = stroke
            )
        }

        // Anurati 'N': left stem + diagonal + detached top-right stem
        'N' -> {
            val lx = ox + w * 0.18f
            val rx = ox + w * 0.82f
            val p = Path().apply {
                moveTo(lx, y1)
                lineTo(lx, y0)
                lineTo(rx, y1)
            }
            drawPath(p, color = color, style = stroke)
            drawLine(color, Offset(rx, y0), Offset(rx, oy + h * 0.64f), strokeWidth = strokeW)
        }

        // Anurati 'W': clean open double-V
        'W' -> {
            val p1 = Path().apply {
                moveTo(x0, y0)
                lineTo(ox + w * 0.28f, y1)
                lineTo(xm, oy + h * 0.42f)
            }
            val p2 = Path().apply {
                moveTo(ox + w * 0.56f, oy + h * 0.56f)
                lineTo(ox + w * 0.72f, y1)
                lineTo(x1, y0)
            }
            drawPath(p1, color = color, style = stroke)
            drawPath(p2, color = color, style = stroke)
        }

        // Anurati 'H': twin vertical pillars with floating center bar
        'H' -> {
            val lx = ox + w * 0.18f
            val rx = ox + w * 0.82f
            drawLine(color, Offset(lx, y0), Offset(lx, y1), strokeWidth = strokeW)
            drawLine(color, Offset(rx, y0), Offset(rx, y1), strokeWidth = strokeW)
            drawLine(color, Offset(ox + w * 0.36f, ym), Offset(ox + w * 0.64f, ym), strokeWidth = strokeW)
        }

        else -> {
            drawLine(color, Offset(x0, ym), Offset(x1, ym), strokeWidth = strokeW)
        }
    }
}
