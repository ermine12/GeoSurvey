package org.geosurvey

import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlin.math.sqrt
import java.util.Locale

private fun seconds(ns: Long) = String.format(Locale.getDefault(), "%.1f s", ns / SECOND.toDouble())

@Composable
fun RecordingPanel(info: Inventory) {
    val ctx = LocalContext.current
    val engine = remember { RecordingEngine.get(ctx) }
    val dao = remember { SurveyDatabase.get(ctx).recording() }
    val walk by remember { dao.latest() }.collectAsStateWithLifecycle(initialValue = null)
    val error by engine.error.collectAsStateWithLifecycle()
    val liveCounts by engine.counts.collectAsStateWithLifecycle()
    val w = walk
    val streams by remember(w?.id) { dao.streams(w?.id ?: -1) }.collectAsStateWithLifecycle(initialValue = emptyList())
    val events by remember(w?.id) { dao.recentEvents(w?.id ?: -1) }.collectAsStateWithLifecycle(initialValue = emptyList())
    var selected by rememberSaveable { mutableStateOf(PositionMode.GPS.name) }
    var useControl by rememberSaveable { mutableStateOf(false) }
    var latitude by rememberSaveable { mutableStateOf("") }
    var longitude by rememberSaveable { mutableStateOf("") }
    var reference by rememberSaveable { mutableStateOf("") }
    val open = w != null && w.state != SessionState.Stopped.name
    val mode = PositionMode.valueOf(if (open) w!!.mode else selected)
    val point = Point(latitude.trim().toDoubleOrNull() ?: Double.NaN, longitude.trim().toDoubleOrNull() ?: Double.NaN)
    val gms = remember(info) { playReady(ctx) }
    val canStart = info.locationOn && info.access == Access.Precise && ("GPS" !in mode.sources || info.canProbe) &&
        ("FUSED" !in mode.sources || gms)
    fun start(resume: Long? = null) {
        val intent = Intent(ctx, RecordingService::class.java).putExtra("mode", mode.name)
        if (resume != null) intent.putExtra("resume", resume)
        else if (useControl && point.valid) intent.putExtra("latitude", point.lat).putExtra("longitude", point.lon)
            .putExtra("reference", reference.trim())
        try { ContextCompat.startForegroundService(ctx, intent) }
        catch (e: RuntimeException) { engine.error.value = "Could not start recorder: ${e.message}" }
    }

    Text("Walking survey", style = MaterialTheme.typography.headlineMedium)
    if (!open) {
        PositionMode.entries.forEach { choice ->
            Row(Modifier.fillMaxWidth().selectable(selected == choice.name, role = Role.RadioButton,
                onClick = { selected = choice.name }).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected == choice.name, null)
                Spacer(Modifier.width(10.dp))
                Text(choice.label)
            }
        }
        if (mode != PositionMode.GPS && !gms) Text("Google positioning is unavailable on this device.")
        if (mode == PositionMode.BOTH) Text("Saves GPS and Google estimates separately. Both may use the same satellite signals.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(useControl, { useControl = it })
            Text("Stationary control test")
        }
        if (useControl) {
            Text("Stay on an independently surveyed point for this session. Enter its WGS84 coordinates.")
            OutlinedTextField(latitude, { latitude = it }, label = { Text("Reference latitude") }, singleLine = true)
            OutlinedTextField(longitude, { longitude = it }, label = { Text("Reference longitude") }, singleLine = true)
            OutlinedTextField(reference, { reference = it }, label = { Text("Control ID or source") }, singleLine = true)
        }
        if (!canStart) Text("Check precise permission, location settings and selected providers below.")
        Button(onClick = { start() }, enabled = canStart && (!useControl || point.valid && reference.isNotBlank())) {
            Text("Start recording")
        }
    }
    if (w != null) {
        Text("Survey ${w.id} · ${w.state} · ${PositionMode.valueOf(w.mode).label}")
        if (open) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (w.state == SessionState.Recording.name) Button(onClick = { engine.finish(w.id, true) }) { Text("Pause") }
            else Button(onClick = { start(w.id) }, enabled = canStart) { Text("Resume in new segment") }
            OutlinedButton(onClick = { engine.finish(w.id, false) }) { Text("Stop") }
        }
        if (w.uncertainTail) Text("This survey was interrupted. Received and failed totals are lower bounds for the interrupted period.")
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtimeNanos()) }
        LaunchedEffect(w.id, w.state) {
            while (w.state == SessionState.Recording.name) { now = SystemClock.elapsedRealtimeNanos(); delay(1000) }
        }
        for ((source, rows) in streams.groupBy { it.source }) {
            val last = rows.maxBy { it.segment }
            val counters = rows.map { liveCounts[it.id] ?: Counts(it.committed, 0, it.failed) }
            Text(source, style = MaterialTheme.typography.titleMedium)
            Text("Received ${counters.sumOf { it.received }} · pending ${counters.sumOf { it.pending }} · committed ${counters.sumOf { it.committed }} · failed ${counters.sumOf { it.failed }}")
            val fresh = last.lastFreshFixNs?.let { isRecent(it, now, last.startNs) } == true
            val ready = when {
                w.state != SessionState.Recording.name -> w.state
                last.status == "GPS disabled" -> last.status
                fresh -> "Fresh fix"
                else -> "Waiting for a fresh fix · ${last.status}"
            }
            Text("Segment ${last.segment}: $ready")
            val first = last.firstFreshReceiptNs
            Text("First fresh fix: ${first?.let { seconds(it - last.startNs) } ?: "unobserved"} · fresh fixes: ${last.freshCount}")
            if (last.freshCount > 1) Text("Longest interval between fresh deliveries: ${seconds(last.maxFreshGapNs)}")
            if (last.controlSamples > 0) Text("Horizontal RMS error at ${w.controlNote}: " +
                String.format(Locale.getDefault(), "%.1f m (%d fresh fixes)", sqrt(last.sumSquaredError / last.controlSamples), last.controlSamples))
        }
        events.firstOrNull()?.let { Text("Latest event: ${it.kind} · ${it.detail.lineSequence().firstOrNull().orEmpty()}") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    HorizontalDivider()
}

