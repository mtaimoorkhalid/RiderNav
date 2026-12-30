package com.example.ridernav.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ridernav.BuildConfig
import com.example.ridernav.RiderViewModel
import com.example.ridernav.map.OfflinePart
import com.example.ridernav.map.OfflineState
import kotlinx.coroutines.launch

/** The ride log for learning from the rider: size, and export to share or save the files. */
@Composable
fun RideDataCard(model: RiderViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf("") }
    var exporting by remember { mutableStateOf(false) }
    LaunchedEffect(exporting) { summary = model.rideDataSummary() }
    Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (BuildConfig.RECORD_RIDES) "Ride data" else "Trip log", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(if (exporting) "Packing…" else if (BuildConfig.RECORD_RIDES) "Only on this phone · export it yourself · $summary"
                    else "Only on this phone · send it to report a bad trip · $summary",
                    fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
            }
            OutlinedButton(enabled = !exporting, onClick = {
                exporting = true
                scope.launch {
                    runCatching { model.exportRideData() }
                        .onSuccess { context.startActivity(Intent.createChooser(it, "Export ride data")) }
                    exporting = false
                }
            }) { Text(if (BuildConfig.RECORD_RIDES) "Export" else "Send", color = Blue) }
        }
    }
}

@Composable
fun OfflineMapCard(model: RiderViewModel) {
    val state = model.offlineState
    Surface(shape = RoundedCornerShape(16.dp), color = FieldGrey, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("Offline map · Stockholm", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(when (state) {
                OfflineState.Checking -> "Checking…"
                OfflineState.NotDownloaded ->
                    "Keeps the map and rerouting working without signal. Downloads on Wi-Fi."
                is OfflineState.Downloading ->
                    "Downloading ${state.part.label.lowercase()}… ${state.percent}% · waits for Wi-Fi"
                is OfflineState.Ready -> if (state.complete)
                    "Saved on this phone · ${state.megabytes} MB · map and rerouting"
                    else "Partly saved · ${state.megabytes} MB"
            }, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
            // Which parts are missing, and Mapbox's reason when a download failed.
            if (state is OfflineState.Ready && !state.complete) OfflinePart.entries.forEach { part ->
                val ok = part in state.saved
                Text(buildString {
                    append(if (ok) "✓ " else "✗ ").append(part.label)
                    if (!ok) append(state.errors[part]?.let { " — $it" } ?: " — not saved yet")
                }, fontSize = 12.sp, color = if (ok) Muted else EndRed, modifier = Modifier.padding(top = 2.dp))
            }
            if (state is OfflineState.Downloading) LinearProgressIndicator(
                progress = { state.percent / 100f }, color = Blue,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    OfflineState.Checking -> {}
                    is OfflineState.Downloading -> OutlinedButton(onClick = model::cancelOfflineMap) { Text("Cancel") }
                    is OfflineState.Ready -> {
                        OutlinedButton(onClick = model::downloadOfflineMap) { Text("Update", color = Blue) }
                        TextButton(onClick = model::removeOfflineMap) { Text("Remove", color = EndRed) }
                    }
                    else -> Button(onClick = model::downloadOfflineMap,
                        colors = ButtonDefaults.buttonColors(containerColor = Blue)) { Text("Download") }
                }
            }
        }
    }
}
