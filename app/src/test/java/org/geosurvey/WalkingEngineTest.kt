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
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],manifest=Config.NONE,application=SurveyApplication::class)
class WalkingEngineTest {
    @Test fun preparationUserStartSectionsAndResumeKeepAllOriginals() {
        val app=RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager=app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(manager).setProviderEnabled("gps",true)
        val db=SurveyDatabase.get(app);val reader=Executors.newSingleThreadExecutor()
        val engine=RecordingEngine.get(app);val owner=Any()
        fun query(sql: String): Long=reader.submit(Callable {
            db.openHelper.readableDatabase.query(sql).use { if(it.moveToFirst()) it.getLong(0) else -1L }
        }).get(8,TimeUnit.SECONDS)
        fun await(label: String,predicate: ()->Boolean) {
            val limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(15)
            while(!predicate()) { check(System.nanoTime()<limit) { "$label: ${engine.error.value}; ${engine.walkingStatus.value}" };Thread.sleep(20) }
        }
        var count=0L
        fun fix() {
            ShadowSystemClock.advanceBy(Duration.ofMillis(1100))
            shadowOf(manager).simulateLocation(Location("gps").apply {
                latitude=9.4;longitude=42.0;accuracy=5f;time=System.currentTimeMillis()
                elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()
            })
            count++;await("saved fix") { query("SELECT COUNT(*) FROM WalkFix")==count }
        }
        try {
            engine.begin(owner,null,PositionMode.GPS,null) {}
            await("subscription") { query("SELECT COUNT(*) FROM TrackStream WHERE status='Listening'")==1L }
            val id=query("SELECT id FROM Walk")
            engine.startWalking(id)
            await("start refused") { engine.fieldMessage.value?.contains("Stay here")==true }
            assertEquals(1L,query("SELECT COUNT(*) FROM WalkingLeg WHERE walkingStartNs IS NULL"))
            repeat(4) { fix() }
            await("ready") { engine.walkingStatus.value.canStart }
            assertEquals(0L,query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Walking started'"))
            ShadowSystemClock.advanceBy(Duration.ofMillis(100))
            engine.startWalking(id)
            await("user start") { !engine.walkingStatus.value.preparing }
            engine.startWalking(id)
            engine.section("Shortcut")
            await("section start") { query("SELECT COUNT(*) FROM PathSection WHERE state='Open'")==1L }
            fix();engine.section("Shortcut")
            await("section end") { query("SELECT COUNT(*) FROM PathSection WHERE state='Completed' AND endFixId IS NOT NULL")==1L }
            assertEquals(1L,query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Walking started'"))
            assertEquals(4L,query("SELECT COUNT(*) FROM WalkFix f JOIN WalkingLeg l ON l.walkId=1 WHERE f.fixNs<l.walkingStartNs"))
            engine.section("Stairs")
            await("stairs start") { query("SELECT COUNT(*) FROM PathSection WHERE state='Open'")==1L }
            engine.finish(id,true)
            await("paused") { query("SELECT COUNT(*) FROM Walk WHERE state='Paused'")==1L }
            assertEquals(1L,query("SELECT COUNT(*) FROM PathSection WHERE state='Unfinished' AND endNs IS NULL AND endFixId IS NULL"))
            engine.begin(owner,id,PositionMode.FUSED,null) {}
            await("resume preparation") { query("SELECT COUNT(*) FROM WalkingLeg WHERE segment=2 AND walkingStartNs IS NULL")==1L }
            assertEquals(5L,query("SELECT COUNT(*) FROM WalkFix"))
            engine.finish(id,false)
            await("stopped") { query("SELECT COUNT(*) FROM Walk WHERE state='Stopped'")==1L }
            assertNull(engine.error.value)
        } finally { reader.shutdownNow() }
    }
}
