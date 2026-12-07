package org.geosurvey.walkway

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.HandlerThread
import android.os.SystemClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class GuideServiceTest {
    private fun drain(service: GuideService) {
        val field=GuideService::class.java.getDeclaredField("worker").apply { isAccessible=true }
        shadowOf((field.get(service) as HandlerThread).looper).idle()
    }
    @Test fun independentLocationCanBecomeGuidanceAndKeepsOriginalsDuringBadDelivery() {
        val app=RuntimeEnvironment.getApplication()
        app.deleteDatabase("walkway-guidance.db")
        GuideStateStore.state.value=GuideState()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        val controller=Robolectric.buildService(GuideService::class.java,Intent(app,GuideService::class.java).setAction("LOCATE"))
            .create().startCommand(0,1)
        val service=controller.get()
        try {
            drain(service)
            assertTrue(GuideStateStore.state.value.running)
            assertFalse(GuideStateStore.state.value.navigating)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            val original=Location("gps").apply {
                latitude=9.4216;longitude=42.0333;accuracy=5f;time=12345
                elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()
            }
            service.onLocationChanged(original)
            service.onLocationChanged(Location(original))
            service.onLocationChanged(Location(original).apply { elapsedRealtimeNanos-=100 })
            service.onLocationChanged(Location(original).apply { elapsedRealtimeNanos+=100_000_000_000;latitude=9.5 })
            assertEquals(4L,GuideStateStore.state.value.saved)
            assertEquals(original.latitude,GuideStateStore.state.value.fix!!.point.lat,0.0)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            val next=Location(original).apply { elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos();latitude=9.4217 }
            service.onLocationChanged(next)
            assertEquals(next.elapsedRealtimeNanos,GuideStateStore.state.value.fix!!.ns)
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("GUIDE").putExtra("routeId",PathCatalog.shortcut.id).putExtra("toB",false),0,2)
            drain(service)
            assertTrue(GuideStateStore.state.value.navigating)
            assertEquals(PathCatalog.shortcut.id,GuideStateStore.state.value.routeId)
            assertFalse(GuideStateStore.state.value.toB)
            assertEquals(PositionSource.GPS,GuideStateStore.state.value.source)
            assertNull(GuideStateStore.state.value.estimatedAlong)
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("STOP"),0,3)
            drain(service)
            assertFalse(GuideStateStore.state.value.running)
            PositionJournal(app).use { db ->
                db.readableDatabase.rawQuery("SELECT count(*) FROM observations",null).use {it.moveToFirst();assertEquals(5,it.getInt(0))}
                db.readableDatabase.rawQuery("SELECT purpose,outcome FROM visits ORDER BY id",null).use {
                    assertTrue(it.moveToFirst());assertEquals("LOCATION",it.getString(0));assertEquals("Changed destination",it.getString(1))
                    assertTrue(it.moveToNext());assertEquals("GUIDANCE",it.getString(0));assertEquals("Finished",it.getString(1))
                }
            }
            assertFalse(app.getSharedPreferences("guide",Context.MODE_PRIVATE).getBoolean("unfinished",true))
        } finally {controller.destroy();drain(service);GuideStateStore.state.value=GuideState()}
    }
}
