package org.geosurvey

// Conservative field-review cues, NOT a coordinate filter or an accuracy guarantee.
class WalkingReview {
    private val recent = ArrayDeque<WalkFix>()
    fun observe(f: WalkFix): List<ReviewFlag> {
        val time = f.original.fixNs
        val previous = recent.lastOrNull()
        if (!f.suitable() || (previous != null && !continuous(previous,f))) recent.clear()
        if (!f.suitable()) return emptyList()
        while (recent.isNotEmpty() && time-recent.first().original.fixNs > 30*SECOND) recent.removeFirst()
        val flags = mutableListOf<ReviewFlag>()
        val p = recent.lastOrNull()
        fun point(row: WalkFix) = Point(row.original.latitude!!,row.original.longitude!!)
        if (p != null) {
            val dt = (time-p.original.fixNs).toDouble()/SECOND
            val distance = point(p).distance(point(f))
            if (distance > 3 && distance/dt > 4) {
                flags += ReviewFlag(p.id,"WALKING_JUMP")
                flags += ReviewFlag(f.id,"WALKING_JUMP")
            }
        }
        recent.addLast(f)
        while (recent.size > 45) recent.removeFirst()
        val rows = recent.toList()
        for (i in 0 until rows.lastIndex) {
            val first = rows[i]
            if (time-first.original.fixNs < 8*SECOND || point(first).distance(point(f)) > 3) continue
            val loop = rows.subList(i,rows.size)
            val length = loop.zipWithNext().sumOf { (a,b) -> point(a).distance(point(b)) }
            if (length >= 15 && loop.maxOf { point(first).distance(point(it)) } >= 5) {
                flags += loop.map { ReviewFlag(it.id,"POSSIBLE_LOOP") }; break
            }
        }
        return flags.distinct()
    }
}

class StartReadiness {
    private val recent = ArrayDeque<WalkFix>()
    fun observe(f: WalkFix, needsReview: Boolean) {
        if (!f.suitable() || needsReview || recent.lastOrNull()?.let {
            !continuous(it,f) || f.original.fixNs-it.original.fixNs > 2*SECOND
        } == true) recent.clear()
        if (f.suitable() && !needsReview) recent.addLast(f)
        while (recent.size > 8) recent.removeFirst()
    }
    fun ready(now: Long): Boolean = recent.size >= 4 &&
        recent.last().original.fixNs-recent.first().original.fixNs >= 3*SECOND &&
        now >= recent.last().original.fixNs && now-recent.last().original.fixNs <= 3*SECOND
}

// Recovery takes three seconds of good readings. Problems remain visible immediately as
// 'Checking location'; persistent warnings appear after three seconds, without hiding gaps.
class LocationNotice {
    private var candidate: SurveyPhase? = null
    private var since = 0L
    fun update(phase: SurveyPhase, now: Long): String {
        if (candidate != phase) { candidate=phase; since=now }
        if (phase == SurveyPhase.DISABLED) return "Phone Location is off. Turn it on to record your path."
        if (now-since < 3*SECOND) return "Checking your location. Any missing part stays a gap."
        return when (phase) {
            SurveyPhase.READY -> "Location updates are arriving."
            SurveyPhase.POOR -> "Location looks uncertain. This part needs checking."
            else -> "Your location is temporarily unavailable. This part of the path may be missing."
        }
    }
}

data class WalkingStatus(val walkId: Long = -1, val segment: Int = 0, val preparing: Boolean = true,
    val canStart: Boolean = false, val title: String = "Finding your starting point",
    val instruction: String = "Stay here, outdoors, while the phone finds your location.",
    val primarySource: String = "GPS", val readyUntilNs: Long = 0, val updatedNs: Long = 0)
