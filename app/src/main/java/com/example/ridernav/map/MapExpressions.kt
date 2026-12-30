package com.example.ridernav.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.mapbox.maps.extension.style.expressions.generated.Expression

/** Route line width by zoom: at 10, 14, 17 and 20. */
fun lineWidth(z10: Double, z14: Double, z17: Double, z20: Double): Expression = Expression.interpolate {
    exponential { literal(1.5) }
    zoom()
    stop { literal(10.0); literal(z10) }
    stop { literal(14.0); literal(z14) }
    stop { literal(17.0); literal(z17) }
    stop { literal(20.0); literal(z20) }
}

/** Zoom-based size curve for the maneuver arrow, the same shape the Mapbox SDK uses. */
fun arrowScale(atZoom10: Double, atZoom22: Double): Expression = Expression.interpolate {
    exponential { literal(1.5) }
    zoom()
    stop { literal(10.0); literal(atZoom10) }
    stop { literal(22.0); literal(atZoom22) }
}
