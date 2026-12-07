package org.geosurvey

import kotlin.math.*

enum class PositionMode(val label: String, val sources: List<String>) {
    GPS("Native GPS", listOf("GPS")), FUSED("Google high accuracy", listOf("FUSED")),
    BOTH("Compare GPS and Google", listOf("GPS", "FUSED"))
}

enum class SessionState { Recording, Paused, Interrupted, Stopped }

fun canResume(state: SessionState) = state == SessionState.Paused || state == SessionState.Interrupted

const val SECOND = 1_000_000_000L
const val FRESH_WINDOW = 5 * SECOND
fun isRecent(fixNs: Long, now: Long, start: Long) =
    fixNs > 0 && fixNs >= start && fixNs <= now && now - fixNs <= FRESH_WINDOW

data class Point(val lat: Double, val lon: Double) {
    val valid get() = lat in -90.0..90.0 && lon in -180.0..180.0
    fun distance(other: Point): Double {
        fun radians(n: Double) = Math.toRadians(n)
        val a = sin(radians(other.lat - lat) / 2).pow(2) +
            cos(radians(lat)) * cos(radians(other.lat)) * sin(radians(other.lon - lon) / 2).pow(2)
        return 12_742_017.6 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}

data class Sample(val ns: Long, val point: Point, val radius: Float?, val speed: Float?, val mock: Boolean)
data class Quality(val flags: List<String>, val fresh: Boolean)

fun assess(s: Sample, previous: Sample?, duplicate: Boolean, now: Long, start: Long, closed: Boolean): Quality {
    val flags = mutableListOf<String>()
    val recent = isRecent(s.ns, now, start)
    if (!recent) flags += "STALE_OR_INVALID_TIME"
    if (duplicate) flags += "DUPLICATE"
    if (previous != null && s.ns < previous.ns) flags += "OUT_OF_ORDER"
    if (previous?.ns == s.ns && previous.point != s.point) flags += "CONFLICTING_EPOCH"
    if (s.mock) flags += "MOCK"
    if (closed) flags += "AFTER_BOUNDARY"
    if (!s.point.valid || s.ns <= 0 || s.ns > now ||
        s.radius?.let { !it.isFinite() || it < 0 } == true ||
        s.speed?.let { !it.isFinite() || it < 0 || it > 15 } == true) flags += "SUSPICIOUS"
    if (previous != null && s.point.valid && previous.point.valid && s.ns >= previous.ns) {
        val allowance = 25.0 + (s.radius ?: 0f) + (previous.radius ?: 0f)
        if (s.point.distance(previous.point) > allowance + 15.0 * (s.ns - previous.ns) / SECOND)
            flags += "SUSPICIOUS_JUMP"
    }
    return Quality(flags, recent && s.point.valid && !closed && !duplicate &&
        "OUT_OF_ORDER" !in flags && !s.mock)
}

