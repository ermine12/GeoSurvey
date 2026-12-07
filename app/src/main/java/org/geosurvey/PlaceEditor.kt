package org.geosurvey

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.UUID

@Composable
fun PlaceEditor(active: Boolean, dismiss: () -> Unit,
                save: (String,String,String,String?,Boolean) -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Building") }
    var notes by remember { mutableStateOf("") }
    var photo by remember { mutableStateOf<String?>(null) }
    var stay by remember { mutableStateOf(false) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null) runCatching {
            val dir = File(context.filesDir,"photos").apply { mkdirs() }
            val file = File(dir,UUID.randomUUID().toString()+".jpg")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG,85,it) }
            photo = file.absolutePath
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Name a place") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name,{name=it},label={Text("Name")},singleLine=true)
                Text("Category")
                Column {
                    listOf("Building","Entrance","Gate","Junction","Stairs","Shortcut","Pedestrian path","Other").chunked(2).forEach { pair ->
                        Row { pair.forEach { option ->
                            FilterChip(selected=category==option,onClick={category=option},
                                label={Text(option)},modifier=Modifier.padding(end=4.dp))
                        } }
                    }
                }
                OutlinedTextField(notes,{notes=it},label={Text("Notes")},maxLines=3)
                TextButton(onClick={camera.launch(null)}) { Text(if(photo==null) "Take photo" else "Photo attached · retake") }
                if(active) Row {
                    Checkbox(stay,{stay=it})
                    Text("Stay here for 45 seconds to collect a provisional position")
                }
                Text("A missing or uncertain position is saved for a revisit.")
            }
        },
        confirmButton={Button(onClick={save(name.trim(),category,notes,photo,stay)},
            enabled=name.isNotBlank()){Text("Save place")}},
        dismissButton={TextButton(onClick=dismiss){Text("Cancel")}})
}
