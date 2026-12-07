package org.geosurvey.walkway

import org.junit.Assert.*
import org.junit.Test

class PathProgressTest {
    private val route=Route(listOf(GeoPoint(0.0,0.0),GeoPoint(.0009,0.0)))
    private fun fix(second: Long,lat: Double=.0004,lon: Double=0.0,accuracy: Double?=5.0,flags: String="")=
        NavFix(GeoPoint(lat,lon),second*1_000_000_000,accuracy,flags)
    @Test fun currentPositionDoesNotRequireBeingOnAPathOrHavingGuidanceQuality() {
        val f=fix(10,lon=.01,accuracy=100.0)
        assertTrue(currentPosition(f,f.ns))
        assertEquals(GuideKind.UNCERTAIN,guidance(route,f,f.ns,true).kind)
        assertNull(PathProgress().update(route,f,f.ns))
        assertFalse(currentPosition(f,f.ns+5_000_000_001))
        assertFalse(currentPosition(f,f.ns-1))
        assertFalse(currentPosition(f.copy(flags="MOCK"),f.ns))
        assertFalse(currentPosition(f.copy(accuracy=null),f.ns))
    }
    @Test fun needsThreeDistinctFixesAndRetainsOriginalOffLineCoordinate() {
        val p=PathProgress()
        val f=fix(10,lon=.00004)
        assertNull(p.update(route,f,f.ns))
        assertNull(p.update(route,f,f.ns+1_000_000_000))
        assertNull(p.update(route,fix(11,lon=.00004),11_000_000_000))
        val result=p.update(route,fix(12,lon=.00004),12_000_000_000)
        assertEquals(44.48,result!!,.02)
        assertEquals(.00004,f.point.lon,0.0)
    }
    @Test fun gapsPoorFixesAndLargeJumpsRequireNewEvidence() {
        val p=PathProgress()
        fun feed(f: NavFix)=p.update(route,f,f.ns)
        feed(fix(10));feed(fix(11));assertNotNull(feed(fix(12)))
        assertNull(feed(fix(20)))
        feed(fix(21));assertNotNull(feed(fix(22)))
        assertNull(feed(fix(23,accuracy=30.0)))
        assertNull(feed(fix(24)));feed(fix(25));assertNotNull(feed(fix(26)))
        assertNull(feed(fix(27,lat=.00085)))
        assertNull(feed(fix(28,lat=.00085)))
        assertNotNull(feed(fix(29,lat=.00085)))
    }
    @Test fun nearbyParallelLegsAreAmbiguousRatherThanAnInventedSwitch() {
        val loop=Route(listOf(GeoPoint(0.0,0.0),GeoPoint(.0009,0.0),GeoPoint(.0009,.00005),GeoPoint(0.0,.00005)))
        val p=PathProgress()
        (10L..20L).forEach { val f=fix(it,lon=.000025);assertNull(p.update(loop,f,f.ns)) }
    }
    @Test fun outsideMissingAccuracyAndFlaggedEvidenceNeverProduceProgress() {
        val p=PathProgress()
        listOf(fix(10,lon=.001),fix(11,accuracy=null),fix(12,flags="STALE")).forEach { assertNull(p.update(route,it,it.ns)) }
    }
    @Test fun rapidCallbacksAndRepeatedTicksCannotBypassTwoSecondConfirmation() {
        val p=PathProgress();val first=fix(10)
        assertNull(p.update(route,first,first.ns))
        val second=first.copy(ns=first.ns+100_000_000)
        val third=first.copy(ns=first.ns+200_000_000)
        assertNull(p.update(route,second,second.ns));assertNull(p.update(route,third,third.ns))
        assertNull(p.update(route,third,third.ns+2_000_000_000))
        assertNotNull(p.update(route,fix(12),12_000_000_000))
    }

}
