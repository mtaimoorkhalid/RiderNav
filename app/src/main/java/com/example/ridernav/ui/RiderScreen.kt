package com.example.ridernav.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ridernav.RiderViewModel
import com.example.ridernav.map.RiderMap
import com.example.ridernav.search.AddressField
import com.example.ridernav.search.RiderAddress
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.locationcomponent.location

/** What the screens need Android for: the clipboard, speech input, permissions and the window. */
interface RiderActions {
    fun copyAddress(address: RiderAddress)
    fun pasteDestination(closeEditor: () -> Unit)
    fun dictate(field: AddressField)
    fun requestStart()
    fun rideStateChanged()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RiderScreen(model: RiderViewModel, map: RiderMap, actions: RiderActions, floating: Boolean) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    // Opening the editor or the controls right after arriving keeps the trip open.
    LaunchedEffect(editing, more) { if (editing || more) model.keepArrivalOpen() }
    var place by remember { mutableStateOf<PlaceDialog?>(null) }
    var topHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val bottomDp = with(density) { bottomHeight.toDp() }
    var handledEditorRequest by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(model.editorRequest) {
        if (model.editorRequest != handledEditorRequest) {
            handledEditorRequest = model.editorRequest
            if (!model.active) editing = true
        }
    }
    LaunchedEffect(model.active, map.styleReady, map.screenVisible) {
        actions.rideStateChanged()
        if (model.active) editing = false
        if (map.screenVisible) map.enableMapLocation()
    }
    MapEffects(model, map)
    val landscapeScreen = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    LaunchedEffect(topHeight, bottomHeight, map.styleReady, map.screenVisible, landscapeScreen) {
        with(density) {
            // In landscape the map buttons run down the right edge; keep the compass clear of them.
            map.setOverlays(topHeight, bottomHeight, 8.dp.toPx(), (if (landscapeScreen) 62.dp else 4.dp).toPx())
        }
    }
    Surface(Modifier.fillMaxSize(), color = Color(0xFFE9EEF2)) {
        // The map fills the entire usable screen. Every card floats over it.
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val landscape = maxWidth > maxHeight
            val cardWidth = if (landscape) Modifier.widthIn(max = 360.dp) else Modifier.fillMaxWidth()
            AndroidView(factory = { map.view }, modifier = Modifier.matchParentSize())
            if (floating) {
                FloatingRide(model, map, onTopHeight = { topHeight = it }, onBottomHeight = { bottomHeight = it })
            } else {
                val topModifier = cardWidth.align(Alignment.TopStart).padding(8.dp)
                    .onSizeChanged { topHeight = it.height }
                if (model.active) TurnBanner(model, topModifier)
                else SearchBar(model, topModifier) { editing = true }
                Column(Modifier.align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = if (landscape) 14.dp else bottomDp + 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (model.chosenRoute != null) MapControl("Show route overview", Control.OVERVIEW, model::overview)
                    if (landscape) MapControl(if (model.voiceEnabled) "Mute voice" else "Enable voice",
                        if (model.voiceEnabled) Control.SOUND else Control.MUTED, model::toggleVoice)
                    if (landscape && model.active) MapControl("Path closed ahead", Control.CLOSED,
                        model::reportPathClosed, color = if (model.avoiding) Muted else EndRed)
                    MapControl("More controls", Control.MORE, { more = true })
                    MapControl(if (model.active) "Follow my position" else "My location", Control.LOCATION,
                        model::recenter, highlighted = model.following)
                }
                if (!landscape) MapControl(if (model.voiceEnabled) "Mute voice" else "Enable voice",
                    if (model.voiceEnabled) Control.SOUND else Control.MUTED, model::toggleVoice,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = bottomDp + 38.dp))
                // Speed: above the left-hand buttons in portrait, bottom left in landscape.
                if (model.active) SpeedBubble(model.speedKmh, Modifier.align(Alignment.BottomStart)
                    .padding(start = 6.dp, bottom = if (landscape) 14.dp else bottomDp + 142.dp))
                // Construction: one tap marks the path ahead closed and finds a way around it.
                if (!landscape && model.active) MapControl("Path closed ahead", Control.CLOSED, model::reportPathClosed,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = bottomDp + 90.dp),
                    color = if (model.avoiding) Muted else EndRed)
                TripCard(model, actions, cardWidth.align(Alignment.BottomStart)
                    .onSizeChanged { bottomHeight = it.height }) { editing = true }
            }
        }
    }
    if (editing && !model.active && !floating) {
        val close = { editing = false; model.dismissSearch() }
        ModalBottomSheet(onDismissRequest = close,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.White, contentColor = Ink) {
            AddressEditor(model, actions, openPlace = { place = it }, onFind = { close(); model.findRoutes() }, onClose = close)
        }
    }
    if (!floating) place?.let { PlaceNameDialog(model, it) { place = null } }
    if (!floating) map.tappedClosure?.let { ClosedPathDialog(model, it) { map.tappedClosure = null } }
    if (!floating) model.pendingExternal?.let { NewAddressDialog(model, it) }
    if (more && !floating) {
        ModalBottomSheet(onDismissRequest = { more = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.White, contentColor = Ink) {
            MapControlsSheet(model, map, actions, openPlace = { place = it }, close = { more = false })
        }
    }
}
