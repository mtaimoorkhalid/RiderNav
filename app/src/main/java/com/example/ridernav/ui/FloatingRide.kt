package com.example.ridernav.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.RiderViewModel
import com.example.ridernav.navigation.formatDistance
import com.example.ridernav.map.RiderMap
import com.mapbox.maps.plugin.compass.compass

/** The small window over other apps: next turn on top, address and distance left below. */
@Composable
fun BoxScope.FloatingRide(model: RiderViewModel, map: RiderMap, onTopHeight: (Int) -> Unit, onBottomHeight: (Int) -> Unit) {
    // Floating window: the map, a compact next-turn strip, and where the ride is going.
    if (!model.active) LaunchedEffect(Unit) { onBottomHeight(0) }
    DisposableEffect(Unit) {
        map.view.compass.updateSettings { enabled = false }
        onDispose { map.view.compass.updateSettings { enabled = true } }
    }
    if (model.active) Surface(Modifier.fillMaxWidth().align(Alignment.TopStart)
        .onSizeChanged { onTopHeight(it.height) },
        color = Color.White, contentColor = Ink, shadowElevation = 2.dp) {
        val guidance = model.guidance
        // One line, so the small window keeps as much map as possible.
        Row(Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            TurnIcon(guidance.sign, Ink, Modifier.size(18.dp))
            if (guidance.turnDistance.isNotBlank()) Text(guidance.turnDistance,
                Modifier.padding(start = 5.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                lineHeight = 15.sp, maxLines = 1, softWrap = false)
            Text(guidance.road.ifBlank { guidance.instruction }, Modifier.padding(start = 5.dp),
                fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    // Address and distance left; a long address is cut, the distance never is.
    if (model.active) Surface(Modifier.fillMaxWidth().align(Alignment.BottomStart)
        .onSizeChanged { onBottomHeight(it.height) },
        color = Ink, contentColor = Color.White) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(model.destination?.streetAddress.orEmpty(), Modifier.weight(1f, fill = false),
                fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            model.remainingMeters?.let { meters ->
                Text(" · " + formatDistance(meters), fontSize = 12.sp, lineHeight = 14.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }
}
