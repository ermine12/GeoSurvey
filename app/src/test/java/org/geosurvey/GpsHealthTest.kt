package org.geosurvey

import org.junit.Assert.*
import org.junit.Test

class GpsHealthTest {
    private val good = HealthInput(collecting = true, nowNs = 20 * SECOND, startNs = 10 * SECOND,
        fixNs = 19 * SECOND, radius = 8f, valid = true, hadFreshFix = true)

    @Test fun readinessRequiresActualFreshSuitableObservation() {
        assertEquals("Ready to survey", locationHealth(good).title)
        assertEquals("Acquiring location", locationHealth(good.copy(fixNs = null, hadFreshFix = false)).title)
        assertEquals("GPS signal lost", locationHealth(good.copy(fixNs = 14 * SECOND)).title)
        assertEquals("Acquiring location", locationHealth(good.copy(fixNs = 9 * SECOND, hadFreshFix = false)).title)
        assertEquals("Location not being checked", locationHealth(good.copy(collecting = false)).title)
    }

    @Test fun suspiciousFreshAndMissingOrInvalidRadiusNeverReady() {
        assertEquals("Poor location quality", locationHealth(good.copy(flagged = true)).title)
        assertEquals("Poor location quality", locationHealth(good.copy(valid = false)).title)
        listOf(null, Float.NaN, Float.POSITIVE_INFINITY, -1f, 25.1f).forEach {
            assertEquals("Poor location quality", locationHealth(good.copy(radius = it)).title)
        }
        assertEquals("Ready to survey", locationHealth(good.copy(radius = 25f)).title)
    }

    @Test fun blockersOverrideGoodReception() {
        assertEquals("Permission required", locationHealth(good.copy(precise = false)).title)
        assertEquals("Location disabled", locationHealth(good.copy(enabled = false)).title)
        assertEquals("Recording interrupted", locationHealth(good.copy(interrupted = true)).title)
        assertEquals("Unable to save data", locationHealth(good.copy(saveFailed = true)).title)
        assertEquals("Unable to save data", locationHealth(good.copy(saveFailed = true, interrupted = true)).title)
    }

    @Test fun freshnessBoundaryAndFutureTimesAreNotRoundedIntoReady() {
        assertEquals("Ready to survey", locationHealth(good.copy(fixNs = 15 * SECOND)).title)
        assertEquals("GPS signal lost", locationHealth(good.copy(fixNs = 15 * SECOND - 1)).title)
        assertEquals("GPS signal lost", locationHealth(good.copy(fixNs = 21 * SECOND)).title)
    }

    @Test fun countdownUsesElapsedTimeAndClampsAtBothEnds() {
        assertEquals(60, secondsRemaining(SECOND, SECOND))
        assertEquals(60, secondsRemaining(SECOND, 0))
        assertEquals(1, secondsRemaining(SECOND, 60 * SECOND))
        assertEquals(0, secondsRemaining(SECOND, 61 * SECOND))
        assertEquals(0, secondsRemaining(SECOND, 100 * SECOND))
    }

    @Test fun finishedCheckNeverClaimsCurrentReadinessOrHardwareFailure() {
        assertEquals("No position saved in this check", checkReport("Completed", 0, true).title)
        assertTrue(checkReport("Completed", 30, true).explanation.contains("does not verify"))
        assertEquals("Check interrupted", checkReport("Running", 5, false).title)
        assertEquals("Check ended early", checkReport("Stopped", 5, true).title)
        assertEquals("Check ended early", checkReport("Interrupted", 0, true).title)
    }

    @Test fun warningsExplainImpactAndNextAction() {
        listOf(good, good.copy(precise = false), good.copy(enabled = false),
            good.copy(interrupted = true), good.copy(saveFailed = true), good.copy(flagged = true),
            good.copy(fixNs = null), good.copy(collecting = false)).forEach {
            val result = locationHealth(it)
            assertTrue(result.explanation.isNotBlank())
            assertTrue(result.action.isNotBlank())
        }
    }
}
