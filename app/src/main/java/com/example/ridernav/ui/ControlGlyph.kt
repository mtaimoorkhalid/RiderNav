package com.example.ridernav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mapbox.maps.extension.style.style
import kotlin.math.cos
import kotlin.math.sin

enum class Control { LOCATION, OVERVIEW, MORE, SEARCH, SOUND, MUTED, MIC, CLEAR, SWAP, CLOCK, PIN, PLUS, MINUS, REPEAT, PASTE, CLOSED, STAR, PLACE }

@Composable
fun ControlGlyph(control: Control, color: Color, glyphSize: Dp = 22.dp) {
    Canvas(Modifier.size(glyphSize)) {
        val w = size.width
        val h = size.height
        val stroke = w / 10f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color,
            Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), stroke, StrokeCap.Round)
        when (control) {
            Control.LOCATION -> {
                drawCircle(color, w * .31f, style = Stroke(stroke))
                drawCircle(color, w * .11f)
                line(.5f, 0f, .5f, .16f); line(.5f, .84f, .5f, 1f)
                line(0f, .5f, .16f, .5f); line(.84f, .5f, 1f, .5f)
            }
            Control.SEARCH -> {
                drawCircle(color, w * .3f, Offset(w * .42f, h * .42f), style = Stroke(stroke))
                line(.65f, .65f, .95f, .95f)
            }
            Control.OVERVIEW -> {
                line(.2f, .2f, .2f, .5f); line(.2f, .5f, .8f, .5f); line(.8f, .5f, .8f, .8f)
                drawCircle(color, w * .13f, Offset(w * .2f, h * .15f), style = Stroke(stroke))
                drawCircle(color, w * .13f, Offset(w * .8f, h * .85f), style = Stroke(stroke))
            }
            Control.MIC -> {
                drawRoundRect(color, Offset(w * .34f, 0f), Size(w * .32f, h * .6f),
                    androidx.compose.ui.geometry.CornerRadius(w * .16f))
                drawArc(color, 0f, 180f, false, Offset(w * .18f, h * .22f), Size(w * .64f, h * .54f),
                    style = Stroke(stroke, cap = StrokeCap.Round))
                line(.5f, .76f, .5f, .96f)
            }
            Control.PLACE -> {
                // A small shop front: awning and door.
                drawRoundRect(color, Offset(w * .14f, h * .42f), Size(w * .72f, h * .5f),
                    androidx.compose.ui.geometry.CornerRadius(w * .06f), style = Stroke(stroke))
                line(.08f, .3f, .92f, .3f); line(.08f, .3f, .18f, .12f)
                line(.92f, .3f, .82f, .12f); line(.18f, .12f, .82f, .12f)
                line(.5f, .62f, .5f, .9f)
            }
            Control.STAR -> {
                val star = Path()
                for (i in 0 until 10) {
                    val radius = if (i % 2 == 0) .48f else .2f
                    val angle = Math.toRadians(-90.0 + i * 36.0)
                    val x = w * (.5f + radius * kotlin.math.cos(angle).toFloat())
                    val y = h * (.52f + radius * kotlin.math.sin(angle).toFloat())
                    if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                drawPath(star, color)
            }
            Control.CLOSED -> {
                drawCircle(color, w * .42f, style = Stroke(stroke))
                line(.27f, .5f, .73f, .5f)
            }
            Control.PASTE -> {
                drawRoundRect(color, Offset(w * .2f, h * .14f), Size(w * .6f, h * .8f),
                    androidx.compose.ui.geometry.CornerRadius(w * .08f), style = Stroke(stroke))
                line(.38f, .1f, .62f, .1f)
                line(.36f, .45f, .64f, .45f); line(.36f, .66f, .58f, .66f)
            }
            Control.PLUS -> {
                line(.15f, .5f, .85f, .5f); line(.5f, .15f, .5f, .85f)
            }
            Control.MINUS -> line(.15f, .5f, .85f, .5f)
            Control.REPEAT -> {
                drawArc(color, -60f, 290f, false, Offset(w * .12f, h * .12f), Size(w * .76f, h * .76f),
                    style = Stroke(stroke, cap = StrokeCap.Round))
                line(.69f, .17f, .72f, .4f); line(.69f, .17f, .93f, .12f)
            }
            Control.CLEAR -> {
                line(.15f, .15f, .85f, .85f); line(.85f, .15f, .15f, .85f)
            }
            Control.SWAP -> {
                line(.32f, .88f, .32f, .12f); line(.32f, .12f, .14f, .32f); line(.32f, .12f, .5f, .32f)
                line(.68f, .12f, .68f, .88f); line(.68f, .88f, .5f, .68f); line(.68f, .88f, .86f, .68f)
            }
            Control.CLOCK -> {
                drawCircle(color, w * .42f, style = Stroke(stroke))
                line(.5f, .5f, .5f, .26f); line(.5f, .5f, .68f, .6f)
            }
            Control.PIN -> {
                drawCircle(color, w * .27f, Offset(w * .5f, h * .38f), style = Stroke(stroke))
                line(.3f, .58f, .5f, .95f); line(.7f, .58f, .5f, .95f)
                drawCircle(color, w * .08f, Offset(w * .5f, h * .38f))
            }
            Control.MORE -> {
                for (i in 1..3) drawCircle(color, w * .075f, Offset(w * i / 4, h * .5f))
            }
            Control.SOUND, Control.MUTED -> {
                val p = Path().apply {
                    moveTo(w * .08f, h * .35f); lineTo(w * .28f, h * .35f)
                    lineTo(w * .52f, h * .12f); lineTo(w * .52f, h * .88f)
                    lineTo(w * .28f, h * .65f); lineTo(w * .08f, h * .65f); close()
                }
                drawPath(p, color)
                if (control == Control.MUTED) {
                    line(.69f, .33f, .96f, .67f); line(.96f, .33f, .69f, .67f)
                } else {
                    drawArc(color, -60f, 120f, false, Offset(w * .41f, h * .2f), Size(w * .4f, h * .6f),
                        style = Stroke(stroke, cap = StrokeCap.Round))
                    drawArc(color, -60f, 120f, false, Offset(w * .35f, h * .02f), Size(w * .65f, h * .96f),
                        style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
    }
}
