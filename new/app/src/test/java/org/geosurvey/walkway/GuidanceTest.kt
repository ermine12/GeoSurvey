package org.geosurvey.walkway

import org.junit.Assert.*
import org.junit.Test

class GuidanceTest {
    private val route=Route(listOf(GeoPoint(0.0,0.0),GeoPoint(.0009,0.0)))
    private val now=20_000_000_000L
    private fun fix(lat:Double=.00045,lon:Double=0.0,accuracy:Double?=5.0,ns:Long=now,flags:String="") = NavFix(GeoPoint(lat,lon),ns,accuracy,flags)
    @Test fun bothDirectionsUseOppositeEnds() {
        val nearA=fix(.0001)
        assertTrue(guidance(route,nearA,now,true).remaining!!>80)
        assertTrue(guidance(route,nearA,now,false).remaining!!<12)
        assertEquals("north",route.direction(30.0,true));assertEquals("south",route.direction(30.0,false))
    }
    @Test fun noPositionMeansNoDirectionOrDistance() {
        val cue=guidance(route,null,now,true);assertEquals(GuideKind.WAITING,cue.kind);assertNull(cue.remaining)
    }
    @Test fun staleAndFuturePositionsCannotGuide() {
        assertEquals(GuideKind.LOST,guidance(route,fix(ns=now-6_000_000_000),now,true).kind)
        assertEquals(GuideKind.UNCERTAIN,guidance(route,fix(ns=now+1),now,true).kind)
    }
    @Test fun missingInvalidAndPoorAccuracyCannotGuide() {
        listOf(null,0.0,-1.0,Double.NaN,Double.POSITIVE_INFINITY,21.0).forEach {
            assertEquals(GuideKind.UNCERTAIN,guidance(route,fix(accuracy=it),now,true).kind)
        }
    }
    @Test fun suspiciousOrInvalidPositionCannotGuide() {
        assertEquals(GuideKind.UNCERTAIN,guidance(route,fix(flags="MOCK"),now,true).kind)
        assertEquals(GuideKind.UNCERTAIN,guidance(route,fix(lat=Double.NaN),now,true).kind)
    }
    @Test fun noRouteInventedOutsideMappedPath() {
        val cue=guidance(route,fix(lon=.001),now,true)
        assertEquals(GuideKind.OUTSIDE,cue.kind);assertNull(cue.remaining);assertNull(cue.along)
    }
    @Test fun uncertaintyDoesNotExpandCorridorIndefinitely() {
        assertEquals(GuideKind.UNCERTAIN,guidance(route,fix(lon=.001,accuracy=200.0),now,true).kind)
    }
    @Test fun nearEndpointIsNotAutomaticArrival() {
        val cue=guidance(route,fix(.00089),now,true)
        assertEquals(GuideKind.NEAR_END,cue.kind);assertTrue(cue.advice.contains("Check"))
        assertEquals(GuideKind.FOLLOW,guidance(route,fix(.00089,accuracy=15.0),now,true).kind)
    }
    @Test fun projectionDoesNotChangeOriginalPosition() {
        val f=fix(lon=.00005);val p=route.project(f.point)
        assertEquals(.00005,f.point.lon,0.0);assertEquals(5.56,p.distance,.02);assertEquals(50.04,p.along,.02)
    }
    @Test fun duplicateVerticesAndClampedEndsAreHandled() {
        val r=Route(listOf(GeoPoint(0.0,0.0),GeoPoint(0.0,0.0),GeoPoint(.0009,0.0)))
        assertEquals(0.0,r.project(GeoPoint(-.0001,0.0)).along,0.0)
        assertEquals(r.length,r.project(GeoPoint(.002,0.0)).along,.001)
        assertEquals(r.plane.last(),r.at(999.0))
    }
    @Test fun wrongWayNeedsSustainedMovementAndResetsAfterGap() {
        val p=ProgressWatch()
        assertFalse(p.away(0,20.0));assertFalse(p.away(2_000_000_000,25.0))
        assertFalse(p.away(4_000_000_000,30.0));assertTrue(p.away(6_000_000_000,36.0))
        assertFalse(p.away(20_000_000_000,55.0))
    }
    @Test fun jitterTowardDestinationDoesNotTriggerWrongWay() {
        val p=ProgressWatch()
        listOf(50.0,49.0,51.0,45.0,44.0,42.0,40.0).forEachIndexed {i,d -> assertFalse(p.away(i*1_000_000_000L,d)) }
    }
}
