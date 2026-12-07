package org.geosurvey

import android.Manifest
import android.content.Context
import android.location.LocationManager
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
class FieldEngineTest {
    @Test fun markWithoutFreshFixHasNoCoordinatesAndPlaceKeepsUnicode() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app.getSystemService(Context.LOCATION_SERVICE) as LocationManager)
            .setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val engine = RecordingEngine.get(app)
        val db = SurveyDatabase.get(app)
        val reader = Executors.newSingleThreadExecutor()
        fun count(table: String): Int = reader.submit(Callable {
            db.openHelper.readableDatabase.query("SELECT count(*) FROM $table").use {
                it.moveToFirst(); it.getInt(0)
            }
        }).get(8, TimeUnit.SECONDS)
        fun until(label: String, done: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            while (!done()) { check(System.nanoTime() < deadline) { label }; Thread.sleep(20) }
        }
        try {
            engine.begin(this, null, PositionMode.GPS, null) {}
            until("recording") { count("TrackStream") == 1 }
            engine.mark("Gate")
            until("mark") { count("FieldMark") == 1 }
            val mark = reader.submit(Callable { db.field().allMarks(1).single() }).get()
            assertNull(mark.latitude)
            assertNull(mark.fixId)
            assertTrue(mark.needsRevisit)
            engine.place("በር አንድ", "Gate", "ከቤተ መጻሕፍት አጠገብ", null, false)
            until("place") { count("Place") == 1 }
            val place = reader.submit(Callable { db.field().allPlaces(1).single() }).get()
            assertEquals("በር አንድ", place.name)
            assertTrue(place.needsRevisit)
            assertNull(place.latitude)
        } finally { reader.shutdownNow() }
    }
}
