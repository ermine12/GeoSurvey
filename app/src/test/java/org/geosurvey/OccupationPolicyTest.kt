package org.geosurvey

import org.junit.Assert.*
import org.junit.Test

class OccupationPolicyTest {
    private val rows=(1L..45L).map { evidenceFix(it) }
    @Test fun completeStationarySeriesProducesOnlyProvisionalEstimate() {
        val estimate=occupationEstimate(rows,0,45*SECOND,false,emptySet())
        assertNotNull(estimate.point);assertEquals(45,estimate.usedIds.size)
        assertTrue(estimate.reason.contains("not verified"))
    }
    @Test fun elapsedTimerCannotReplaceObservedCoverageOrAnInterruptedCollection() {
        assertNull(occupationEstimate(rows.take(10),0,45*SECOND,false,emptySet()).point)
        assertNull(occupationEstimate(rows,0,45*SECOND,true,emptySet()).point)
        assertNull(occupationEstimate(rows.filter { it.id !in 15..30 },0,45*SECOND,false,emptySet()).point)
    }
    @Test fun movementAndSeparatedSourcesCannotBecomeAStationaryPoint() {
        val moving=rows.map { it.copy(original=it.original.copy(speedMps=2f,speedAccuracyMps=.1f)) }
        assertNull(occupationEstimate(moving,0,45*SECOND,false,emptySet()).point)
        assertNull(occupationEstimate(rows.map { if(it.id%2==0L) it.copy(streamId=2) else it },0,45*SECOND,false,emptySet()).point)
        val drift=rows.map { it.copy(original=it.original.copy(longitude=42.0+it.id*.00002)) }
        assertNull(occupationEstimate(drift,0,45*SECOND,false,emptySet()).point)
    }
    @Test fun badRowsRemainUntouchedAndCannotEstablishCoverage() {
        assertNull(occupationEstimate(rows,0,45*SECOND,false,(10L..40L).toSet()).point)
        assertTrue(rows.all { it.flags.isEmpty() && it.original.longitude==42.0 })
    }
}
