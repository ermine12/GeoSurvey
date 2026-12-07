package org.geosurvey.walkway

import org.junit.Assert.*
import org.junit.Test

class PositionPolicyTest {
    private fun fix(second: Long,metres: Double=0.0,radius: Double=4.0,source: String="GPS")=
        NavFix(GeoPoint(9.4,42.0+metres/109700),second*1_000_000_000L,radius,source=source,observationId=second)
    @Test fun internetNeedsValidationAndStableTime() {
        val gate=InternetGate()
        gate.observe("wifi",false,0);assertFalse(gate.usable(10_000_000_000))
        gate.observe("wifi",true,10_000_000_000);assertFalse(gate.usable(12_000_000_000));assertTrue(gate.usable(13_000_000_000))
        gate.observe(null,false,14_000_000_000);assertFalse(gate.usable(14_000_000_000))
    }
    @Test fun flappingConnectionWaitsBeforeResuming() {
        val gate=InternetGate()
        gate.observe("wifi",true,0);assertTrue(gate.usable(3_000_000_000))
        gate.observe(null,false,4_000_000_000);gate.observe("cell",true,5_000_000_000)
        assertFalse(gate.usable(8_000_000_000));assertFalse(gate.usable(19_000_000_000));assertTrue(gate.usable(20_000_000_000))
    }
    @Test fun badAndLateReadingsNeverReplaceSelectedButHaveReasons() {
        val selector=PositionSelector();val a=fix(1)
        assertTrue(selector.consider(a,a.ns).accepted)
        for(b in listOf(fix(2,radius=100.0),fix(2).copy(flags="MOCK"),fix(2).copy(accuracy=null),fix(2).copy(accuracy=Double.NaN),fix(3))) {
            assertFalse(selector.consider(b,2_000_000_000).accepted);assertEquals(a,selector.selected)
        }
        assertFalse(selector.consider(a,a.ns).accepted)
    }
    @Test fun largeJumpNeedsThreeDistinctConsistentObservationsAndIsNotAveraged() {
        val s=PositionSelector();s.consider(fix(1),1_000_000_000)
        val b=fix(2,80.0)
        assertFalse(s.consider(b,b.ns).accepted)
        repeat(4) {assertFalse(s.consider(b,b.ns).accepted)}
        assertFalse(s.consider(fix(3,81.0),3_000_000_000).accepted)
        val final=fix(4,82.0);assertTrue(s.consider(final,final.ns).accepted);assertEquals(final,s.selected)
    }
    @Test fun recentPoorAccuracyAndEquivalentSourceDoNotPushAsideBetterReading() {
        val s=PositionSelector();val a=fix(1);s.consider(a,a.ns)
        assertEquals("WORSE_THAN_RECENT_SELECTED",s.consider(fix(2,radius=20.0),2_000_000_000).reason)
        assertEquals("KEEPING_CURRENT_SOURCE",s.consider(fix(2,source="ASSISTED"),2_000_000_000).reason)
        val good=fix(2,radius=2.0,source="ASSISTED")
        assertTrue(s.consider(good,good.ns).accepted);assertEquals(good,s.selected)
    }
    @Test fun fallbackRemovesAssistedFixAndUsesFreshOriginalGpsOnly() {
        val s=PositionSelector();s.consider(fix(1),1_000_000_000)
        s.consider(fix(2,radius=2.0,source="ASSISTED"),2_000_000_000)
        assertEquals("ASSISTED",s.selected!!.source)
        val fallback=s.removeAssisted(2_000_000_000)
        assertEquals("GPS",fallback.selected!!.source);assertEquals(fix(1),fallback.selected)
        s.consider(fix(3,radius=2.0,source="ASSISTED"),3_000_000_000)
        assertNull(s.removeAssisted(20_000_000_000).selected)
    }
    @Test fun gapRequiresConfirmationAndOutageDoesNotCreateCoordinates() {
        val s=PositionSelector();val a=fix(1);s.consider(a,a.ns)
        assertFalse(currentPosition(s.selected,10_000_000_000))
        assertFalse(s.consider(fix(10,10.0),10_000_000_000).accepted)
        assertFalse(s.consider(fix(11,11.0),11_000_000_000).accepted)
        assertTrue(s.consider(fix(12,12.0),12_000_000_000).accepted)
    }
}
