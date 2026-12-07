package org.geosurvey

import android.Manifest
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=SurveyApplication::class)
class RecorderReliabilityTest {
    private class Fixture: AutoCloseable {
        val app=RuntimeEnvironment.getApplication()
        val db=SurveyDatabase.get(app)
        val reader=Executors.newSingleThreadExecutor()
        lateinit var deliver:(String,List<Location>)->Unit
        lateinit var failure:(String,String)->Unit
        val engine: RecordingEngine
        init {
            shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)
            shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager).setProviderEnabled("gps",true)
            engine=RecordingEngine(app) { _,_,fixes,status,_,failed ->
                deliver=fixes;failure=failed
                object: RecordingSubscription {
                    override fun start(mode: PositionMode) { mode.sources.forEach { status(it,"Listening") } }
                    override fun close() {}
                }
            }
        }
        fun query(sql: String)=reader.submit(Callable { db.openHelper.readableDatabase.query(sql).use { it.moveToFirst();it.getLong(0) } }).get(8,TimeUnit.SECONDS)
        fun await(label: String,predicate: ()->Boolean) { val end=System.nanoTime()+TimeUnit.SECONDS.toNanos(12)
            while(!predicate()) { check(System.nanoTime()<end) { "$label ${engine.error.value}" };Thread.sleep(10) } }
        fun begin(mode: PositionMode) { engine.begin(this,null,mode,null) {};await("subscription") { query("SELECT COUNT(*) FROM TrackStream WHERE status='Listening'")==mode.sources.size.toLong() } }
        fun fix()=Location("gps").apply { latitude=9.4;longitude=42.0;accuracy=5f;time=System.currentTimeMillis();elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos() }
        override fun close() { engine.finish(1,false);reader.shutdown() }
    }
    @Test fun oneFailedProviderDoesNotStopTheOtherAndBothFailuresInterrupt()=Fixture().use { f ->
        f.begin(PositionMode.BOTH);f.failure("FUSED","injected registration failure")
        f.await("failure saved") { f.query("SELECT COUNT(*) FROM TrackStream WHERE status LIKE 'Failed:%'")==1L }
        assertEquals(1L,f.query("SELECT COUNT(*) FROM Walk WHERE state='Recording'"))
        f.deliver("GPS",listOf(f.fix()))
        f.await("GPS survives") { f.query("SELECT COUNT(*) FROM WalkFix")==1L }
        assertNull(f.engine.error.value);assertNotNull(f.engine.providerWarning.value)
        assertEquals("GPS",f.engine.walkingStatus.value.primarySource)
        f.failure("GPS","second injected failure")
        f.await("interruption") { f.query("SELECT COUNT(*) FROM Walk WHERE state='Interrupted'")==1L }
    }
    @Test fun slowWriterRetainsCopiedInputsAndCountsPendingAtReceipt()=Fixture().use { f ->
        f.begin(PositionMode.GPS)
        val locked=CountDownLatch(1);val release=CountDownLatch(1)
        val blocker=Executors.newSingleThreadExecutor()
        try {
            val held=blocker.submit { f.db.runInTransaction { locked.countDown();check(release.await(10,TimeUnit.SECONDS)) } }
            assertTrue(locked.await(5,TimeUnit.SECONDS))
            val first=f.fix();f.deliver("GPS",listOf(first));first.longitude=43.0
            f.deliver("GPS",listOf(f.fix(),f.fix()))
            assertEquals(3L,f.engine.counts.value.values.sumOf { it.pending })
            f.engine.finish(1,false)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            f.deliver("GPS",listOf(f.fix()))
            release.countDown();held.get(8,TimeUnit.SECONDS)
            f.await("all originals") { f.query("SELECT COUNT(*) FROM WalkFix")==4L }
            f.await("pending drained") { f.engine.counts.value.values.sumOf { it.pending }==0L }
            assertEquals(4L,f.query("SELECT COUNT(*) FROM WalkFix WHERE longitude=42.0"))
            assertEquals(1L,f.query("SELECT COUNT(*) FROM WalkFix WHERE flags LIKE '%AFTER_BOUNDARY%'"))
            assertEquals(4L,f.engine.counts.value.values.sumOf { it.committed })
        } finally { release.countDown();blocker.shutdownNow() }
    }
    @Test fun pauseEndsPlaceCollectionAndDelayedTimerCannotApproveIt()=Fixture().use { f ->
        f.begin(PositionMode.GPS)
        var rows=0L
        fun deliver() {
            ShadowSystemClock.advanceBy(Duration.ofMillis(1100));f.deliver("GPS",listOf(f.fix()));rows++
            f.await("fix") { f.query("SELECT COUNT(*) FROM WalkFix")==rows }
        }
        repeat(4) { deliver() };f.await("ready") { f.engine.walkingStatus.value.canStart }
        f.engine.startWalking(1);f.await("walking") { !f.engine.walkingStatus.value.preparing }
        f.engine.place("Test entrance","Entrance","",null,true)
        f.await("collection") { f.query("SELECT COUNT(*) FROM Place WHERE occupationStartNs IS NOT NULL")==1L }
        repeat(12) { deliver() }
        f.engine.finish(1,true)
        f.await("paused") { f.query("SELECT COUNT(*) FROM Walk WHERE state='Paused'")==1L }
        assertEquals(1L,f.query("SELECT COUNT(*) FROM Place WHERE occupationEndNs>0 AND needsRevisit=1"))
        assertTrue(f.query("SELECT COUNT(*) FROM PlaceFix")>=12L)
        val end=f.query("SELECT occupationEndNs FROM Place")
        ShadowSystemClock.advanceBy(Duration.ofSeconds(50))
        f.engine.note(1,"after collection deadline")
        f.await("timer barrier") { f.query("SELECT COUNT(*) FROM WalkEvent WHERE kind='User note'")==1L }
        assertEquals(end,f.query("SELECT occupationEndNs FROM Place"))
        assertEquals(1L,f.query("SELECT needsRevisit FROM Place"))
    }
    @Test fun rejectedOriginalWriteInterruptsAndPreservesTheCommittedPrefix()=Fixture().use { f ->
        f.begin(PositionMode.GPS);f.deliver("GPS",listOf(f.fix()))
        f.await("first commit") { f.query("SELECT COUNT(*) FROM WalkFix")==1L }
        f.reader.submit { f.db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_original BEFORE INSERT ON WalkFix BEGIN SELECT RAISE(FAIL,'injected storage failure'); END") }.get(8,TimeUnit.SECONDS)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1));f.deliver("GPS",listOf(f.fix()))
        f.await("interrupted") { f.query("SELECT COUNT(*) FROM Walk WHERE state='Interrupted'")==1L }
        f.await("count settled") { f.engine.counts.value.values.sumOf { it.pending }==0L }
        assertEquals(1L,f.query("SELECT COUNT(*) FROM WalkFix"))
        assertEquals(1L,f.engine.counts.value.values.sumOf { it.committed })
        assertEquals(1L,f.engine.counts.value.values.sumOf { it.failed })
        assertNotNull(f.engine.error.value)
    }
}
