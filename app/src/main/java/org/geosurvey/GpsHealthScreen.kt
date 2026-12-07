package org.geosurvey

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONArray
import java.text.DateFormat
import java.util.Date

@Composable internal fun Explanation(title: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("${if (expanded) "−" else "+"} $title · ${if (expanded) "hide" else "explain"}")
        }
        if (expanded) Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable internal fun HealthCard(notice: HealthNotice) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(notice.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(notice.explanation, style = MaterialTheme.typography.bodyLarge)
            Text("What to do: ${notice.action}", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

internal fun sourceHealth(info: Inventory, active: Boolean, stream: TrackStream?, last: WalkFix?, now: Long, saveFailed: Boolean = false, review: Boolean = false): HealthNotice =
    locationHealth(HealthInput(precise = info.access == Access.Precise,
        enabled = info.locationOn && (stream?.source != "GPS" || info.gpsEnabled),
        collecting = active, saveFailed = saveFailed, nowNs = now, startNs = stream?.startNs ?: now,
        fixNs = last?.original?.fixNs, radius = last?.original?.reportedRadiusM,
        flagged = review || (last?.let { it.flags.isNotEmpty() || !it.fresh } ?: false),
        valid = last?.original?.let { validPoint(it) } == true, hadFreshFix = stream?.firstFreshReceiptNs != null))

private fun validPoint(f: OriginalFix) = f.latitude?.let { lat ->
    f.longitude?.let { Point(lat, it).valid } } == true

@Composable private fun Reading(label: String, value: String, explanation: String) {
    Text("$label: $value", style = MaterialTheme.typography.titleMedium)
    Explanation("About ${label.lowercase()}") { Text(explanation) }
}

@Composable private fun PositionReadings(fix: OriginalFix?, now: Long, live: Boolean) {
    val age = fix?.fixNs?.takeIf { live && it > 0 && it <= now }?.let { (now - it) / SECOND }
    Reading("Reported accuracy", fix?.reportedRadiusM?.takeIf { it.isFinite() && it >= 0 }
        ?.let { "%.1f m · phone estimate for last position".format(it) } ?: "Not supplied",
        "This is the phone's estimated horizontal uncertainty radius, not measured error against the real place. Smaller estimates can help choose a marking moment, but buildings can still bias a position. The current marking rule uses 25 m or less; it does not guarantee that error.")
    Reading("Location freshness", when {
        !live -> "Historical or unavailable · not a live position"
        age == null -> "No usable position time yet"
        else -> "$age seconds old" },
        "Age comes from Android's elapsed clock. A position must be no more than five seconds old and belong to the current recording segment or check. A fresh position can still be suspicious or geographically wrong.")
    fix?.let { Text("Last position time: ${DateFormat.getDateTimeInstance().format(Date(it.utcMs))}") }
}

@Composable internal fun GpsHealthScreen(
    db: SurveyDatabase, info: Inventory, walk: Walk?, streams: List<TrackStream>, fixes: List<WalkFix>,
    counts: Map<Long, Counts>, engineError: String?, now: Long,
    requestPermission: () -> Unit, appSettings: () -> Unit, locationSettings: () -> Unit,
    startCheck: () -> Unit, stopCheck: () -> Unit, openSurveys: () -> Unit
) {
    val probe by remember { db.probes().latest() }.collectAsStateWithLifecycle(initialValue = null)
    val probeId by ProbeService.activeId.collectAsStateWithLifecycle()
    val checkStart by ProbeService.startedNs.collectAsStateWithLifecycle()
    val probeError by ProbeService.error.collectAsStateWithLifecycle()
    val storedProbeFixes by remember(probe?.id) { db.probes().latestFixes(probe?.id ?: -1) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val storedProbeSat by remember(probe?.id) { db.probes().latestSatellites(probe?.id ?: -1) }
        .collectAsStateWithLifecycle(initialValue = null)
    val storedWalkSat by remember(walk?.id, walk?.segment) { db.recording().latestSatellites(walk?.id ?: -1, walk?.segment ?: -1) }
        .collectAsStateWithLifecycle(initialValue = null)
    // A Flow can briefly retain its prior value while a new query starts. Scope it before display.
    val probeFixes = storedProbeFixes.filter { it.runId == probe?.id }
    val probeSat = storedProbeSat?.takeIf { it.runId == probe?.id }
    val walkSat = storedWalkSat?.takeIf { it.walkId == walk?.id && it.segment == walk?.segment }
    val active = walk?.state == "Recording"
    val reviewFlags by remember(walk?.id) { db.walking().flags(walk?.id ?: -1) }.collectAsStateWithLifecycle(initialValue=emptyList())
    val checking = probeId != null && probeId == probe?.id && checkStart != null
    val current = streams.filter { it.walkId == walk?.id && it.segment == walk?.segment }
    val totals = streams.filter { it.walkId == walk?.id }.map { counts[it.id] ?: Counts(it.committed, 0, it.failed) }
    val saveFailed = totals.any { it.failed > 0 } || engineError?.let {
        it.contains("write failed", true) || it.contains("finalize", true) } == true
    Text("GPS Health", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.semantics { heading() })
    Text("Understand the phone's position before marking a place. Satellite reception and saving are checked separately.")
    if (saveFailed || info.access != Access.Precise || !info.locationOn || walk?.state == "Interrupted") {
        HealthCard(locationHealth(HealthInput(precise = info.access == Access.Precise, enabled = info.locationOn,
            saveFailed = saveFailed, interrupted = walk?.state == "Interrupted", nowNs = now)))
    }
    if (info.access != Access.Precise) {
        Button(requestPermission, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Allow precise location") }
        OutlinedButton(appSettings, Modifier.fillMaxWidth()) { Text("Open app permissions") }
    }
    if (!info.locationOn || !info.gpsEnabled) OutlinedButton(locationSettings, Modifier.fillMaxWidth()) { Text("Open phone Location settings") }
    Text("One-minute satellite check", style = MaterialTheme.typography.titleLarge)
    Text("Go outdoors, away from roofs and tall walls. This check saves diagnostic readings, not a walked survey. Watch the countdown and live readings below.")
    when {
        active -> Text("A survey is recording. Live readings are below. Pause or stop it in Surveys before starting a separate check.")
        checkStart != null -> {
            val left = secondsRemaining(checkStart!!, now)
            Text(if (left > 0) "$left seconds remaining" else "Finishing and saving the report…", style = MaterialTheme.typography.headlineMedium)
            LinearProgressIndicator(progress = { (60 - left) / 60f }, modifier = Modifier.fillMaxWidth().height(8.dp))
            Text("Positions saved in this check: ${probe?.takeIf { it.id == probeId }?.fixStream?.substringBefore(' ')?.toIntOrNull() ?: 0}")
            OutlinedButton(stopCheck, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("End check early") }
        }
        else -> Button(startCheck, enabled = info.canProbe, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Start one-minute check") }
    }
    if (!info.canProbe && info.access == Access.Precise && info.locationOn && info.gpsEnabled)
        Text("Native GPS is not listed as available. Core native surveying needs this provider. Recheck phone settings and share Advanced Diagnostics if this persists.")
    probeError?.let { HealthCard(HealthNotice("Satellite check needs attention", "The check could not start, continue or save its final status. A complete report is unavailable.",
        "Check Location, permissions and free storage, then retry outdoors. Existing saved observations are retained; technical details are below.")) }
    if (!checking && checkStart == null) probe?.let { run ->
        Text("Last check: ${DateFormat.getDateTimeInstance().format(Date(run.startedMs))}")
        HealthCard(checkReport(run.state, run.fixStream.substringBefore(' ').toIntOrNull() ?: 0,
            run.processId == SurveyDatabase.processId))
    }
    if (active) {
        Text("Live survey positions", style = MaterialTheme.typography.titleLarge)
        if (current.isEmpty()) Text("Opening the recording streams. Waiting for saved status.")
        current.forEach { stream ->
            Text(if (stream.source == "GPS") "Standard surveying · Native GPS" else "Assisted positioning · Google",
                style = MaterialTheme.typography.titleMedium)
            val last = fixes.lastOrNull { it.streamId == stream.id }
            HealthCard(sourceHealth(info, true, stream, last, now, saveFailed,reviewFlags.any { it.fixId==last?.id }))
            PositionReadings(last?.original, now, true)
        }
    } else {
        val last = probeFixes.firstOrNull()?.original
        val previous = probeFixes.getOrNull(1)?.original
        fun sample(f: OriginalFix) = Sample(f.fixNs, Point(f.latitude ?: Double.NaN, f.longitude ?: Double.NaN),
            f.reportedRadiusM, f.speedMps, f.mock)
        val quality = if (checking && last != null) assess(sample(last), previous?.let(::sample),
            previous?.let { it.fixNs == last.fixNs && it.latitude == last.latitude && it.longitude == last.longitude } == true,
            now, checkStart ?: now, false) else null
        HealthCard(locationHealth(HealthInput(precise = info.access == Access.Precise,
            enabled = info.locationOn && info.gpsEnabled, collecting = checking, nowNs = now,
            startNs = checkStart ?: now, fixNs = last?.fixNs, radius = last?.reportedRadiusM,
            flagged = quality?.flags?.isNotEmpty() == true, valid = last?.let(::validPoint) == true,
            hadFreshFix = checking && probeFixes.any { isRecent(it.original.fixNs, it.original.receiptNs, checkStart ?: now) })))
        PositionReadings(last, now, checking)
    }

    Text("Satellite reception", style = MaterialTheme.typography.titleLarge)
    if (active) {
        val hasGps = current.any { it.source == "GPS" }
        val event = walkSat
        val match = event?.detail?.let { Regex("(\\d+) signals visible, (\\d+) used").matchEntire(it) }
        val age = event?.elapsedNs?.takeIf { it <= now }?.let { (now - it) / SECOND }
        Reading("Detected satellite signals", match?.groupValues?.get(1) ?: "Not observed",
            "This is the count reported by Android, not a quality score. A signal count can differ from a unique satellite count. More signals alone do not prove a good position.")
        Reading("Signals used in the fix", match?.groupValues?.get(2) ?: "Not observed",
            "These are entries Android marked as used in its location solution at that event. Zero means none were marked used at that moment. It does not prove hardware failure or describe the whole survey.")
        Text(if (!hasGps) "Google does not expose which satellites it used here. Run a satellite check after stopping the survey for native GPS reception."
            else age?.let { "Last satellite report: $it seconds ago${if (it > 10) " · old reading, reception now unknown" else ""}. Unique satellite count is not recorded in this survey summary." }
                ?: "No satellite report yet. Wait outdoors; a missing callback is not proof of absent hardware.")
        if (current.any { it.source == "FUSED" } && hasGps)
            Text("This reception report belongs to native GPS. It does not show which signals Google used for its separate positions.")
    } else {
        val entries = remember(probeSat?.id) { runCatching { probeSat?.payload?.let { JSONArray(String(it, Charsets.UTF_8)) } }.getOrNull() }
        val unique = entries?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let {
            it.optInt("constellation") to it.optInt("svid") } }.filter { it.first > 0 && it.second > 0 }.distinct().size }
        val used = entries?.let { a -> (0 until a.length()).filter { a.getJSONObject(it).optBoolean("used") }
            .map { a.getJSONObject(it).let { s -> s.optInt("constellation") to s.optInt("svid") } }
            .filter { it.first > 0 && it.second > 0 }.distinct().size }
        Reading("Detected satellites", unique?.toString() ?: "Not observed",
            "Unique identified satellites in the latest status report. Multiple signals from the same identified satellite count once here. Satellites with missing identifiers cannot be counted uniquely. Reception is not proof of positioning accuracy.")
        Reading("Satellites used in the fix", used?.toString() ?: "Not observed",
            "Unique identified satellites marked as used by Android in the latest report. Zero means none were used at that moment. Wait for actual fresh positions; do not decide readiness from this number alone.")
        Text("Signals listed: ${entries?.length()?.toString() ?: "Not observed"}")
        Text(if (checking && probeSat != null && probeSat!!.receiptNs <= now)
            "Satellite report age: ${(now - probeSat!!.receiptNs) / SECOND} seconds. This is the last report, not a running total."
            else "Last check only · not current satellite reception.")
    }

    Text("Recording health", style = MaterialTheme.typography.titleLarge)
    Text(when (walk?.state) {
        "Recording" -> "Recording is active. Navigation and screen locking do not intentionally stop the recording service. Check saved counts after your first screen-off trial."
        "Interrupted" -> "Recording interrupted. Saved data remains; the final unsaved count may be unknown. Resume explicitly to create a new segment."
        "Paused" -> "Paused by you. No new survey positions are requested. Open Surveys to resume."
        else -> "No survey recording is active. A satellite check is separate and does not create a walked survey."
    })
    OutlinedButton(openSurveys, Modifier.fillMaxWidth()) { Text("Open Surveys") }
    Text("Storage health", style = MaterialTheme.typography.titleLarge)
    Text(when {
        saveFailed -> "A save failure was reported. Preserve existing data, check phone storage, and retry only after the problem is resolved."
        engineError != null -> "Saving status needs checking because the recorder reported an error. Review the explanation and technical details before continuing; saved counts alone do not describe the error."
        totals.any { it.pending > 0 } -> "Measurements are waiting to save. Wait for the pending count to return to zero; a growing queue needs investigation."
        totals.sumOf { it.committed } > 0 -> "${totals.sumOf { it.committed }} survey measurements confirmed saved. No measurement save failures reported for this survey. This is not a backup."
        else -> "No survey measurements confirmed saved yet. Storage has not been verified by a successful survey save."
    })
    engineError?.let { HealthCard(HealthNotice("Recorder needs attention", "The recorder reported a problem. Recording or saving may have stopped.",
        "Check Location, permissions and free storage, then open Surveys to review or resume. Preserve existing data.")) }
    Text("Geographical verification", style = MaterialTheme.typography.titleLarge)
    Text("Not verified. A fresh position, many satellites or a small reported radius cannot establish real geographical accuracy. Keep places provisional until compared with independently surveyed reference points.")

    Troubleshooting()
    Explanation("Advanced Diagnostics") {
        Explanation("Phone and Android details") {
            Text(info.device)
            Text("Location access: ${info.access}. GPS enabled: ${info.gpsEnabled}.")
            Text("Android declares GPS: ${info.gpsDeclared}. Providers listed: ${info.providers.joinToString()}.")
            Text("These are Android's exposed capabilities, not measured performance. A declaration alone cannot verify event delivery or accuracy.")
        }
        Explanation("Sensors and their usefulness") {
            Text("None of these optional sensors is required for recording satellite positions, naming places or exporting surveys. Listed means Android exposes a sensor; it does not prove physical hardware or tested event delivery.")
            info.sensors.forEach { sensor ->
                Text(sensor, style = MaterialTheme.typography.titleMedium)
                Text(when (sensor.substringBefore(':')) {
                    "Accelerometer" -> "Measures acceleration. It can help study movement, but cannot locate a path on its own."
                    "Gyroscope" -> "Measures rotation. Useful for orientation experiments; its absence does not prevent GPS surveying."
                    "Magnetic field" -> "Measures the magnetic field for compass heading. Nearby metal can disturb it. Without it, a magnetic compass may be unavailable; GPS recording still works."
                    "Step detector", "Step counter" -> "Reports steps or a step total when supported and permitted. Listing is not an event test. Steps cannot supply missing geographical coordinates; this app does not use them to fill gaps."
                    else -> "Measures air pressure. It can assist relative-height experiments but weather affects it. It is not needed for horizontal path recording."
                })
                if (sensor.endsWith("none listed")) Text("Not exposed in this inventory. This observation does not prove that every hardware or software variant lacks it. No action is needed for core surveying.")
            }
        }
        Explanation("Raw GNSS and satellite frequencies") {
            Text("Raw GNSS: ${probe?.rawStream ?: "No check recorded"}")
            Text("A raw callback is an Android event with individual satellite measurements. Observing it confirms delivery in that check; it does not establish a position fix, accurate coordinates or continuous support. The latest-event count is not a satellite total. Core surveying uses location fixes and does not require raw events.")
            Text(if (probe?.multiBand == true) "Multiple frequency bands observed for the same identified satellite in one event during the last check."
                else "Multiple frequency bands: not established by the last check.")
            Text("Frequency bands are different radio bands used by navigation satellites. Positive observations do not prove both bands contributed to a fix or improved accuracy. No observation does not prove hardware absence.")
        }
        Explanation("Developer evidence and saved counts") {
            Text("App 0.5 · Android build: ${info.fingerprint}")
            Text("Check outcome: ${probe?.state ?: "None"}; GPS: ${probe?.fixStream ?: "Not observed"}; satellite callback: ${probe?.statusStream ?: "Not observed"}.")
            Text("Recorded errors: ${engineError ?: "No recorder error reported"}; ${probeError ?: "No check error reported"}.")
            streams.forEach { s -> val c = counts[s.id] ?: Counts(s.committed, 0, s.failed)
                Text("${s.source} · segment ${s.segment}: received ${c.received}, pending ${c.pending}, committed ${c.committed}, failed ${c.failed}. Provider status: ${s.status}") }
            Text("Received counts individual location observations delivered to the app; a callback can contain several. Pending awaits a save; committed confirms a database transaction; failed could not be saved. After interruption totals may be lower bounds because an unsaved tail is unknown. Provider status is an API message, not proof of quality.")
            Text("Flagged positions remain stored. Flags identify stale, repeated, out-of-order, simulated or suspicious observations; absence of flags does not prove ground accuracy.")
        }
    }
}

@Composable internal fun Troubleshooting() {
    Explanation("First survey · what to expect") {
        Text("1. Go outdoors to the start of your path. On Home choose New survey. Allow precise location and turn phone Location on. Internet is optional.")
        Text("2. Choose vibration, sound, or silent alerts and test your choice. Comparison saves two separate paths where Google services are available. A satellite check is optional.")
        Text("3. Press Find my starting point and stay there. Preparation readings are saved separately from walking. When Start walking becomes available, press it before leaving. Finding a starting point can take several minutes; it does not prove accuracy.")
        Text("4. Walk the real path. Mark gates and junctions. Names and notes can be saved for revisit when a suitable position is missing. For a stationary place, stay at the feature throughout its 45-second collection.")
        Text("5. Check that saved measurements increase. On the first trial, lock the screen briefly and confirm the count increases after unlocking.")
        Text("6. Use Start shortcut and End shortcut at its two ends. Pause and Finish walk stay at the bottom even on another page. After finishing, choose Share survey for review. Send the ZIP, including original measurements and review information. It excludes photo bytes and separate satellite checks. Do not uninstall or clear app data.")
    }
    Explanation("Troubleshooting · what should I do?") {
        Text("No position or zero satellites used: move into open sky and wait. A one-minute test can be too short for initial acquisition. Start a standard survey and wait several minutes; note time and surroundings if nothing arrives.")
        Text("Poor quality or sudden jumps: stop at a safe open location and wait. Reflections near buildings can distort a fresh position. Save a note for revisit rather than treating it as a verified entrance.")
        Text("Permission or Location warning: use the buttons above. Returning to the app refreshes settings. A permission change may interrupt recording; check Surveys and resume explicitly.")
        Text("Recording stopped with the screen off: reopen the app and check for Interrupted. Review Android's battery restrictions for GeoSurvey, then repeat a short disposable trial. Do not assume an uninterrupted line across the gap.")
        Text("Saving failed: stop the trial, check free storage and retain the exact error from Advanced Diagnostics. Never clear GeoSurvey storage to fix this; it would delete your surveys.")
        Text("Assisted positioning unavailable: check Google Play services, or explicitly select Standard surveying for a new survey. The app never silently switches providers. Resume retains the original survey mode; finish it before changing modes.")
        Text("Still unsure: share the GPS Health screen, elapsed waiting time, indoors/outdoors, and whether saved measurements increased. Satellite counts alone cannot establish a fault or actual accuracy.")
    }
}
