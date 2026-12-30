package com.example.ridernav.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.MapTheme
import com.example.ridernav.RiderViewModel
import com.example.ridernav.map.RiderMap
import com.example.ridernav.navigation.routeSummary
import com.mapbox.maps.extension.style.style
import com.mapbox.maps.plugin.locationcomponent.location

@Composable
fun MapControlsSheet(model: RiderViewModel, map: RiderMap, actions: RiderActions,
                     openPlace: (PlaceDialog) -> Unit, close: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Map", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = close) { Text("Close", color = Blue) }
        }
        // Current turn, or where the route goes
        if (model.active || model.destination != null) {
            Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()
                .pointerInput(model.destination) {
                    detectTapGestures(onLongPress = { model.destination?.let { actions.copyAddress(it) } })
                }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (model.active) TurnIcon(model.guidance.sign, Ink, Modifier.size(30.dp))
                    else ControlGlyph(Control.PIN, EndRed, 24.dp)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(if (model.active) model.guidance.instruction else "Destination",
                            fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        model.destination?.let { Text(it.fullAddress, fontSize = 13.sp, color = Muted,
                            maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    model.destination?.let { shown ->
                        Column(horizontalAlignment = Alignment.End) {
                            if (model.isSaved(shown)) ControlGlyph(Control.STAR, Amber, 20.dp)
                            else TextButton(onClick = { openPlace(PlaceDialog.SaveAddress(shown)) }) {
                                Text("Save", color = Blue)
                            }
                        }
                    }
                }
            }
        }
        // Zoom
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ControlTile("Zoom out", null, Control.MINUS, Modifier.weight(1f)) { map.zoom(-1.0) }
            ControlTile("Zoom in", null, Control.PLUS, Modifier.weight(1f)) { map.zoom(1.0) }
        }
        if (model.active && model.following) Text(
            "Zoom is remembered for your next rides.", fontSize = 12.sp, color = Muted)
        Text("Follow me again after moving", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = Muted, modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 50, 100, 200).forEach { meters ->
                ControlTile(if (meters == 0) "Off" else "$meters m", null, null, Modifier.weight(1f),
                    selected = model.autoFollowMeters == meters) { model.chooseAutoFollow(meters) }
            }
        }
        Text("After you move the map, it snaps back to you once you have ridden this far " +
            "without touching it.", fontSize = 12.sp, color = Muted)
        Text("Map style", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted,
            modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MapTheme.entries.forEach { theme ->
                ControlTile(when (theme) {
                    MapTheme.AUTO -> "Auto"
                    MapTheme.DAY -> "Day"
                    MapTheme.NIGHT -> "Night"
                }, if (theme == MapTheme.AUTO) "Sunset" else null, null, Modifier.weight(1f),
                    selected = model.mapTheme == theme) { model.chooseMapTheme(theme) }
            }
        }
        Text("Riding", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted,
            modifier = Modifier.padding(top = 4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ControlTile("Vibrate at turns", if (model.vibrateTurns) "On" else "Off", null, Modifier.weight(1f),
                selected = model.vibrateTurns, onClick = model::toggleVibrateTurns)
            ControlTile("Avoid gravel", if (model.avoidGravel) "On \u00b7 winter" else "Off", null,
                Modifier.weight(1f), selected = model.avoidGravel, onClick = model::toggleAvoidGravel)
        }
        OfflineMapCard(model)
        RideDataCard(model)
        // Voice, location and overview have their own buttons on the map, so they are not repeated here.
        if (model.active) ControlTile("Repeat turn",
            if (model.voiceEnabled) "Say the next instruction again" else "Turn voice on to use this",
            Control.REPEAT, Modifier.fillMaxWidth(), enabled = model.voiceEnabled) {
            model.repeatInstruction(); close()
        }
        if (model.active) ControlTile("Path closed ahead",
            if (model.avoiding) "Finding a way around…" else "Avoid the next stretch and reroute",
            Control.CLOSED, Modifier.fillMaxWidth(), enabled = !model.avoiding) {
            model.reportPathClosed(); close()
        }
        if (model.active && !model.practicing) ControlTile("Practice this route instead",
            "Simulated GPS, to test at home", null, Modifier.fillMaxWidth()) { model.practiceInstead(); close() }
        if (model.active && model.routes.size > 1) {
            Text("Other routes", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
            model.routes.forEachIndexed { index, route ->
                if (index != model.selectedIndex) ControlTile("Route ${index + 1}", routeSummary(route),
                    Control.OVERVIEW, Modifier.fillMaxWidth()) { model.switchRoute(index); close() }
            }
        }
        if (model.closedList.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Closed paths", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = Muted)
                if (model.closedList.size > 1) TextButton(onClick = model::clearClosedPaths) {
                    Text("All open", color = Blue)
                }
            }
            model.closedList.sortedByDescending { it.createdAt }.forEach { closure ->
                Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ControlGlyph(Control.CLOSED, EndRed, 20.dp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(closure.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Marked ${timeAgo(closure.createdAt)} \u00b7 avoided until midnight",
                                fontSize = 12.sp, color = Muted)
                        }
                        TextButton(onClick = { model.reopenClosure(closure.id) }) { Text("It's open", color = Blue) }
                    }
                }
            }
            Text("Riding through a closed path marks it open automatically. Tap a red dashed path on the map to reopen it.",
                fontSize = 12.sp, color = Muted)
        }
        if (model.practicing) {
            Text("Practice speed", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1.0, 2.0, 4.0).forEach { speed ->
                    ControlTile("${speed.toInt()}×", if (speed == 1.0) "Real speed" else null, null,
                        Modifier.weight(1f), selected = model.practiceSpeed == speed) {
                        model.choosePracticeSpeed(speed)
                    }
                }
            }
        }
        if (model.active) {
            Button(onClick = { model.stop(); close() }, modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5A50), contentColor = Color.White)) {
                Text(if (model.practicing) "End practice ride" else "Stop navigation", fontWeight = FontWeight.Bold)
            }
        } else if (model.destination != null) {
            OutlinedButton(onClick = { model.clearRoute(); close() }, modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp)) {
                Text("Close trip", color = EndRed, fontWeight = FontWeight.SemiBold)
            }
        }
        // Only show voice problems, such as a missing English voice.
        if (model.voiceStatus !in setOf("Voice ready", "Preparing voice…"))
            Text(model.voiceStatus, fontSize = 12.sp, color = Muted)
    }
}
