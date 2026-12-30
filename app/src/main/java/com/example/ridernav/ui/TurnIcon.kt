package com.example.ridernav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** A maneuver as Mapbox describes it: type, modifier and, for roundabouts, degrees travelled. */
data class TurnSign(
    val type: String? = null,
    val modifier: String? = null,
    val degrees: Double? = null,
    val leftHandTraffic: Boolean = false
) {
    val isArrival: Boolean get() = type == "arrive"
    val isRoundabout: Boolean get() = type in setOf("roundabout", "rotary", "exit roundabout", "exit rotary")
}

/** Draws a navigation-style turn arrow for [sign], sized to the modifier's box. */
@Composable
fun TurnIcon(sign: TurnSign, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.minDimension
        val stroke = w * 0.12f
        when {
            sign.isArrival -> drawFlag(color, w, stroke)
            sign.isRoundabout -> {
                val degrees = sign.degrees ?: roundaboutDegrees(sign.modifier)
                // Right-hand traffic circulates counter-clockwise; mirror for left-hand traffic.
                if (sign.leftHandTraffic) scale(-1f, 1f) { drawRoundabout(degrees, color, w, stroke) }
                else drawRoundabout(degrees, color, w, stroke)
            }
            sign.modifier == "uturn" -> {
                if (sign.leftHandTraffic) scale(-1f, 1f) { drawUturn(color, w, stroke) }
                else drawUturn(color, w, stroke)
            }
            else -> drawTurn(turnAngle(sign.modifier), color, w, stroke)
        }
    }
}

/** Clockwise angle from straight ahead. */
private fun turnAngle(modifier: String?): Float = when (modifier) {
    "sharp right" -> 135f
    "right" -> 90f
    "slight right" -> 45f
    "slight left" -> -45f
    "left" -> -90f
    "sharp left" -> -135f
    else -> 0f
}

/** Degrees travelled around a roundabout when Mapbox gives only a modifier. */
private fun roundaboutDegrees(modifier: String?): Double = when (modifier) {
    "sharp right" -> 45.0
    "right" -> 90.0
    "slight right" -> 135.0
    "slight left" -> 225.0
    "left" -> 270.0
    "sharp left" -> 315.0
    "uturn" -> 340.0
    else -> 180.0
}

private fun DrawScope.drawTurn(angle: Float, color: Color, w: Float, stroke: Float) {
    val rad = Math.toRadians(angle.toDouble())
    val dx = sin(rad).toFloat()
    val dy = -cos(rad).toFloat()
    val turn = abs(angle)
    // Shift the stem away from the turn so the arm and head stay inside the box.
    val (shift, pivotY, length) = when {
        turn < 1f -> Triple(0f, 0.55f, 0.43f)
        turn <= 45f -> Triple(0.15f, 0.6f, 0.45f)
        turn <= 90f -> Triple(0.2f, 0.4f, 0.55f)
        else -> Triple(0.2f, 0.3f, 0.45f)
    }
    val pivot = Offset((0.5f - dx * shift) * w, pivotY * w)
    val corner = 0.12f * w
    val head = 0.2f * w
    val tip = pivot + Offset(dx, dy) * (length * w)
    val path = Path().apply {
        moveTo(pivot.x, 0.95f * w)
        lineTo(pivot.x, pivot.y + corner)
        quadraticTo(pivot.x, pivot.y, pivot.x + dx * corner, pivot.y + dy * corner)
        val base = tip - Offset(dx, dy) * (head * 0.9f)
        lineTo(base.x, base.y)
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawHead(tip, Offset(dx, dy), head, color)
}

private fun DrawScope.drawUturn(color: Color, w: Float, stroke: Float) {
    val head = 0.2f * w
    val path = Path().apply {
        moveTo(0.68f * w, 0.95f * w)
        lineTo(0.68f * w, 0.32f * w)
        cubicTo(0.68f * w, 0.06f * w, 0.32f * w, 0.06f * w, 0.32f * w, 0.32f * w)
        lineTo(0.32f * w, 0.62f * w)
    }
    drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawHead(Offset(0.32f * w, 0.62f * w + head), Offset(0f, 1f), head, color)
}

private fun DrawScope.drawRoundabout(degrees: Double, color: Color, w: Float, stroke: Float) {
    val radius = 0.17f * w
    val center = Offset(0.5f * w, 0.45f * w)
    drawCircle(color.copy(alpha = 0.3f), radius, center, style = Stroke(stroke * 0.7f))
    drawLine(color, Offset(center.x, 0.98f * w), Offset(center.x, center.y + radius), stroke, StrokeCap.Round)
    val sweep = degrees.toFloat().coerceIn(10f, 350f)
    drawArc(color, 90f, -sweep, false, center - Offset(radius, radius), Size(radius * 2, radius * 2),
        style = Stroke(stroke, cap = StrokeCap.Round))
    val exit = Math.toRadians((90f - sweep).toDouble())
    val dir = Offset(cos(exit).toFloat(), sin(exit).toFloat())
    val start = center + dir * radius
    val head = 0.17f * w
    val tip = start + dir * (0.27f * w)
    drawLine(color, start, tip - dir * (head * 0.9f), stroke, StrokeCap.Round)
    drawHead(tip, dir, head, color)
}

private fun DrawScope.drawFlag(color: Color, w: Float, stroke: Float) {
    drawLine(color, Offset(0.3f * w, 0.95f * w), Offset(0.3f * w, 0.08f * w), stroke, StrokeCap.Round)
    val flag = Path().apply {
        moveTo(0.3f * w, 0.08f * w)
        lineTo(0.85f * w, 0.25f * w)
        lineTo(0.3f * w, 0.44f * w)
        close()
    }
    drawPath(flag, color)
}

private fun DrawScope.drawHead(tip: Offset, dir: Offset, length: Float, color: Color) {
    val base = tip - dir * length
    val side = Offset(-dir.y, dir.x) * (length * 0.85f)
    val head = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(base.x + side.x, base.y + side.y)
        lineTo(base.x - side.x, base.y - side.y)
        close()
    }
    drawPath(head, color)
}
