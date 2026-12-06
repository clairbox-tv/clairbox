package tv.clairbox.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import tv.clairbox.android.RowStatus
import tv.clairbox.android.ui.theme.ClairboxPalette
import tv.clairbox.android.ui.theme.ClairboxTheme

/**
 * The state of one line of progress, drawn: an empty ring (to do), a spinner (running), a green check (done), a grey
 * dash (nothing to do), a red cross (failed), an amber "!" (waiting for the user) or an amber return (put back).
 * [description] is read by TalkBack; null when the text next to it already says it.
 */
@Composable
fun StatusGlyph(status: RowStatus, description: String?, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    val described = if (description != null) Modifier.semantics { contentDescription = description } else Modifier
    Box(modifier = modifier.size(size).then(described), contentAlignment = Alignment.Center) {
        if (status == RowStatus.RUNNING) {
            CircularProgressIndicator(strokeWidth = 3.dp, modifier = Modifier.size(size - 4.dp))
        } else {
            StatusCanvas(status, size)
        }
    }
}

@Composable
private fun StatusCanvas(status: RowStatus, size: Dp) {
    val colors = ClairboxTheme.colors
    val scheme = MaterialTheme.colorScheme
    Canvas(modifier = Modifier.size(size)) {
        val stroke = this.size.minDimension * 0.1f
        when (status) {
            RowStatus.WAITING -> drawCircle(colors.border, radius = this.size.minDimension / 2 - stroke, style = Stroke(stroke))
            RowStatus.APPLIED -> {
                drawCircle(colors.success)
                drawCheck(if (colors.isDark) scheme.background else Color.White, stroke * 1.4f)
            }
            RowStatus.SKIPPED -> {
                drawCircle(scheme.surfaceVariant)
                drawDash(colors.mutedText, stroke * 1.4f)
            }
            RowStatus.FAILED -> {
                drawCircle(colors.danger)
                drawCross(if (colors.isDark) scheme.background else Color.White, stroke * 1.4f)
            }
            RowStatus.NEEDS_YOU -> {
                drawCircle(colors.warning)
                drawExclamation(if (colors.isDark) scheme.background else Color.White, stroke * 1.4f)
            }
            RowStatus.UNDONE -> {
                drawCircle(colors.warning)
                drawReturn(if (colors.isDark) scheme.background else Color.White, stroke * 1.3f)
            }
            RowStatus.RUNNING -> Unit
        }
    }
}

/** A big success or warning mark for result screens (decorative: the text next to it says the same). */
@Composable
fun ResultMark(success: Boolean, modifier: Modifier = Modifier, size: Dp = 88.dp) {
    val colors = ClairboxTheme.colors
    Canvas(modifier = modifier.size(size)) {
        val stroke = this.size.minDimension * 0.07f
        if (success) {
            drawCircle(colors.successContainer)
            drawCircle(colors.success, radius = this.size.minDimension * 0.34f)
            drawCheck(if (colors.isDark) ClairboxPalette.screen else Color.White, stroke, scale = 0.68f)
        } else {
            drawCircle(colors.warningContainer)
            drawCircle(colors.warning, radius = this.size.minDimension * 0.34f)
            drawExclamation(if (colors.isDark) ClairboxPalette.screen else Color.White, stroke, scale = 0.68f)
        }
    }
}

private fun DrawScope.glyphStroke(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private fun DrawScope.drawCheck(color: Color, width: Float, scale: Float = 1f) {
    val w = size.width
    val h = size.height
    val path = Path().apply {
        moveTo(w * (0.5f - 0.22f * scale), h * (0.5f + 0.01f * scale))
        lineTo(w * (0.5f - 0.06f * scale), h * (0.5f + 0.16f * scale))
        lineTo(w * (0.5f + 0.23f * scale), h * (0.5f - 0.15f * scale))
    }
    drawPath(path, color, style = glyphStroke(width))
}

private fun DrawScope.drawCross(color: Color, width: Float) {
    val d = size.minDimension * 0.16f
    val c = center
    drawLine(color, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), strokeWidth = width, cap = StrokeCap.Round)
    drawLine(color, Offset(c.x + d, c.y - d), Offset(c.x - d, c.y + d), strokeWidth = width, cap = StrokeCap.Round)
}

private fun DrawScope.drawDash(color: Color, width: Float) {
    val d = size.minDimension * 0.18f
    drawLine(color, Offset(center.x - d, center.y), Offset(center.x + d, center.y), strokeWidth = width, cap = StrokeCap.Round)
}

private fun DrawScope.drawExclamation(color: Color, width: Float, scale: Float = 1f) {
    val h = size.minDimension
    drawLine(
        color,
        Offset(center.x, center.y - h * 0.2f * scale),
        Offset(center.x, center.y + h * 0.04f * scale),
        strokeWidth = width,
        cap = StrokeCap.Round,
    )
    drawCircle(color, radius = width * 0.62f, center = Offset(center.x, center.y + h * 0.19f * scale))
}

private fun DrawScope.drawReturn(color: Color, width: Float) {
    val r = size.minDimension * 0.17f
    drawArc(
        color = color,
        startAngle = -90f,
        sweepAngle = 270f,
        useCenter = false,
        topLeft = Offset(center.x - r, center.y - r),
        size = Size(r * 2, r * 2),
        style = glyphStroke(width),
    )
    val tip = Offset(center.x, center.y - r)
    drawLine(color, tip, Offset(tip.x - r * 0.55f, tip.y - r * 0.45f), strokeWidth = width, cap = StrokeCap.Round)
    drawLine(color, tip, Offset(tip.x - r * 0.55f, tip.y + r * 0.45f), strokeWidth = width, cap = StrokeCap.Round)
}

/**
 * The welcome and guide illustration: a TV with the Clairbox spark on its screen, a phone, and Wi-Fi waves between
 * them ("phone and box on the same Wi-Fi"). Drawn in the brand colours, decorative for TalkBack.
 */
@Composable
fun TvAndPhoneIllustration(modifier: Modifier = Modifier) {
    val colors = ClairboxTheme.colors
    val frame = if (colors.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else ClairboxPalette.screen
    val wave = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val unit = minOf(w / 10f, h / 6f)
        val originX = (w - unit * 10f) / 2f
        val originY = (h - unit * 6f) / 2f

        // TV: frame, dark screen, stand.
        val tvLeft = originX
        val tvTop = originY + unit * 0.4f
        drawRoundRect(frame, Offset(tvLeft, tvTop), Size(unit * 6.2f, unit * 4.2f), CornerRadius(unit * 0.5f))
        drawRoundRect(
            ClairboxPalette.screen,
            Offset(tvLeft + unit * 0.25f, tvTop + unit * 0.25f),
            Size(unit * 5.7f, unit * 3.7f),
            CornerRadius(unit * 0.32f),
        )
        drawRoundRect(frame, Offset(tvLeft + unit * 2.3f, tvTop + unit * 4.45f), Size(unit * 1.6f, unit * 0.32f), CornerRadius(unit * 0.16f))
        drawSpark(Offset(tvLeft + unit * 2.9f, tvTop + unit * 2.1f), unit * 1.1f, Color.White)
        drawSpark(Offset(tvLeft + unit * 4.4f, tvTop + unit * 1.0f), unit * 0.45f, ClairboxPalette.spark)

        // Phone.
        val phoneLeft = originX + unit * 8.0f
        val phoneTop = originY + unit * 1.6f
        drawRoundRect(frame, Offset(phoneLeft, phoneTop), Size(unit * 2.0f, unit * 3.6f), CornerRadius(unit * 0.35f))
        drawRoundRect(
            ClairboxPalette.brand,
            Offset(phoneLeft + unit * 0.17f, phoneTop + unit * 0.3f),
            Size(unit * 1.66f, unit * 2.9f),
            CornerRadius(unit * 0.2f),
        )

        // Wi-Fi waves between them.
        val waveCenter = Offset(originX + unit * 7.15f, originY + unit * 1.75f)
        for (index in 0..2) {
            val radius = unit * (0.35f + index * 0.42f)
            drawArc(
                color = wave.copy(alpha = 1f - index * 0.25f),
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(waveCenter.x - radius, waveCenter.y - radius),
                size = Size(radius * 2, radius * 2),
                style = Stroke(width = unit * 0.16f, cap = StrokeCap.Round),
            )
        }
        drawCircle(wave, radius = unit * 0.13f, center = waveCenter)
    }
}

/** The four-pointed spark of the logo, centred on [center], [radius] from tip to centre. */
internal fun DrawScope.drawSpark(center: Offset, radius: Float, color: Color) {
    val r = radius
    val q = radius * 0.14f
    val path = Path().apply {
        moveTo(center.x, center.y - r)
        quadraticTo(center.x + q, center.y - q, center.x + r, center.y)
        quadraticTo(center.x + q, center.y + q, center.x, center.y + r)
        quadraticTo(center.x - q, center.y + q, center.x - r, center.y)
        quadraticTo(center.x - q, center.y - q, center.x, center.y - r)
        close()
    }
    drawPath(path, color)
}

/** A small TV for list rows (decorative). */
@Composable
fun TvGlyph(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val primary = MaterialTheme.colorScheme.primary
    val container = MaterialTheme.colorScheme.primaryContainer
    Canvas(modifier = modifier.size(size)) {
        drawRoundRect(container, cornerRadius = CornerRadius(this.size.minDimension * 0.28f))
        val u = this.size.minDimension / 10f
        drawRoundRect(primary, Offset(u * 2f, u * 2.6f), Size(u * 6f, u * 4f), CornerRadius(u * 0.8f), style = Stroke(u * 0.9f))
        drawLine(primary, Offset(u * 4f, u * 7.7f), Offset(u * 6f, u * 7.7f), strokeWidth = u * 0.9f, cap = StrokeCap.Round)
    }
}
