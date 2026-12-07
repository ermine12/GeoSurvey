package org.geosurvey

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos

class WalkingPolicyTest {
    private fun at(id: Long, east: Double, north: Double=0.0): WalkFix {
        val degree=180/(Math.PI*6_371_008.8)
        return evidenceFix(id,lat=9.4+north*degree,lon=42+east*degree/cos(Math.toRadians(9.4)))
    }
    @Test fun startNeedsSustainedRecentEvidenceNotASingleFix() {
        val gate=StartReadiness()
        (1L..3L).forEach { gate.observe(evidenceFix(it),false);assertFalse(gate.ready(it*SECOND)) }
        gate.observe(evidenceFix(4),false)
        assertTrue(gate.ready(4*SECOND));assertTrue(gate.ready(7*SECOND))
        assertFalse(gate.ready(7*SECOND+1));assertFalse(gate.ready(3*SECOND))
        gate.observe(evidenceFix(5),true);assertFalse(gate.ready(5*SECOND))
    }
    @Test fun readinessResetsForGapInvalidReadingAndProviderChange() {
        listOf(evidenceFix(8),evidenceFix(5,radius=null),evidenceFix(5,stream=2),evidenceFix(5,flags="DUPLICATE")).forEach { last ->
            val gate=StartReadiness();(1L..4L).forEach { gate.observe(evidenceFix(it),false) }
            gate.observe(last,false);assertFalse(gate.ready(last.original.fixNs))
        }
    }
    @Test fun fastWalkingJumpGetsSeparateFlagsWithoutChangingOriginals() {
        val review=WalkingReview();val a=at(1,0.0);val b=at(2,20.0)
        assertTrue(review.observe(a).isEmpty())
        assertEquals(setOf(1L,2L),review.observe(b).filter { it.reason=="WALKING_JUMP" }.map { it.fixId }.toSet())
        assertEquals("",a.flags);assertEquals("",b.flags);assertEquals(42.0,a.original.longitude!!,0.0)
        assertArrayEquals(byteArrayOf(1,2,3),b.original.platformParcel)
    }
    @Test fun loopIsAReviewCueAndStraightWalkingIsNot() {
        val review=WalkingReview()
        val path=listOf(0.0 to 0.0,2.0 to 0.0,4.0 to 0.0,6.0 to 0.0,6.0 to 2.0,
            6.0 to 4.0,4.0 to 4.0,2.0 to 4.0,0.0 to 4.0,0.0 to 2.0,0.0 to 0.0)
        val flags=path.flatMapIndexed { index,p -> review.observe(at(index+1L,p.first,p.second)) }
        assertTrue(flags.any { it.reason=="POSSIBLE_LOOP" }) // A real loop can also be flagged.
        val straight=WalkingReview()
        (1L..40L).forEach { assertTrue(straight.observe(at(it,it.toDouble())).isEmpty()) }
    }
    @Test fun reviewNeverConnectsProvidersOrOutages() {
        val review=WalkingReview();review.observe(at(1,0.0))
        assertTrue(review.observe(at(2,100.0).copy(streamId=2)).isEmpty())
        assertTrue(review.observe(at(20,300.0)).isEmpty())
    }
    @Test fun walkingIntervalRequiresExplicitStartAndBothClocks() {
        val waiting=WalkingLeg(1,1,"GPS",SECOND)
        assertFalse(waiting.includes(evidenceFix(5)))
        val walking=waiting.copy(walkingStartNs=3*SECOND,endNs=6*SECOND)
        assertFalse(walking.includes(evidenceFix(2)));assertTrue(walking.includes(evidenceFix(3)))
        assertTrue(walking.includes(evidenceFix(6)));assertFalse(walking.includes(evidenceFix(7)))
        val late=evidenceFix(4).let { it.copy(original=it.original.copy(receiptNs=7*SECOND)) }
        assertFalse(walking.includes(late))
    }
    @Test fun locationNoticeShowsProblemsWithoutRepeatingBeginWalking() {
        val notice=LocationNotice()
        assertTrue(notice.update(SurveyPhase.READY,0).contains("Checking"))
        assertEquals("Location updates are arriving.",notice.update(SurveyPhase.READY,3*SECOND))
        assertTrue(notice.update(SurveyPhase.LOST,4*SECOND).contains("Checking"))
        assertTrue(notice.update(SurveyPhase.LOST,7*SECOND).contains("unavailable"))
        assertTrue(notice.update(SurveyPhase.READY,8*SECOND).contains("Checking"))
        assertEquals("Location updates are arriving.",notice.update(SurveyPhase.READY,11*SECOND))
        assertTrue(notice.update(SurveyPhase.DISABLED,12*SECOND).contains("off"))
        assertTrue(notice.update(SurveyPhase.READY,13*SECOND).contains("Checking"))
        assertEquals("Location updates are arriving.",notice.update(SurveyPhase.READY,16*SECOND))
        assertTrue(notice.update(SurveyPhase.LOST,17*SECOND).contains("Checking"))
        assertTrue(notice.update(SurveyPhase.READY,18*SECOND).contains("Checking"))
        assertTrue(notice.update(SurveyPhase.READY,20*SECOND).contains("Checking"))
        assertEquals("Location updates are arriving.",notice.update(SurveyPhase.READY,21*SECOND))
    }
    @Test fun quietRecoveryDoesNotSuppressTheFirstWalkingProblemAlert() {
        val gate=AlertGate()
        assertFalse(gate.offer(SurveyPhase.READY,0,announceReady=false))
        assertFalse(gate.offer(SurveyPhase.LOST,SECOND,announceReady=false))
        assertTrue(gate.offer(SurveyPhase.LOST,6*SECOND,announceReady=false))
        assertFalse(gate.offer(SurveyPhase.READY,7*SECOND,announceReady=false))
        assertFalse(gate.offer(SurveyPhase.LOST,8*SECOND,announceReady=false))
        assertFalse(gate.offer(SurveyPhase.LOST,13*SECOND,announceReady=false))
        assertTrue(gate.offer(SurveyPhase.LOST,36*SECOND,announceReady=false))
    }
}
