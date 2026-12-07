package org.geosurvey

import android.location.Location
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = SurveyApplication::class)
class HealthEvidenceTest {
    @Test fun healthQueriesNeverReuseDifferentCheckOrRecordingSegment() {
        val db = SurveyDatabase.get(RuntimeEnvironment.getApplication())
        val worker = Executors.newSingleThreadExecutor()
        try {
            worker.submit {
                val probes = db.probes()
                val old = probes.start(ProbeRun(startedMs = 1, processId = "prior", inventory = "fixture", fingerprint = "fixture"))
                val current = probes.start(ProbeRun(startedMs = 2, processId = "current", inventory = "fixture", fingerprint = "fixture"))
                val original = captureOriginal(Location("gps").apply {
                    latitude = 9.4; longitude = 42.0; elapsedRealtimeNanos = SECOND
                }, SECOND)
                probes.append(ProbeFix(runId = old, original = original))
                probes.append(SignalEvent(runId = old, receiptNs = SECOND, kind = "satellites-json-v1", payload = "[]".toByteArray()))
                runBlocking {
                    assertTrue(probes.latestFixes(current).first().isEmpty())
                    assertNull(probes.latestSatellites(current).first())
                }
                repeat(3) { probes.append(ProbeFix(runId = current, original = original.copy(utcMs = it.toLong()))) }
                probes.append(SignalEvent(runId = current, receiptNs = SECOND, kind = "gnss-measurements-platform-parcel", payload = byteArrayOf(1)))
                val recording = db.recording()
                val walk = recording.insert(Walk(mode = "BOTH", state = "Paused", segment = 2, openedMs = 1,
                    inventory = "fixture", build = "fixture", controlLat = null, controlLon = null, controlNote = null))
                recording.insert(WalkEvent(walkId = walk, segment = 1, utcMs = 1, elapsedNs = SECOND,
                    kind = "Satellites", detail = "1 signals visible, 0 used"))
                runBlocking {
                    assertEquals(listOf(2L, 1L), probes.latestFixes(current).first().map { it.original.utcMs })
                    assertNull(probes.latestSatellites(current).first()) // Raw event is not satellite-status evidence.
                    assertNull(recording.latestSatellites(walk, 2).first())
                    assertEquals("1 signals visible, 0 used", recording.latestSatellites(walk, 1).first()?.detail)
                }
                assertEquals(3, probes.count(current)) // Presentation reads retained every original row.
                assertEquals(1, probes.count(old))
            }.get(15, TimeUnit.SECONDS)
        } finally { worker.shutdownNow() }
    }
}
