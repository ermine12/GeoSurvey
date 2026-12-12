package org.geosurvey.walkway

data class Selection(val selected: NavFix?, val accepted: Boolean, val reason: String)

class PositionSelector {
    var selected: NavFix? = null
        private set

    fun consider(fix: NavFix, now: Long): Selection {
        val reason = when {
            !currentPosition(fix, now) -> "STALE_INVALID_OR_FLAGGED"
            fix.accuracy!! > 50 -> "REPORTED_RADIUS_OVER_50M"
            selected?.let { fix.ns <= it.ns } == true -> "NOT_NEWER_THAN_SELECTED"
            else -> "SELECTED"
        }
        if (reason == "SELECTED") selected = fix
        return Selection(selected, reason == "SELECTED", reason)
    }
}