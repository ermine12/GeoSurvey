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
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = SurveyApplication::class)
class RecordingEngineTest {
    @Test fun recordsGpsPausesRecoversAndRetainsRowsAcrossSegments() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val manager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        shadowOf(manager).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val database = SurveyDatabase.get(app)
        val reader = Executors.newSingleThreadExecutor()
        val owner = Any()
        val engine = RecordingEngine.get(app)
        fun query(sql: String): Long = reader.submit(Callable {
            database.openHelper.readableDatabase.query(sql).use { if (it.moveToFirst()) it.getLong(0) else -1L }
        }).get(8, TimeUnit.SECONDS)
        fun await(description: String, predicate: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            while (!predicate()) {
                check(System.nanoTime() < deadline) { "$description: ${engine.error.value}" }
                Thread.sleep(20)
            }
        }
        fun state(value: String) = query("SELECT COUNT(*) FROM Walk WHERE state='$value'") == 1L
        try {
            engine.begin(owner, null, PositionMode.GPS, null) {}
            await("GPS subscription") { query("SELECT COUNT(*) FROM TrackStream WHERE status='Listening'") == 1L }
            val id = query("SELECT id FROM Walk")
            val fix = Location("gps").apply {
                latitude = 9.4; longitude = 42.0; time = 123456
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            }
            shadowOf(manager).simulateLocation(fix)
            await("First commit") { query("SELECT COUNT(*) FROM WalkFix") == 1L }
            assertEquals(1L,query("SELECT COUNT(*) FROM WalkFix WHERE reportedRadiusM IS NULL AND utcMs=123456 AND longitude=42.0"))
            await("Timing evidence") { query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Observation timing'") == 1L }
            assertEquals(1L,query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Start timing'"))
            engine.mark("Junction")
            await("Mark evidence") { query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Feature mark'") == 1L }
            assertEquals(1L,query("SELECT COUNT(*) FROM FieldMark WHERE needsRevisit=1 AND latitude IS NULL"))
            engine.note(id,"Call ended; phone held to ear",2)
            await("Retrospective event") { query("SELECT COUNT(*) FROM WalkEvent WHERE kind='User note'") == 1L }
            // A failed secondary diagnostic write must not undo or miscount a successful observation.
            reader.submit { database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER reject_timing BEFORE INSERT ON WalkEvent WHEN NEW.kind='Observation timing' BEGIN SELECT RAISE(FAIL, 'diagnostic disk failure'); END")
            }.get(8,TimeUnit.SECONDS)
            shadowOf(manager).simulateLocation(Location(fix).apply {
                // Simulated provider enforces the one-second request interval before delivery.
                elapsedRealtimeNanos = fix.elapsedRealtimeNanos + 2*SECOND
                time = fix.time + 2000
            })
            await("Second original committed") { query("SELECT COUNT(*) FROM WalkFix") == 2L }
            await("Diagnostic warning") { engine.diagnosticWarning.value != null }
            assertEquals(2L,query("SELECT committed FROM TrackStream"))
            assertEquals(0L,query("SELECT failed FROM TrackStream"))
            assertEquals(2L,engine.counts.value.values.sumOf { it.committed })
            assertEquals(0L,engine.counts.value.values.sumOf { it.failed })
            assertNull(engine.error.value)
            engine.finish(id,true)
            await("Pause") { state("Paused") }
            engine.begin(owner,id,PositionMode.FUSED,null) {} // persisted GPS mode wins
            await("Resume") { query("SELECT COUNT(*) FROM TrackStream WHERE source='GPS' AND status='Listening'") == 2L }
            engine.detached(owner)
            await("Service interruption") { state("Interrupted") }
            engine.begin(owner,id,PositionMode.GPS,null) {}
            await("Recovery") { query("SELECT segment FROM Walk") == 3L }
            engine.finish(id,false)
            await("Stop") { state("Stopped") }
            assertEquals(2L,query("SELECT COUNT(*) FROM WalkFix"))
            assertEquals(1L,query("SELECT uncertainTail FROM Walk"))
            assertEquals(1L,query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Paused'"))
            assertEquals(1L,query("SELECT COUNT(*) FROM WalkEvent WHERE kind='Interrupted'"))
            assertNull(engine.error.value)
        } finally { reader.shutdownNow() }
    }

    @Test fun startupMarksPreviouslyRecordingSessionInterrupted() {
        val app = RuntimeEnvironment.getApplication()
        val database = SurveyDatabase.get(app)
        val reader = Executors.newSingleThreadExecutor()
        try {
            reader.submit {
                database.recording().insert(Walk(mode = "BOTH", state = "Recording", segment = 2,
                    openedMs = 1234, inventory = "prior process", build = "fixture",
                    controlLat = null, controlLon = null, controlNote = null))
            }.get(8,TimeUnit.SECONDS)
            RecordingEngine.get(app)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            while (true) {
                val row = reader.submit(Callable { database.recording().current()!! }).get()
                if (row.state == "Interrupted") {
                    assertTrue(row.uncertainTail)
                    assertEquals("BOTH",row.mode)
                    assertEquals(2,row.segment)
                    break
                }
                check(System.nanoTime() < deadline) { "Cold-start recovery did not complete" }
                Thread.sleep(20)
            }
        } finally { reader.shutdownNow() }
    }
}

