package org.geosurvey

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable fun EventNoteEditor(dismiss: () -> Unit, save: (String, Int) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var ago by rememberSaveable { mutableStateOf("0") }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Note an event") }, text = {
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Call started", "Call ended", "Between buildings", "Entered covered area", "Standing still", "Walking again", "Phone in pocket", "Screen locked").forEach { label ->
                OutlinedButton(onClick = { text = label }, modifier = Modifier.fillMaxWidth()) { Text(label) }
            }
            OutlinedTextField(text, { text = it.take(2000) }, label = { Text("What happened? Optional landmark or phone placement") })
            OutlinedTextField(ago, { ago = it }, label = { Text("Minutes ago (0 = now)") }, singleLine = true)
            Text("Past times are labelled approximate. No coordinates are invented for a note. Do not enter phone numbers or caller identities.")
        }
    }, confirmButton = { Button(onClick = { save(text, ago.toInt()) }, enabled = text.isNotBlank() && ago.toIntOrNull()?.let { it in 0..1440 } == true) { Text("Save event") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}
