package org.geosurvey.walkway
import org.junit.Test
import org.junit.Assert.*
class PositionPolicyTest {
 private fun fix(ns:Long,r:Double=3.0)=NavFix(GeoPoint(9.42,42.03),ns,r)
 @Test fun immediatelyAcceptsAfterGapAndWorseRadius(){val s=PositionSelector();assertTrue(s.consider(fix(1),1).accepted);assertTrue(s.consider(fix(9000000000,50.0),9000000000).accepted)}
 @Test fun rejectsInvalidOldAndRepeated(){val s=PositionSelector();val f=fix(10);assertTrue(s.consider(f,10).accepted);assertFalse(s.consider(f,10).accepted);assertFalse(s.consider(fix(20,51.0),20).accepted);assertFalse(s.consider(fix(30),5000000031).accepted);assertFalse(s.consider(fix(40).copy(point=GeoPoint(Double.NaN,0.0)),40).accepted);assertEquals(f,s.selected)}
}