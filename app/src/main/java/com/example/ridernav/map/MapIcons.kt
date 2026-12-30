package com.example.ridernav.map

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.style

/** Small blue navigation arrow with a white outline, matching the route line colour. */
fun locationArrow(density: Float): Bitmap {
    val side = (26 * density).toInt()
    val s = side.toFloat()
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val arrow = android.graphics.Path().apply {
        moveTo(s * .5f, s * .1f)
        lineTo(s * .84f, s * .86f)
        lineTo(s * .5f, s * .68f)
        lineTo(s * .16f, s * .86f)
        close()
    }
    val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = s * .1f
        strokeJoin = Paint.Join.ROUND
        setShadowLayer(s * .05f, 0f, s * .02f, android.graphics.Color.argb(90, 0, 0, 0))
    }
    canvas.drawPath(arrow, outline)
    canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(22, 118, 234) })
    return bitmap
}

fun foodIcon(): Bitmap {
    val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = android.graphics.Color.rgb(219, 137, 43)
    canvas.drawCircle(16f, 16f, 15f, paint)
    paint.color = android.graphics.Color.WHITE
    paint.strokeWidth = 2f
    paint.strokeCap = Paint.Cap.ROUND
    canvas.drawLine(11f, 8f, 11f, 24f, paint)
    canvas.drawLine(7f, 8f, 7f, 14f, paint)
    canvas.drawLine(15f, 8f, 15f, 14f, paint)
    canvas.drawLine(7f, 14f, 15f, 14f, paint)
    canvas.drawLine(22f, 8f, 22f, 24f, paint)
    paint.strokeWidth = 4f
    canvas.drawLine(21f, 8f, 21f, 16f, paint)
    return bitmap
}

/** Zebra stripes seen from above, walked across top to bottom; no box around them. */
fun zebraIcon(night: Boolean): Bitmap {
    val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = if (night) android.graphics.Color.argb(230, 226, 232, 238)
        else android.graphics.Color.argb(200, 70, 80, 94)
    for (i in 0 until 5) {
        val top = 4f + i * 12.5f
        canvas.drawRoundRect(10f, top, 54f, top + 6f, 1.5f, 1.5f, paint)
    }
    return bitmap
}
