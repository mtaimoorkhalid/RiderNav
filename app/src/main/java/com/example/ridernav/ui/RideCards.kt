package com.example.ridernav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.RiderViewModel
import com.example.ridernav.navigation.routeSummary

/** The next turn, and the one after it. Tap to hear it again. */
@Composable
fun TurnBanner(model: RiderViewModel, modifier: Modifier) {
    Surface(onClick = model::repeatInstruction,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp), color = Color.White,
        contentColor = Ink, shadowElevation = 4.dp) {
        val guidance = model.guidance
        Column {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.padding(end = 12.dp).widthIn(min = 54.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    TurnIcon(guidance.sign, Ink, Modifier.size(40.dp))
                    if (guidance.turnDistance.isNotBlank()) Text(guidance.turnDistance,
                        fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 2.dp))
                }
                Text(guidance.road.ifBlank { guidance.instruction }, Modifier.weight(1f),
                    fontSize = 21.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            guidance.thenSign?.let { then ->
                Row(Modifier.fillMaxWidth().background(Color(0xFFEDF0F3))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Then", fontSize = 12.sp, color = Color(0xFF59636D),
                        fontWeight = FontWeight.SemiBold)
                    TurnIcon(then, Ink, Modifier.padding(horizontal = 10.dp).size(20.dp))
                    Text(guidance.thenRoad, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun SearchBar(model: RiderViewModel, modifier: Modifier, openEditor: () -> Unit) {
    Surface(onClick = openEditor,
        modifier = modifier,
        shape = RoundedCornerShape(24.dp), color = Color.White,
        contentColor = Ink, shadowElevation = 4.dp) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            ControlGlyph(Control.SEARCH, Ink)
            Text(if (model.destination == null) "Where to?" else "Edit From / To",
                Modifier.weight(1f).padding(start = 12.dp),
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text("RiderNav", fontSize = 11.sp, color = Color(0xFF697581))
        }
    }
}

/** The bottom card: where the ride is going, how far is left, and the buttons to start or stop. */
@Composable
fun TripCard(model: RiderViewModel, actions: RiderActions, modifier: Modifier, openEditor: () -> Unit) {
    Surface(modifier = modifier,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
        color = Ink, contentColor = Color.White, shadowElevation = 8.dp) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = if (model.active) 7.dp else 10.dp)) {
            if (model.destination != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 10.dp)) {
                        // Never truncate the destination street or house number.
                        val shown = model.destination!!
                        Text(shown.streetAddress, fontSize = if (model.active) 16.sp else 18.sp,
                            lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.pointerInput(shown) {
                                detectTapGestures(onLongPress = { actions.copyAddress(shown) })
                            })
                        val summary = if (model.active) listOf(model.guidance.remaining,
                            model.guidance.eta).filter { it.isNotBlank() }.joinToString(" · ")
                        else model.chosenRoute?.let { routeSummary(it) }.orEmpty()
                        if (summary.isNotBlank()) Text(summary, fontSize = 13.sp,
                            color = Color(0xFFCED6DE), modifier = Modifier.padding(top = 1.dp))
                        if (model.practicing) Text("Practice ride · simulated GPS", fontSize = 12.sp,
                            color = Amber, fontWeight = FontWeight.SemiBold)
                    }
                    if (model.active) Button(onClick = { model.stop() },
                        modifier = Modifier.height(36.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5A50), contentColor = Color.White),
                        shape = RoundedCornerShape(18.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        Text("Stop", fontWeight = FontWeight.Bold)
                    }
                    else Surface(onClick = model::clearRoute, shape = CircleShape,
                        color = Color(0xFF29323B), contentColor = Color.White,
                        modifier = Modifier.size(40.dp).semantics { contentDescription = "Close trip" }) {
                        Box(contentAlignment = Alignment.Center) { ControlGlyph(Control.CLEAR, Color.White, 16.dp) }
                    }
                }
            } else {
                Text("Ready to ride", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text("Choose a destination above", fontSize = 13.sp, color = Color(0xFFCED6DE))
            }
            model.nextDestination?.let { next ->
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Next: ${next.streetAddress}", Modifier.weight(1f).pointerInput(next) {
                        detectTapGestures(onLongPress = { actions.copyAddress(next) })
                    }, fontSize = 13.sp,
                        color = Color(0xFFCED6DE), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = model::goToNext, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Go now", color = Color(0xFF8CC4FF), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            if (!model.active && model.routes.size > 1) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    model.routes.forEachIndexed { index, route ->
                        FilterChip(selected = index == model.selectedIndex,
                            onClick = { model.selectRoute(index) },
                            label = { Text("${index + 1} · ${routeSummary(route)}") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color(0xFF29323B), labelColor = Color.White,
                                selectedContainerColor = Blue, selectedLabelColor = Color.White))
                    }
                }
            }
            val routine = setOf("Navigating", "Choose a route, then tap Start navigation.",
                "Enter a destination address, including the house number.",
                "Search and select the addresses, then find cycling routes.")
            if (model.status !in routine) Text(model.status, fontSize = 12.sp,
                color = Color(0xFFE2E8EE), modifier = Modifier.padding(top = 4.dp))
            if (!model.active && model.destination != null && !model.arrived) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.canStart) Button(onClick = actions::requestStart, modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue),
                        contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Start navigation") }
                    else Button(onClick = { if (model.canFindRoute) model.findRoutes() else openEditor() },
                        modifier = Modifier.weight(1f), enabled = !model.routing,
                        colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
                        Text(if (model.routing) "Finding route…" else "Find route")
                    }
                    if (model.canStart) TextButton(onClick = model::startPractice,
                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Practice", color = Amber)
                    }
                    TextButton(onClick = openEditor, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Edit", color = Color.White)
                    }
                }
            }
        }
    }
}
