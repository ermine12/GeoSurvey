package org.geosurvey

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos

internal fun evidenceFix(id: Long, stream: Long = 1, flags: String = "", radius: Float? = 5f,
    lat: Double = 9.4, lon: Double = 42.0, ns: Long = id * SECOND) = WalkFix(id = id, streamId = stream,
    flags = flags, fresh = true, network = "No active network", controlErrorM = null,
    original = OriginalFix(receiptNs = ns, fixNs = ns, utcMs = 1_700_000_000_000 + id*1000,
        provider = if (stream == 1L) "gps" else "fused", latitude = lat, longitude = lon,
        reportedRadiusM = radius, altitudeM = null, speedMps = null, bearingDeg = null,
        verticalAccuracyM = null, speedAccuracyMps = null, bearingAccuracyDeg = null,
        elapsedUncertaintyNs = null, mslAltitudeM = null, mslAccuracyM = null, mock = false, platformParcel = byteArrayOf(1,2,3)))

class SurveyPresentationTest {
    @Test fun equalMetreScaleDoesNotStretchShallowRoute() {
        val degree = 180 / (Math.PI * 6_371_008.8)
        val fixes = listOf(evidenceFix(1), evidenceFix(2, lon = 42 + 100*degree/cos(Math.toRadians(9.4))),
            evidenceFix(3, lat = 9.4 + 10*degree))
        val projected = sketchPoints(fixes, 320.0, 180.0)
        val east = projected[1].x-projected[0].x
        val north = projected[0].y-projected[2].y
        assertEquals(10.0, east/north, .0001)
        assertEquals(fixes, projected.map { it.fix })
    }
    @Test fun questionablePointsStayInSketchWithoutBecomingSuitable() {
        val fixes = listOf(evidenceFix(1), evidenceFix(2, flags="SUSPICIOUS_JUMP"), evidenceFix(3, radius=null))
        assertEquals(3, sketchPoints(fixes,320.0,180.0).size)
        assertTrue(fixes[0].suitable()); assertFalse(fixes[1].suitable()); assertFalse(fixes[2].suitable())
    }
    @Test fun continuityNeverBridgesProvidersDuplicateTimesOrOutages() {
        val a = evidenceFix(1)
        assertTrue(continuous(a,evidenceFix(2)))
        assertFalse(continuous(a,evidenceFix(2,stream=2)))
        assertFalse(continuous(a,evidenceFix(2,ns=SECOND)))
        assertFalse(continuous(a,evidenceFix(9)))
    }
    @Test fun readinessRequiresAnObservationAndExpiresWithoutUi() {
        assertEquals(SurveyPhase.WAITING,surveyPhase(null,SECOND,SECOND))
        assertEquals(SurveyPhase.READY,surveyPhase(evidenceFix(1),2*SECOND,SECOND))
        assertEquals(SurveyPhase.LOST,surveyPhase(evidenceFix(1),7*SECOND,SECOND))
        assertEquals(SurveyPhase.POOR,surveyPhase(evidenceFix(1,flags="SUSPICIOUS"),2*SECOND,SECOND))
        assertEquals(SurveyPhase.DISABLED,surveyPhase(evidenceFix(1),2*SECOND,SECOND,true))
    }
    @Test fun alertGateWaitsForSustainedProblemAndLimitsFlapping() {
        val gate = AlertGate()
        assertTrue(gate.offer(SurveyPhase.READY,0))
        assertFalse(gate.offer(SurveyPhase.POOR,SECOND))
        assertFalse(gate.offer(SurveyPhase.POOR,6*SECOND)) // cooldown
        assertTrue(gate.offer(SurveyPhase.POOR,30*SECOND))
        assertFalse(gate.offer(SurveyPhase.POOR,60*SECOND)) // no repeat for unchanged state
        assertTrue(gate.offer(SurveyPhase.READY,61*SECOND))
    }
    @Test fun initialWaitReminderIsNotReadiness() {
        val gate = AlertGate()
        assertFalse(gate.offer(SurveyPhase.WAITING,0))
        assertFalse(gate.offer(SurveyPhase.WAITING,29*SECOND))
        assertTrue(gate.offer(SurveyPhase.WAITING,30*SECOND))
        assertTrue(gate.offer(SurveyPhase.READY,31*SECOND)) // first readiness must not wait for reminder cooldown
    }
}
