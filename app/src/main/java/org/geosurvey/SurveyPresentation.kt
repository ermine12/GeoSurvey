package org.geosurvey

import kotlin.math.*

// Derived display policy only. Original observations and flags are never changed here.
fun WalkFix.suitable(): Boolean = fresh && flags.isEmpty() &&
    original.latitude?.let { lat -> original.longitude?.let { Point(lat, it).valid } } == true &&
    original.reportedRadiusM?.let { it.isFinite() && it in 0f..25f } == true

fun continuous(a: WalkFix, b: WalkFix): Boolean = a.streamId == b.streamId &&
    b.original.fixNs > a.original.fixNs && b.original.fixNs - a.original.fixNs <= FRESH_WINDOW

data class SketchPoint(val x: Double, val y: Double, val fix: WalkFix)
fun sketchPoints(fixes: List<WalkFix>, width: Double, height: Double): List<SketchPoint> {
    val valid = fixes.filter { f -> f.original.latitude?.let { lat ->
        f.original.longitude?.let { Point(lat, it).valid } } == true }
    if (valid.isEmpty()) return emptyList()
    val lat0 = valid.first().original.latitude!!
    val lon0 = valid.first().original.longitude!!
    val metres = valid.map { f ->
        val longitudeDelta = ((f.original.longitude!! - lon0 + 540) % 360) - 180
        Pair(6_371_008.8 * Math.toRadians(longitudeDelta) * cos(Math.toRadians(lat0)),
            6_371_008.8 * Math.toRadians(f.original.latitude!! - lat0))
    }
    val minX = metres.minOf { it.first }; val maxX = metres.maxOf { it.first }
    val minY = metres.minOf { it.second }; val maxY = metres.maxOf { it.second }
    val scale = min((width - 24).coerceAtLeast(1.0) / (maxX - minX).coerceAtLeast(1.0),
        (height - 24).coerceAtLeast(1.0) / (maxY - minY).coerceAtLeast(1.0))
    return metres.mapIndexed { i, (x,y) -> SketchPoint(width/2 + (x-(minX+maxX)/2)*scale,
        height/2 - (y-(minY+maxY)/2)*scale, valid[i]) }
}

enum class SurveyPhase(val title: String, val instruction: String) {
    WAITING("Waiting for first position", "Session started. Stay at the start if you need the whole path recorded."),
    READY("Ready to begin walking", "A fresh position meets the marking rule. Locations remain provisional."),
    POOR("Positions arriving · quality uncertain", "Original readings are saved. Wait in open sky or mark the feature for revisit."),
    LOST("No fresh position", "There is a gap in positioning. Move into open sky; missing coordinates are not filled in."),
    DISABLED("Location disabled", "Turn on phone Location. The session cannot receive native GPS positions while it is off.")
}
fun surveyPhase(last: WalkFix?, now: Long, start: Long, disabled: Boolean = false): SurveyPhase = when {
    disabled -> SurveyPhase.DISABLED
    last == null -> SurveyPhase.WAITING
    !isRecent(last.original.fixNs, now, start) -> SurveyPhase.LOST
    !last.suitable() -> SurveyPhase.POOR
    else -> SurveyPhase.READY
}

// Optional alerts: ready immediately; poor/lost states sustained for five seconds;
// initial acquisition reminder after thirty seconds. At most one ordinary alert per 30 s.
class AlertGate {
    private var candidate: SurveyPhase? = null
    private var since = 0L
    private var announced: SurveyPhase? = null
    private var lastAlert: Long? = null
    private var readyAnnounced = false
    fun offer(phase: SurveyPhase, now: Long, announceReady: Boolean = true): Boolean {
        if (candidate != phase) { candidate = phase; since = now }
        // Walking already began: a quiet recovery must not consume an alert cooldown.
        if (phase == SurveyPhase.READY && !announceReady) { announced=null; return false }
        val dwell = when (phase) { SurveyPhase.READY -> 0L; SurveyPhase.WAITING -> 30 * SECOND; else -> 5 * SECOND }
        val firstReady = phase == SurveyPhase.READY && !readyAnnounced
        if (phase == announced || now - since < dwell || (!firstReady && lastAlert?.let { now - it < 30 * SECOND } == true)) return false
        announced = phase; lastAlert = now
        if (phase == SurveyPhase.READY) readyAnnounced = true
        return true
    }
}
