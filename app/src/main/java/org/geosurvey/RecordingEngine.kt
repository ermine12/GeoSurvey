package org.geosurvey

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONObject
import org.json.JSONArray

data class Counts(val committed: Long, val pending: Long, val failed: Long) {
    val received get() = committed + pending + failed
}

data class Control(val point: Point, val description: String)

class RecordingEngine internal constructor(private val context: Context,
    private val inputFactory: RecordingInputFactory = ::RecordingInputs) {
    companion object {
        fun get(context: Context) = (context.applicationContext as SurveyApplication).recorder
    }
    private val worker = Handler(HandlerThread("survey-journal").apply { start() }.looper)
    private val acquisition = Handler(HandlerThread("survey-acquisition").apply { start() }.looper)
    private val delivery = ObservationDelivery(java.util.concurrent.Executor { worker.post(it) })
    private val db = SurveyDatabase.get(context)
    private val dao = db.recording()
    val error = MutableStateFlow<String?>(null)
    val counts = MutableStateFlow<Map<Long, Counts>>(emptyMap())
    private val field by lazy { db.field() }
    val fieldMessage = MutableStateFlow<String?>(null)
    val diagnosticWarning = MutableStateFlow<String?>(null)
    val providerWarning = MutableStateFlow<String?>(null)
    private val feedback = SurveyFeedback(context)
    private val walking = db.walking()
    val walkingStatus = MutableStateFlow(WalkingStatus())

    private class Stream(var row: TrackStream, var newest: Sample? = null) {
        val pending = AtomicLong()
        var last: WalkFix? = null
        var phase: SurveyPhase? = null
        val review = WalkingReview()
        val readiness = StartReadiness()
        var reviewLast = false
    }
    private class Segment(val walk: Walk, val streams: Map<String, Stream>, val owner: Any,
        var release: () -> Unit) {
        var inputs: RecordingSubscription? = null
        var closed = false
        var endNs: Long? = null
        val occupations = mutableMapOf<Long,Long>()
        val occupationWindows = mutableMapOf<Long,Pair<Long,Long>>()
        var network = ""
        var environment = ""
        lateinit var stage: WalkingLeg
        val notice = LocationNotice()
        val alerts = AlertGate()
        var readyAnnounced = false
        var lastNotification = ""
    }
    private var live: Segment? = null
    private var recovered = false

    init { worker.post { guarded { recover() } } }

    private fun event(w: Walk, kind: String, detail: String = "") =
        dao.insert(WalkEvent(walkId = w.id, segment = w.segment, utcMs = System.currentTimeMillis(),
            elapsedNs = SystemClock.elapsedRealtimeNanos(), kind = kind, detail = detail))

    private fun transition(w: Walk, state: SessionState, reason: String) = db.runInTransaction {
        dao.update(w.copy(state = state.name, uncertainTail = w.uncertainTail || state == SessionState.Interrupted))
        event(w, state.name, reason)
    }

    private fun recover() {
        if (recovered) return
        field.interruptOccupations()
        dao.current()?.takeIf { it.state == SessionState.Recording.name }?.let {
            walking.interruptSections(it.id)
            walking.leg(it.id,it.segment)?.let { stage -> walking.update(stage.copy(endReason="Interrupted")) }
            transition(it, SessionState.Interrupted, "Recorder process ended. Uncommitted tail unknown.")
            feedback.alert("Recording interrupted", "Saved observations remain. Open Surveys and resume explicitly; the missing interval stays a gap.")
        }
        recovered = true
    }

    private fun guarded(action: () -> Unit) {
        try { action() } catch (e: RuntimeException) {
            fail(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun fail(reason: String) {
        error.value = reason
        feedback.alert("Recording needs attention", "Recording or saving failed. Preserve your data and check GeoSurvey. $reason")
        live?.let { end(it, SessionState.Interrupted, reason) }
    }

    fun begin(owner: Any, resumeId: Long?, mode: PositionMode, control: Control?,
              requestedNs: Long? = null, requestedMs: Long? = null, serviceNs: Long? = null,
              primarySource: String? = null, release: () -> Unit) {
        worker.post {
            live?.let { existing ->
                if (existing.owner === owner) existing.release = release else release()
                return@post
            }
            try {
                recover()
                val last = dao.current()
                val previous = if (resumeId == null) {
                    check(last == null || last.state == SessionState.Stopped.name) { "Finish or resume the open survey first." }
                    null
                } else {
                    requireNotNull(last).also {
                        check(it.id == resumeId && canResume(SessionState.valueOf(it.state))) { "Survey cannot resume." }
                    }
                }
                val selected = previous?.let { PositionMode.valueOf(it.mode) } ?: mode
                val primary = if(previous!=null) walking.leg(previous.id,previous.segment)?.primarySource ?: selected.sources.first()
                    else primarySource ?: selected.sources.first()
                require(primary in selected.sources)
                val snapshot = inventory(context)
                check(snapshot.access == Access.Precise && snapshot.locationOn) { "Enable precise location to record." }
                if ("GPS" in selected.sources) check(snapshot.canProbe) { "Enable the native GPS provider." }
                require(control == null || (control.point.valid && control.description.isNotBlank()))
                val start = SystemClock.elapsedRealtimeNanos()
                val leg = db.runInTransaction(java.util.concurrent.Callable {
                    val w = previous?.copy(segment = previous.segment + 1, state = SessionState.Recording.name)
                        ?: Walk(mode = selected.name, segment = 1, state = SessionState.Recording.name,
                            openedMs = System.currentTimeMillis(), inventory = snapshot.describe(), build = snapshot.fingerprint,
                            controlLat = control?.point?.lat, controlLon = control?.point?.lon, controlNote = control?.description)
                    val walk = if (previous == null) w.copy(id = dao.insert(w)) else w.also { dao.update(it) }
                    event(walk, if (previous == null) "Start" else "Resume", snapshot.describe())
                    event(walk, "Start timing", JSONObject().put("appVersion", "0.7")
                        .put("requestElapsedNs", requestedNs ?: JSONObject.NULL).put("requestUtcMs", requestedMs ?: JSONObject.NULL)
                        .put("serviceElapsedNs", serviceNs ?: JSONObject.NULL).put("segmentStartElapsedNs", start)
                        .put("processId", SurveyDatabase.processId).toString())
                    val streams = selected.sources.associateWith { source ->
                        val row = TrackStream(walkId = walk.id, segment = walk.segment, source = source, startNs = start)
                        Stream(row.copy(id = dao.insert(row)))
                    }
                    val stage = WalkingLeg(walk.id,walk.segment,primary,start)
                    walking.insert(stage)
                    event(walk,"Preparing","Walking route begins only after the user's Start walking action; primary=$primary")
                    Segment(walk, streams, owner, release).also { it.stage=stage }
                })
                if (previous == null) counts.value = emptyMap()
                error.value = null
                fieldMessage.value = null
                diagnosticWarning.value = null
                providerWarning.value = null
                live = leg
                val input = inputFactory(context, acquisition,
                    { source, batch -> enqueue(leg, leg.streams.getValue(source), batch) },
                    { source, state -> worker.post { guarded { if(!leg.closed) setStatus(leg, source, state) } } },
                    { kind, detail -> worker.post { evidence(leg.walk, kind, detail) } },
                    { source, reason -> worker.post { guarded { providerFailed(leg,source,reason) } } })
                leg.inputs = input
                event(leg.walk, "Provider request begin", selected.name)
                input.start(selected)
                event(leg.walk, "Provider request returned", "Registration call returned; this does not establish a position fix.")
                heartbeat.run()
            } catch (e: RuntimeException) {
                val owned = live != null
                fail(e.message ?: e.javaClass.simpleName)
                if (!owned) release()
            }
        }
    }

    private fun setStatus(leg: Segment, source: String, state: String) {
        val stream = leg.streams.getValue(source)
        if (stream.row.status.startsWith("Failed:")) return
        if (stream.row.status == state) return
        val next = stream.row.copy(status = state,
            lastFreshFixNs = if (state == "GPS disabled") null else stream.row.lastFreshFixNs)
        db.runInTransaction { dao.update(next); event(leg.walk, source, state) }
        stream.row = next
    }

    private fun providerFailed(leg: Segment, source: String, reason: String) {
        if(leg.closed) return
        setStatus(leg,source,"Failed: $reason")
        evidence(leg.walk,"Provider failure",JSONObject().put("source",source).put("reason",reason).toString())
        if(leg.streams.values.all { it.row.status.startsWith("Failed:") }) { fail("All selected position sources failed: $reason");return }
        providerWarning.value="${if(source=="GPS") "Standard positioning" else "Google positioning"} stopped. The other selected source is still recording if positions arrive. The displayed source has not changed.${if(source==leg.stage.primarySource) " Finish this survey and explicitly select another source for the next walk." else ""}"
        feedback.alert("One location source stopped","The other selected source is still requested. The displayed source has not changed. Open your walk to review.")
        updateFeedback(leg)
    }

    private fun enqueue(leg: Segment, stream: Stream, batch: List<Location>) {
        val received=SystemClock.elapsedRealtimeNanos()
        val copy=batch.map(::Location)
        stream.pending.addAndGet(copy.size.toLong())
        counts.update { map -> map + (stream.row.id to (map[stream.row.id] ?: Counts(0,0,0)).copy(pending=stream.pending.get())) }
        delivery.submit { accept(leg,stream,copy,received) }
    }

    // Only the journal worker mutates database state. Pending includes acquisition batches
    // waiting for this worker; receipt time was already captured on the acquisition thread.
    private fun accept(leg: Segment, stream: Stream, batch: List<Location>, received: Long) {
        fun publish() {
            counts.update { it + (stream.row.id to Counts(stream.row.committed, stream.pending.get(), stream.row.failed)) }
        }
        val network = runCatching { networkCondition(context) }.getOrDefault("Unknown")
        batch.forEachIndexed { i, fix ->
            val processingStart = SystemClock.elapsedRealtimeNanos()
            var accounted=false
            try {
                val old = stream.row
                val s = Sample(fix.elapsedRealtimeNanos, Point(fix.latitude, fix.longitude),
                    fix.accuracy.takeIf { fix.hasAccuracy() }, fix.speed.takeIf { fix.hasSpeed() }, fix.isFromMockProvider)
                val duplicate = dao.repeated(old.id, s.ns, s.point.lat, s.point.lon)
                val beyondEnd=leg.endNs?.let { received>it || s.ns>it } == true
                val quality = assess(s, stream.newest, duplicate, received, old.startNs, beyondEnd)
                val w = leg.walk
                val distance = if (quality.fresh && w.controlLat != null && w.controlLon != null)
                    s.point.distance(Point(w.controlLat, w.controlLon)) else null
                val row = WalkFix(streamId = old.id, flags = quality.flags.joinToString(","), fresh = quality.fresh,
                    network = network, controlErrorM = distance, original = captureOriginal(fix, received))
                val next = old.copy(committed = old.committed + 1,
                    freshCount = old.freshCount + if (quality.fresh) 1 else 0,
                    firstFreshReceiptNs = old.firstFreshReceiptNs ?: received.takeIf { quality.fresh },
                    lastFreshReceiptNs = if (quality.fresh) received else old.lastFreshReceiptNs,
                    lastFreshFixNs = if (quality.fresh) s.ns else old.lastFreshFixNs,
                    maxFreshGapNs = if (quality.fresh && old.lastFreshReceiptNs != null)
                        maxOf(old.maxFreshGapNs, received - old.lastFreshReceiptNs) else old.maxFreshGapNs,
                    controlSamples = old.controlSamples + if (distance == null) 0 else 1,
                    sumSquaredError = old.sumSquaredError + (distance?.let { it * it } ?: 0.0))
                var fixId = 0L
                val transactionStart = SystemClock.elapsedRealtimeNanos()
                db.runInTransaction {
                    fixId = dao.insert(row)
                    dao.update(next)
                    if (quality.fresh && old.lastFreshReceiptNs != null && received - old.lastFreshReceiptNs > FRESH_WINDOW)
                        event(w, "Fix gap", "${old.source}: ${old.lastFreshReceiptNs} to $received elapsed ns")
                }
                val committedNs = SystemClock.elapsedRealtimeNanos()
                stream.row = next
                stream.last = row.copy(id = fixId)
                stream.pending.decrementAndGet();accounted=true;publish()
                if (s.ns <= received && s.point.valid && s.ns > (stream.newest?.ns ?: 0L)) stream.newest = s
                // Derived review warnings are separate from original flags/coordinates and counts.
                runCatching {
                    if(stream.row.source==leg.stage.primarySource) leg.occupationWindows.forEach { (placeId,window) ->
                        if(received in window.first..window.second) field.add(PlaceFix(placeId,fixId))
                    }
                    val review = stream.review.observe(stream.last!!)
                    if (review.isNotEmpty()) walking.flag(review)
                    stream.reviewLast = review.any { it.fixId == fixId }
                    stream.readiness.observe(stream.last!!,stream.reviewLast)
                }.onFailure {
                    stream.reviewLast = true
                    stream.readiness.observe(stream.last!!,true)
                    diagnosticWarning.value = "Some path checks could not be saved. Original measurements remain separate; review this walk."
                }
                // This timing event is a separate diagnostic write AFTER the observation commit.
                // Its failure must never reclassify a successfully committed observation as failed.
                evidence(leg.walk, "Observation timing", JSONObject().put("fixId", fixId).put("streamId", old.id)
                    .put("callbackHandledNs", received).put("processingStartNs", processingStart)
                    .put("transactionStartNs", transactionStart).put("commitAcknowledgedNs", committedNs)
                    .put("batchIndex", i).put("batchSize", batch.size).toString())
                if (old.committed == 0L) evidence(leg.walk, "First observation saved", "${old.source}: fix $fixId")
                if (live === leg && !leg.closed) runCatching { updateFeedback(leg) }.onFailure {
                    diagnosticWarning.value = "Could not update recording feedback. Check saved counts and GPS Health."
                }
            } catch (e: RuntimeException) {
              if(accounted) {
                diagnosticWarning.value="A follow-up operation failed after the original measurement was saved. Review this survey."
              } else {
                // Continue accounting for already delivered batch members, even across a failed commit.
                stream.row = stream.row.copy(failed = stream.row.failed + 1)
                runCatching { dao.update(stream.row) }
                val reason = "Observation write failed: ${e.message ?: e.javaClass.simpleName}"
                error.value = reason
                feedback.alert("Unable to save data", "Stop this trial. Check free storage; do not clear GeoSurvey data.")
                if (live === leg) end(leg, SessionState.Interrupted, reason)
              }
            } finally { if(!accounted) { stream.pending.decrementAndGet();publish() } }
        }
    }

    private val heartbeat = object : Runnable {
        override fun run() {
            val leg = live ?: return
            guarded {
                val network = networkCondition(context)
                if (network != leg.network) {
                    event(leg.walk, "Connectivity", network)
                    leg.network = network
                }
                val power = context.getSystemService(android.os.PowerManager::class.java)
                val environment = "screenInteractive=${power?.isInteractive}; powerSave=${power?.isPowerSaveMode}; locationOn=${locationEnabled()}"
                if (environment != leg.environment) { event(leg.walk, "Environment", environment); leg.environment = environment }
                if (context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) fail("Precise permission lost")
                if (live === leg) { updateFeedback(leg); worker.postDelayed(this, 1000) }
            }
        }
    }

    fun mark(kind: String) {
        val tappedNs = SystemClock.elapsedRealtimeNanos()
        val tappedMs = System.currentTimeMillis()
        worker.post {
        guarded {
            val leg = live?.takeIf { !it.closed } ?: return@guarded
            val preferred = leg.streams.getValue(leg.stage.primarySource)
            val candidate = field.candidateAt(preferred.row.id, tappedNs)
            val usable = candidate?.takeIf {
                val source = leg.streams.values.firstOrNull { stream -> stream.row.id == it.streamId }
                source != null && it.suitable() && !walking.flagged(it.id) &&
                    isRecent(it.original.fixNs, tappedNs, source.row.startNs) &&
                    it.original.reportedRadiusM?.let { radius -> radius <= 25f } == true
            }
            val row = FieldMark(walkId = leg.walk.id, segment = leg.walk.segment, kind = kind,
                createdMs = tappedMs, createdNs = tappedNs,
                streamId = usable?.streamId, fixId = usable?.id,
                latitude = usable?.original?.latitude, longitude = usable?.original?.longitude,
                reportedRadiusM = usable?.original?.reportedRadiusM, needsRevisit = usable == null)
            db.runInTransaction {
                val id = field.add(row)
                event(leg.walk, "Feature mark", JSONObject().put("markId", id).put("kind", kind)
                    .put("tapUtcMs", tappedMs).put("tapElapsedNs", tappedNs)
                    .put("providerEvidence", providerEvidence(leg, tappedNs)).toString())
            }
            fieldMessage.value = if (usable == null) "$kind saved without a suitable fix. Revisit it later." else "$kind saved"
        }
    }
    }

    private fun providerEvidence(leg: Segment, time: Long): JSONArray = JSONArray().apply {
        leg.streams.values.forEach { stream ->
            val f = field.candidateAt(stream.row.id, time)
            put(JSONObject().put("source", stream.row.source).put("streamId", stream.row.id)
                .put("lastReceivedFixId", f?.id ?: JSONObject.NULL)
                .put("suitableAtEvent", f != null && f.suitable() && !walking.flagged(f.id) && isRecent(f.original.fixNs, time, stream.row.startNs)))
        }
    }

    fun note(walkId: Long, text: String, minutesAgo: Int = 0) {
        val enteredMs = System.currentTimeMillis()
        val enteredNs = SystemClock.elapsedRealtimeNanos()
        worker.post { guarded {
            val w = field.survey(walkId) ?: return@guarded
            val ago = minutesAgo.coerceIn(0, 1440)
            val occurredMs = enteredMs - ago * 60_000L
            val leg = live?.takeIf { it.walk.id == walkId && ago == 0 }
            event(w, "User note", JSONObject().put("text", text.take(2000)).put("enteredUtcMs", enteredMs)
                .put("enteredElapsedNs", enteredNs).put("occurredUtcMs", occurredMs)
                .put("approximateTime", ago != 0).put("minutesAgo", ago)
                .put("providerEvidence", leg?.let { providerEvidence(it, enteredNs) } ?: JSONArray())
                .put("association", if (leg == null) "Survey-level note; segment/location not inferred" else "Live segment event").toString())
            fieldMessage.value = "Event note saved${if (ago > 0) " · approximate time" else ""}"
        } }
    }

    private fun evidence(w: Walk, kind: String, detail: String) {
        runCatching { event(w, kind, detail) }.onFailure {
            diagnosticWarning.value = "Some diagnostic events could not be saved. Original observation counts remain separate."
        }
    }

    private fun updateFeedback(leg: Segment) {
        val now = SystemClock.elapsedRealtimeNanos()
        val disabled = !locationEnabled()
        leg.streams.values.forEach { stream ->
            var phase = surveyPhase(stream.last, now, stream.row.startNs, disabled || stream.row.status == "GPS disabled")
            if(stream.row.status.startsWith("Failed:")) phase=SurveyPhase.LOST
            if (phase == SurveyPhase.READY && stream.reviewLast) phase=SurveyPhase.POOR
            if (phase != stream.phase) {
                stream.phase = phase
                evidence(leg.walk, "Quality transition", JSONObject().put("source", stream.row.source)
                    .put("state", phase.name).put("elapsedNs", now).put("lastFixId", stream.last?.id ?: JSONObject.NULL).toString())
            }
        }
        val primary = leg.streams.getValue(leg.stage.primarySource)
        val preparing = leg.stage.walkingStartNs == null
        val canStart = preparing && primary.readiness.ready(now) && primary.phase==SurveyPhase.READY
        val title = if (preparing) { if (canStart) "Your starting point is available" else "Finding your starting point" }
            else "Recording your walk"
        val instruction = if (preparing) {
            if (disabled) "Phone Location is off. Turn it on, then stay here while we find your starting point."
            else if (canStart) "Press Start walking when you are ready. The phone's position still needs checking."
            else if (now-primary.row.startNs > 60*SECOND) "Still looking for your location. Stay in an open area away from roofs and tall walls. You can finish this attempt and try again."
            else "Stay here, outdoors. Your walking route has not started yet."
        } else leg.notice.update(primary.phase ?: SurveyPhase.WAITING,now)
        walkingStatus.value=WalkingStatus(leg.walk.id,leg.walk.segment,preparing,canStart,title,instruction,
            leg.stage.primarySource,if (canStart) (primary.last?.original?.fixNs ?: 0)+3*SECOND else 0,now)
        if (canStart && !leg.readyAnnounced) {
            leg.readyAnnounced=true
            evidence(leg.walk,"Alert",feedback.alert("Starting point available", "Return to GeoSurvey and press Start walking. The route has not started yet."))
        }
        if (!preparing && leg.alerts.offer(primary.phase ?: SurveyPhase.LOST,now,announceReady=false))
            evidence(leg.walk,"Alert",feedback.alert("Check your walk",instruction))
        val note="$title · $instruction"
        if (note != leg.lastNotification) { feedback.update(note); leg.lastNotification=note }
    }

    fun startWalking(id: Long) {
        val tapNs=SystemClock.elapsedRealtimeNanos(); val tapMs=System.currentTimeMillis()
        worker.post { guarded {
            val leg=live?.takeIf { it.walk.id==id && !it.closed } ?: return@guarded
            if (leg.stage.walkingStartNs != null) return@guarded
            val source=leg.streams.getValue(leg.stage.primarySource)
            if (!locationEnabled() || !source.readiness.ready(tapNs) ||
                !source.readiness.ready(SystemClock.elapsedRealtimeNanos()) || source.reviewLast || source.row.status=="GPS disabled" || source.row.status.startsWith("Failed:")) {
                fieldMessage.value="Your location changed while waiting. Stay here; Start walking will become available again."
                updateFeedback(leg); return@guarded
            }
            val stage=leg.stage.copy(walkingStartNs=tapNs,walkingStartMs=tapMs)
            db.runInTransaction {
                walking.update(stage)
                event(leg.walk,"Walking started",JSONObject().put("tapElapsedNs",tapNs).put("tapUtcMs",tapMs)
                    .put("primarySource",stage.primarySource).put("providerEvidence",providerEvidence(leg,tapNs)).toString())
            }
            leg.stage=stage; fieldMessage.value="Recording your walk. Pause and Finish stay at the bottom."
            updateFeedback(leg)
        } }
    }

    fun section(kind: String) {
        val tapNs=SystemClock.elapsedRealtimeNanos(); val tapMs=System.currentTimeMillis()
        worker.post { guarded {
            val leg=live?.takeIf { !it.closed && it.stage.walkingStartNs != null } ?: return@guarded
            val stream=leg.streams.getValue(leg.stage.primarySource)
            val fix=field.candidateAt(stream.row.id,tapNs)?.takeIf { it.suitable() && !walking.flagged(it.id) &&
                isRecent(it.original.fixNs,tapNs,stream.row.startNs) }
            val open=walking.openSection(leg.walk.id)
            val row=if (open==null) PathSection(walkId=leg.walk.id,segment=leg.walk.segment,source=stream.row.source,
                kind=kind,startNs=tapNs,startMs=tapMs,startFixId=fix?.id)
            else open.copy(endNs=tapNs,endMs=tapMs,endFixId=fix?.id,state="Completed",
                needsReview=open.startFixId==null || fix==null || walking.problems(stream.row.id,open.startNs,tapNs)>0 ||
                    walking.gaps(leg.walk.id,leg.walk.segment,open.startNs,tapNs,"${stream.row.source}:%")>0)
            db.runInTransaction {
                if (open==null) walking.insert(row) else walking.update(row)
                event(leg.walk,if (open==null) "Section started" else "Section ended",JSONObject().put("sectionId",row.id)
                    .put("kind",row.kind).put("tapElapsedNs",tapNs).put("tapUtcMs",tapMs)
                    .put("providerEvidence",providerEvidence(leg,tapNs)).toString())
            }
            fieldMessage.value=if (open==null) "${row.kind} started. Tap End ${row.kind.lowercase()} at the other end.${if(fix==null) " Starting location is missing; revisit this section." else ""}"
                else if (row.needsReview) "${row.kind} saved; its location needs checking." else "${row.kind} section saved."
        } }
    }

    private fun locationEnabled() = context.getSystemService(android.location.LocationManager::class.java)
        ?.let { androidx.core.location.LocationManagerCompat.isLocationEnabled(it) } == true

    fun place(name: String, category: String, notes: String, photoUri: String?, occupy: Boolean) = worker.post {
        guarded {
            val leg = live?.takeIf { !it.closed }
            val collect = occupy && leg?.stage?.walkingStartNs != null
            val now = SystemClock.elapsedRealtimeNanos()
            val candidate = leg?.takeIf { it.stage.walkingStartNs != null }?.let { field.candidateAt(it.streams.getValue(it.stage.primarySource).row.id,now) }
            val source = leg?.streams?.values?.firstOrNull { it.row.id == candidate?.streamId }
            val usable = candidate?.takeIf {
                source != null && it.suitable() && !walking.flagged(it.id) && isRecent(it.original.fixNs, now, source.row.startNs) &&
                    it.original.reportedRadiusM?.let { radius -> radius <= 25f } == true
            }
            val newPlace = Place(name = name, category = category, notes = notes,
                createdMs = System.currentTimeMillis(), walkId = leg?.walk?.id, markId = null,
                latitude = usable?.original?.latitude, longitude = usable?.original?.longitude,
                provisional = true, needsRevisit = usable == null, photoUri = photoUri,
                occupationStartNs = now.takeIf { collect })
            val id = db.runInTransaction(java.util.concurrent.Callable {
                val created = field.add(newPlace)
                usable?.let { field.add(PlaceFix(created, it.id)) }
                leg?.let { event(it.walk, "Place", "$category · $name") }
                created
            })
            fieldMessage.value = if (collect) "Stay at $name for 45 seconds."
                else if (usable == null) "$name saved without a suitable fix. Revisit it."
                else "$name saved with a provisional position."
            if (collect && leg != null) {
                leg.occupations[id]=now
                leg.occupationWindows[id]=now to (now+45*SECOND)
                worker.postDelayed({ completeOccupation(id,leg,now,now+45*SECOND,false) },45_000)
            }
        }
    }

    private fun completeOccupation(id: Long, leg: Segment, start: Long, end: Long, interrupted: Boolean): Unit = guarded {
        if(id !in leg.occupations) return@guarded
        if(!interrupted && leg.streams.getValue(leg.stage.primarySource).pending.get()>0) {
            worker.postDelayed({ completeOccupation(id,leg,start,end,false) },100);return@guarded
        }
        if(leg.occupations.remove(id)==null) return@guarded
        leg.occupationWindows[id]=start to end
        val source = leg.streams.getValue(leg.stage.primarySource)
        val fixes = field.occupation(source.row.id, start, end)
        val existing = field.place(id) ?: return@guarded
        val estimate=occupationEstimate(fixes,start,end,interrupted,walking.allFlags(leg.walk.id).map { it.fixId }.toSet())
        db.runInTransaction {
            fixes.forEach { field.add(PlaceFix(id, it.id)) }
            field.update(existing.copy(
                latitude = estimate.point?.lat ?: existing.latitude,
                longitude = estimate.point?.lon ?: existing.longitude,
                needsRevisit = estimate.point==null, occupationEndNs = end))
            event(leg.walk,"Place collection ended",JSONObject().put("placeId",id).put("policy","occupation-v2")
                .put("startNs",start).put("endNs",end).put("interrupted",interrupted).put("reason",estimate.reason)
                .put("rawCount",fixes.size).put("usedFixIds",JSONArray(estimate.usedIds)).toString())
        }
        fieldMessage.value="${existing.name}: ${estimate.reason}"
    }

    fun finish(id: Long, pause: Boolean) {
      val tappedNs=SystemClock.elapsedRealtimeNanos();val tappedMs=System.currentTimeMillis()
      worker.post {
        guarded {
            recover()
            val state = if (pause) SessionState.Paused else SessionState.Stopped
            val leg = live
            if (leg != null && leg.walk.id == id) end(leg, state, "User action",tappedNs,tappedMs)
            else if (leg == null && !pause) dao.current()?.takeIf {
                it.id == id && it.state != SessionState.Stopped.name
            }?.let { transition(it, state, "User closed survey") }
        }
      }
    }

    fun detached(owner: Any) = worker.post {
        live?.takeIf { it.owner === owner }?.let {
            feedback.alert("Recording interrupted", "Reopen GeoSurvey. Saved observations remain; resume explicitly.")
            end(it, SessionState.Interrupted, "Recording service destroyed")
        }
    }

    private fun end(leg: Segment, state: SessionState, reason: String,
        endNs: Long=SystemClock.elapsedRealtimeNanos(),endMs: Long=System.currentTimeMillis()) {
        if (leg.closed) return
        leg.closed = true
        leg.endNs=endNs
        live = null
        worker.removeCallbacks(heartbeat)
        try {
            leg.inputs?.close()
            leg.occupations.toMap().forEach { (id,start) -> completeOccupation(id,leg,start,endNs,true) }
            db.runInTransaction {
                walking.update(leg.stage.copy(endNs=endNs,endMs=endMs,endReason=state.name))
                walking.interruptSections(leg.walk.id)
                transition(leg.walk.copy(uncertainTail=leg.walk.uncertainTail || leg.streams.values.any { it.pending.get()>0 }), state, reason)
            }
            walkingStatus.value=WalkingStatus()
        } catch (e: RuntimeException) {
            recovered = false
            error.value = "Could not finalize survey: ${e.message}"
        } finally {
            fun releaseWhenSaved() {
                val pending=leg.streams.values.sumOf { it.pending.get() }
                if(pending==0L) leg.release()
                else { feedback.update("Finishing: $pending received measurements waiting to be saved")
                    worker.postDelayed({ releaseWhenSaved() },100) }
            }
            releaseWhenSaved()
        }
    }
}




