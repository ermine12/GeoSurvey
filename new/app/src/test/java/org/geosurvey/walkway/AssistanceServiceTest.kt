package org.geosurvey.walkway

import android.Manifest
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.HandlerThread
import android.os.Looper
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
class AssistanceServiceTest {
    private class FakeInput: AssistedInput {
        val deliveries=mutableListOf<(List<Location>)->Unit>()
        val failures=mutableListOf<()->Unit>()
        var cancellations=0
        var present=true
        override fun available()=present
        override fun request(looper: Looper,locations: (List<Location>)->Unit,failure: ()->Unit): LocationSubscription {
            deliveries+=locations;failures+=failure
            return LocationSubscription {cancellations++}
        }
    }
    private fun drain(service: GuideService) {
        val field=GuideService::class.java.getDeclaredField("worker").apply {isAccessible=true}
        shadowOf((field.get(service) as HandlerThread).looper).idle()
    }
    private fun advance(service: GuideService,seconds: Long) {ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds));drain(service)}
    private fun location(radius: Float=5f)=Location("fused").apply {
        latitude=9.4216;longitude=42.0333;accuracy=radius;time=System.currentTimeMillis();elapsedRealtimeNanos=SystemClock.elapsedRealtimeNanos()
    }
    @Test fun fusedRunsWithoutInternetAndNeverTimesOut() {
        val app=RuntimeEnvironment.getApplication();GuideStateStore.state.value=GuideState()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val controller=Robolectric.buildService(GuideService::class.java,Intent(app,GuideService::class.java).setAction("START").putExtra("online",true)).create()
        val service=controller.get();val fake=FakeInput();service.assistedInput=fake
        var chip="Online · Connected"
        service.readNetworkStatus={chip}
        controller.startCommand(0,1);drain(service)
        assertEquals(chip,GuideStateStore.state.value.network)
        chip="Weak internet · GPS active";advance(service,1)
        assertEquals(chip,GuideStateStore.state.value.network)
        chip="No internet · GPS active";advance(service,65)
        assertEquals(chip,GuideStateStore.state.value.network)
        assertEquals(1,fake.deliveries.size);assertEquals(0,fake.cancellations)
        fake.deliveries.single()(listOf(location()));assertEquals(PositionSource.ASSISTED,GuideStateStore.state.value.source)
        assertNotNull(GuideStateStore.state.value.fix)
        service.onStartCommand(Intent(app,GuideService::class.java).setAction("MARK"),0,2);drain(service)
        val writerField=GuideService::class.java.getDeclaredField("writer").apply {isAccessible=true}
        (writerField.get(service) as java.util.concurrent.ExecutorService).submit {}.get(10,java.util.concurrent.TimeUnit.SECONDS)
        drain(service)
        assertEquals(1,GuideStateStore.state.value.marks)
        PositionJournal(app).use {j->j.readableDatabase.rawQuery("SELECT detail_json FROM events WHERE type='LANDMARK' ORDER BY id DESC LIMIT 1",null).use {
            assertTrue(it.moveToFirst());val detail=org.json.JSONObject(it.getString(0));assertEquals(9.4216,detail.getDouble("latitude"),0.0)
            assertTrue(detail.has("tap_utc_ms"));assertEquals("ASSISTED",detail.getString("source"))
        }}
        advance(service,6);assertFalse(currentPosition(GuideStateStore.state.value.fix,GuideStateStore.state.value.nowNs))
        assertEquals(0,fake.cancellations)
        chip="Online · Connected";advance(service,1);assertEquals(1,fake.deliveries.size)
        service.onStartCommand(Intent(app,GuideService::class.java).setAction("STOP"),0,2);drain(service)
        assertEquals(1,fake.cancellations);controller.destroy();GuideStateStore.state.value=GuideState()
    }
    @Test fun offlineNeverRegistersGoogle() {
        val app=RuntimeEnvironment.getApplication();GuideStateStore.state.value=GuideState()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        val ctl=Robolectric.buildService(GuideService::class.java,Intent(app,GuideService::class.java).setAction("START").putExtra("online",false)).create()
        val service=ctl.get();val fake=FakeInput();service.assistedInput=fake
        ctl.startCommand(0,1);drain(service)
        assertTrue(fake.deliveries.isEmpty())
        assertEquals(PositionSource.GPS,GuideStateStore.state.value.source)
        assertEquals("Offline · Phone GPS",GuideStateStore.state.value.network)
        service.onStartCommand(Intent(app,GuideService::class.java).setAction("STOP"),0,2);drain(service)
        ctl.destroy();GuideStateStore.state.value=GuideState()
    }
}
