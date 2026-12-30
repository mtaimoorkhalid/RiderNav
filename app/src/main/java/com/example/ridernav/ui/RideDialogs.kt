package com.example.ridernav.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.RiderViewModel
import com.example.ridernav.navigation.ClosedPaths
import com.example.ridernav.search.RiderAddress

/** Shown when the rider taps a red dashed path. */
@Composable
fun ClosedPathDialog(model: RiderViewModel, closure: ClosedPaths.Closure, close: () -> Unit) {
    AlertDialog(onDismissRequest = close,
        title = { Text("Path marked closed") },
        text = {
            Column {
                Text(closure.label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Marked ${timeAgo(closure.createdAt)}. RiderNav routes around it for the rest of today.",
                    color = Muted, modifier = Modifier.padding(top = 4.dp))
                Text("Is it open again?", Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { model.reopenClosure(closure.id); close() }) { Text("It's open") }
        },
        dismissButton = { TextButton(onClick = { close() }) { Text("Still closed", color = Muted) } })
}

/** Another address arrived mid-ride: go there now, after this stop, or not at all. */
@Composable
fun NewAddressDialog(model: RiderViewModel, next: RiderAddress) {
    AlertDialog(onDismissRequest = model::dismissPending,
        title = { Text("New address") },
        text = {
            Column {
                Text(next.streetAddress, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (next.locality.isNotBlank()) Text(next.locality, color = Muted)
                Text("You're still navigating. Go there now, or after this stop?",
                    Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = { TextButton(onClick = model::switchToPending) { Text("Go now") } },
        dismissButton = {
            Row {
                TextButton(onClick = model::dismissPending) { Text("Ignore", color = Muted) }
                TextButton(onClick = model::queuePending) { Text("After this stop") }
            }
        })
}
