package org.geosurvey

import org.junit.Assert.*
import org.junit.Test

class RecordingPolicyTest {
    private val t = 50 * SECOND
    private val a = Sample(t, Point(9.4, 42.0), null, null, false)

    @Test fun selectionDoesNotSubstituteStreams() {
        assertEquals(listOf("GPS"), PositionMode.GPS.sources)
        assertEquals(listOf("FUSED"), PositionMode.FUSED.sources)
        assertEquals(listOf("GPS","FUSED"), PositionMode.BOTH.sources)
    }
    @Test fun freshnessUsesMeasurementAndSegmentClocks() {
        assertTrue(isRecent(t,t + FRESH_WINDOW,t))
        assertFalse(isRecent(t,t + FRESH_WINDOW + 1,t))
        assertFalse(isRecent(t,t,t + 1))
        assertFalse(isRecent(t + 1,t,t))
    }
    @Test fun repeatedAndOutOfOrderCanCoexist() {
        val q = assess(a,a.copy(ns = t + 1),true,t + 2,t,false)
        assertTrue(q.flags.containsAll(listOf("DUPLICATE","OUT_OF_ORDER")))
        assertFalse(q.fresh)
    }
    @Test fun stopBoundaryAndMockArePreserved() {
        val q = assess(a.copy(mock = true),null,false,t,t,true)
        assertEquals(listOf("MOCK","AFTER_BOUNDARY"),q.flags)
        assertFalse(q.fresh)
    }
    @Test fun marksJumpButRetainsFreshTemporalEvidence() {
        val q = assess(a.copy(ns = t + SECOND, point = Point(9.41,42.0)),a,false,t + SECOND,t,false)
        assertTrue("SUSPICIOUS_JUMP" in q.flags)
        assertTrue(q.fresh)
    }
    @Test fun missingAccuracyIsDifferentFromInvalidPosition() {
        assertTrue(assess(a,null,false,t,t,false).fresh)
        val invalid = assess(a.copy(point = Point(Double.NaN,42.0)),null,false,t,t,false)
        assertFalse(invalid.fresh)
        assertTrue("SUSPICIOUS" in invalid.flags)
    }
    @Test fun onlyPausedAndInterruptedCanResume() {
        assertEquals(setOf(SessionState.Paused, SessionState.Interrupted), SessionState.entries.filter(::canResume).toSet())
    }
    @Test fun pendingAndFailedArePartOfReceivedCount() {
        assertEquals(8L, Counts(committed=4,pending=3,failed=1).received)
    }
    @Test fun independentReferenceDistanceUsesMetres() {
        assertEquals(111.195,Point(0.0,0.0).distance(Point(0.0,.001)),.01)
        assertEquals(0.0,a.point.distance(a.point),0.0)
    }
}
