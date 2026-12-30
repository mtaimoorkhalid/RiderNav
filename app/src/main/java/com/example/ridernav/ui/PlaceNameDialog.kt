package com.example.ridernav.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.ridernav.RiderViewModel
import com.example.ridernav.search.RiderAddress
import com.example.ridernav.search.SavedPlace

/** Naming, renaming or removing a saved place. */
sealed interface PlaceDialog {
    data class SaveAddress(val address: RiderAddress) : PlaceDialog
    data object SaveHere : PlaceDialog
    data class Edit(val place: SavedPlace) : PlaceDialog
}

@Composable
fun PlaceNameDialog(model: RiderViewModel, dialog: PlaceDialog, close: () -> Unit) {
    val editing = dialog as? PlaceDialog.Edit
    var name by rememberSaveable(dialog) { mutableStateOf(editing?.place?.name.orEmpty()) }
    AlertDialog(onDismissRequest = close,
        title = { Text(if (editing != null) "Saved place" else "Save place") },
        text = {
            Column {
                when (dialog) {
                    is PlaceDialog.SaveAddress -> Text(dialog.address.fullAddress, color = Muted)
                    PlaceDialog.SaveHere -> Text("Your current spot, from GPS.", color = Muted)
                    is PlaceDialog.Edit -> Text(dialog.place.address.fullAddress, color = Muted)
                }
                OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, singleLine = true,
                    label = { Text("Name") }, placeholder = { Text("Moped, Home, Hub\u2026") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                when (dialog) {
                    is PlaceDialog.SaveAddress -> model.savePlace(name, dialog.address)
                    PlaceDialog.SaveHere -> model.saveCurrentLocation(name.ifBlank { "Saved spot" })
                    is PlaceDialog.Edit -> model.renamePlace(dialog.place, name)
                }
                close()
            }) { Text("Save", color = Blue) }
        },
        dismissButton = {
            Row {
                if (editing != null) TextButton(onClick = { model.removePlace(editing.place); close() }) {
                    Text("Remove", color = EndRed)
                }
                TextButton(onClick = close) { Text("Cancel", color = Muted) }
            }
        })
}
