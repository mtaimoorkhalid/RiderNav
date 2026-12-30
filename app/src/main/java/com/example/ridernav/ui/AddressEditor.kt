package com.example.ridernav.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.RiderViewModel
import com.example.ridernav.search.AddressField
import com.mapbox.maps.plugin.locationcomponent.location

@Composable
fun AddressEditor(model: RiderViewModel, actions: RiderActions, openPlace: (PlaceDialog) -> Unit,
                  onFind: () -> Unit, onClose: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val fromFocus = remember { FocusRequester() }
    val toFocus = remember { FocusRequester() }
    var field by rememberSaveable { mutableStateOf(AddressField.TO) }
    LaunchedEffect(Unit) { if (model.destination == null) toFocus.requestFocus() }
    // Picking an address moves straight on: to the To field, or to the route preview.
    fun next() {
        when {
            model.destination == null -> toFocus.requestFocus()
            !model.fromGps && model.fromAddress == null -> fromFocus.requestFocus()
            model.canFindRoute -> { keyboard?.hide(); onFind() }
        }
    }
    val query = (if (field == AddressField.FROM) model.fromQuery else model.toQuery).trim()
    val chosen = if (field == AddressField.FROM) model.fromGps || model.fromAddress != null
        else model.destination != null
    Column(Modifier.fillMaxWidth().fillMaxHeight().imePadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Plan your ride", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = onClose) { Text("Close", color = Blue) }
        }
        Surface(shape = RoundedCornerShape(20.dp), color = FieldGrey, modifier = Modifier.padding(top = 8.dp)) {
            Row(Modifier.height(IntrinsicSize.Min).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                RouteRail(Modifier.width(14.dp).fillMaxHeight())
                Column(Modifier.weight(1f)) {
                    AddressBox(model, actions, AddressField.FROM, fromFocus) { field = AddressField.FROM }
                    HorizontalDivider(Modifier.padding(start = 12.dp), color = Color(0xFFDCE2E8))
                    AddressBox(model, actions, AddressField.TO, toFocus) { field = AddressField.TO }
                }
                IconButton(onClick = model::swapAddresses, enabled = model.canSwap,
                    modifier = Modifier.semantics { contentDescription = "Swap From and To" }) {
                    ControlGlyph(Control.SWAP, if (model.canSwap) Ink else Color(0xFFB4BDC6))
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            if (field == AddressField.TO && !chosen && query.length < 3) {
                Suggestion(Control.PASTE, "Paste address", "From an order, a message or a map link", Blue) {
                    actions.pasteDestination(onClose)
                }
            }
            if (field == AddressField.FROM && !model.fromGps) {
                Suggestion(Control.LOCATION, "Your location", "Start from GPS", Blue) {
                    model.useGps()
                    next()
                }
            }
            when {
                !chosen && query.length >= 3 -> {
                    if (model.searching && model.searchResults.isEmpty()) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), color = Blue, strokeWidth = 2.dp)
                            Text("Searching…", Modifier.padding(start = 12.dp), color = Muted)
                        }
                    }
                    if (model.searchField == field) {
                        if (model.searchError.isNotBlank()) Text(model.searchError,
                            Modifier.padding(12.dp), color = Muted)
                        model.searchResults.forEach { address ->
                            Suggestion(if (address.isPlace) Control.PLACE else Control.PIN,
                                address.streetAddress, address.locality,
                                onLongClick = { actions.copyAddress(address) }) {
                                model.chooseAddress(field, address)
                                next()
                            }
                        }
                    }
                }
                !chosen -> {
                    // Saved places first (long-press to rename or remove), then recent addresses.
                    if (model.savedPlaces.isNotEmpty() || field == AddressField.TO) SectionLabel("Saved")
                    model.savedPlaces.forEach { place ->
                        Suggestion(Control.STAR, place.name, place.address.streetAddress,
                            onLongClick = { openPlace(PlaceDialog.Edit(place)) }) {
                            model.chooseAddress(field, place.address)
                            next()
                        }
                    }
                    if (field == AddressField.TO) Suggestion(Control.PLUS, "Save where I am now",
                        "Like where your moped is parked", Blue) { openPlace(PlaceDialog.SaveHere) }
                    val recent = model.recents.filter { !model.isSaved(it) }
                    if (recent.isNotEmpty()) {
                        SectionLabel("Recent")
                        recent.forEach { address ->
                            Suggestion(Control.CLOCK, address.streetAddress, address.locality,
                                onLongClick = { actions.copyAddress(address) }) {
                                model.chooseAddress(field, address)
                                next()
                            }
                        }
                    } else if (model.savedPlaces.isEmpty()) Text(
                        "Type a street and house number, or a place like Kista Galleria.",
                        Modifier.padding(12.dp), color = Muted)
                }
            }
        }
        Button(onClick = { keyboard?.hide(); onFind() }, enabled = model.canFindRoute,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).height(52.dp),
            shape = RoundedCornerShape(26.dp), colors = ButtonDefaults.buttonColors(containerColor = Blue)) {
            Text("Show cycling routes", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddressBox(model: RiderViewModel, actions: RiderActions, field: AddressField, focus: FocusRequester, onFocused: () -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    val from = field == AddressField.FROM
    val gps = from && model.fromGps
    val value = if (gps) "" else if (from) model.fromQuery else model.toQuery
    TextField(value = value,
        onValueChange = { if (from) model.editFrom(it) else model.editTo(it) },
        modifier = Modifier.fillMaxWidth().focusRequester(focus)
            .onFocusChanged { if (it.isFocused) onFocused() },
        placeholder = {
            if (gps) Text("Your location", color = Blue, fontWeight = FontWeight.SemiBold)
            else Text(if (from) "Start address" else "Where to? Street and number", color = Muted)
        },
        singleLine = true,
        textStyle = LocalTextStyle.current.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        trailingIcon = {
            Row {
                if (value.isNotEmpty()) IconButton(
                    onClick = { if (from) model.useGps() else model.editTo("") },
                    modifier = Modifier.semantics { contentDescription = "Clear" }) {
                    ControlGlyph(Control.CLEAR, Muted, 16.dp)
                }
                IconButton(onClick = { actions.dictate(field) },
                    modifier = Modifier.semantics { contentDescription = "Speak address" }) {
                    ControlGlyph(Control.MIC, Ink)
                }
            }
        },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words,
            imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); model.search(field) }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            cursorColor = Blue, focusedTextColor = Ink, unfocusedTextColor = Ink))
}
