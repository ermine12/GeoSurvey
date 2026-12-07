package org.geosurvey

// Presentation only: this model never accepts, drops, or modifies an observation.
internal data class HealthNotice(val title: String, val explanation: String, val action: String)

internal data class HealthInput(
    val precise: Boolean = true, val enabled: Boolean = true,
    val collecting: Boolean = false, val interrupted: Boolean = false,
    val saveFailed: Boolean = false, val nowNs: Long, val startNs: Long = 0,
    val fixNs: Long? = null, val radius: Float? = null,
    val flagged: Boolean = false, val valid: Boolean = false,
    val hadFreshFix: Boolean = false
)

internal fun locationHealth(s: HealthInput): HealthNotice = when {
    s.saveFailed -> HealthNotice("Unable to save data", "The app reported a failed save. New measurements may be missing even if GPS works.",
        "Stop this trial. Check free phone storage, preserve existing surveys, and retry a short survey. Do not clear app data.")
    !s.precise -> HealthNotice("Permission required", "Precise location is not allowed. The app cannot record survey positions with approximate access alone.",
        "Allow precise location. If the prompt no longer appears, open App permissions and enable Location → Precise.")
    !s.enabled -> HealthNotice("Location disabled", "The selected location source is switched off. The app cannot receive new positions from it.",
        "Open phone Location settings, turn Location on, then return here.")
    s.interrupted -> HealthNotice("Recording interrupted", "The previous survey ended unexpectedly. Saved measurements remain; some final measurements may be missing.",
        "Open Home to resume explicitly, or open the survey and finish it. The gap stays missing.")
    !s.collecting -> HealthNotice("Location not being checked", "No survey or satellite check is running. Earlier readings cannot show whether you are ready now.",
        "Go outdoors and start the one-minute check, or start a survey and wait for a fresh position.")
    s.fixNs == null || !isRecent(s.fixNs, s.nowNs, s.startNs) -> if (s.hadFreshFix)
        HealthNotice("GPS signal lost", "No position from this source is fresh enough now (the app uses a five-second limit). This does not identify the cause of the gap.",
            "Move away from roofs and walls and wait. Recording can continue, but missing positions are never filled in.")
        else HealthNotice("Acquiring location", "The phone has not supplied a fresh position for this run. Seeing satellites alone is not a position fix.",
            "Stay outdoors with a clear view of the sky. The first position may take longer than one minute; keep a survey running for several minutes if needed.")
    s.flagged || !s.valid || s.radius == null || !s.radius.isFinite() || s.radius < 0 || s.radius > 25 ->
        HealthNotice("Poor location quality", "The latest position is questionable, or its reported accuracy estimate is missing or wider than the app's 25 m marking limit.",
            "Wait in open sky before marking a precise feature. You can save a name or note and revisit it. Original measurements are still kept.")
    else -> HealthNotice("Ready to survey", "A position is at most five seconds old, has no detected quality flags, and reports a radius of 25 m or less. This is the existing marking rule, not verified ground accuracy.",
        "Return to your walk. If you are still preparing, wait for Start walking and press it before leaving. These readings do not verify the real location.")
}

internal fun PositionMode.friendlyName() = when (this) {
    PositionMode.GPS -> "Standard surveying"
    PositionMode.FUSED -> "Assisted positioning"
    PositionMode.BOTH -> "Research comparison"
}

internal fun PositionMode.explanation() = when (this) {
    PositionMode.GPS -> "Native GPS · Works offline using the phone's satellite position service. Android may use assistance when available."
    PositionMode.FUSED -> "Google high accuracy · Optional. Requires Google Play services. Google may combine satellite and other available inputs. Internet is optional; better accuracy is not guaranteed."
    PositionMode.BOTH -> "Both providers · Experimental. Saves native GPS and Google positions separately. It does not merge them or choose a winner; it may use more battery."
}

internal fun secondsRemaining(startNs: Long, nowNs: Long): Int =
    ((60 * SECOND - (nowNs - startNs).coerceAtLeast(0)).coerceAtLeast(0) + SECOND - 1).div(SECOND).toInt()

internal fun checkReport(state: String, saved: Int, currentProcess: Boolean): HealthNotice = when {
    state == "Running" && !currentProcess -> HealthNotice("Check interrupted", "This check belongs to an earlier app process. Only saved observations remain.", "Start a new check outdoors. This report does not establish current readiness.")
    state != "Completed" -> HealthNotice("Check ended early", "The check did not complete its full minute. $saved positions were saved; the result is incomplete.", "Check permissions and Location, then try again outdoors. Open Advanced Diagnostics for the recorded reason.")
    saved == 0 -> HealthNotice("No position saved in this check", "The minute ended without a saved GPS position. Satellite or raw measurement events alone cannot locate a feature.", "Move into open sky. Start a standard survey and allow several minutes for the first position. If it still fails, note the time and share this screen.")
    else -> HealthNotice("Check complete · $saved positions saved", "The phone delivered positions during this check. Their quality can vary, and a completed check does not verify geographical accuracy or current readiness.", "Go Home, choose New survey, then Find my starting point. Stay there until Start walking becomes available and press it before leaving.")
}
