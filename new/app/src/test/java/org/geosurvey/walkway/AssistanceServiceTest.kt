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
    @Test fun optInLossRecoveryOptOutAndLateCallbacksKeepGpsAndEvidence() {
        val app=RuntimeEnvironment.getApplication();app.deleteDatabase("walkway-guidance.db");GuideStateStore.state.value=GuideState()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        val controller=Robolectric.buildService(GuideService::class.java,Intent(app,GuideService::class.java).setAction("LOCATE")).create()
        val service=controller.get();val input=FakeInput();var network: Pair<String?,Boolean> ="wifi" to true
        service.assistedInput=input;service.networkSnapshot={network}
        try {
            controller.startCommand(0,1);drain(service);advance(service,1)
            service.onLocationChanged(location().apply {provider="gps"})
            advance(service,3)
            assertTrue(input.deliveries.isEmpty());assertFalse(GuideStateStore.state.value.internetConnected)
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("ASSISTANCE").putExtra("enabled",true),0,2);drain(service)
            assertEquals(1,input.deliveries.size);assertTrue(GuideStateStore.state.value.internetConnected)
            input.deliveries[0](listOf(location(2f)))
            assertEquals(PositionSource.ASSISTED,GuideStateStore.state.value.source)
            network=null to false;advance(service,1)
            assertEquals(1,input.cancellations);assertFalse(GuideStateStore.state.value.internetConnected)
            assertEquals(PositionSource.GPS,GuideStateStore.state.value.source)
            val before=GuideStateStore.state.value.saved
            input.deliveries[0](listOf(location(1f)))
            assertEquals(before+1,GuideStateStore.state.value.saved)
            assertEquals(PositionSource.GPS,GuideStateStore.state.value.source)
            network="cell" to true;advance(service,1);assertEquals(1,input.deliveries.size)
            advance(service,16);assertEquals(2,input.deliveries.size)
            input.failures[0]();drain(service) // Old registration failure cannot cancel a newer request.
            assertEquals(1,input.cancellations)
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("ASSISTANCE").putExtra("enabled",false),0,3);drain(service)
            assertEquals(2,input.cancellations);assertFalse(GuideStateStore.state.value.internetConnected)
            advance(service,35);assertEquals(2,input.deliveries.size)
            service.onLocationChanged(location().apply {provider="gps"})
            assertTrue(GuideStateStore.state.value.running)
            PositionJournal(app).use {j ->
                j.readableDatabase.rawQuery("SELECT COUNT(*) FROM observations WHERE flags LIKE '%SOURCE_INACTIVE%' AND requested_source='ASSISTED'",null).use {it.moveToFirst();assertEquals(1,it.getInt(0))}
                j.readableDatabase.rawQuery("SELECT COUNT(*) FROM decisions",null).use {it.moveToFirst();assertEquals(GuideStateStore.state.value.saved,it.getLong(0))}
            }
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("STOP"),0,4);drain(service)
        } finally {controller.destroy();drain(service);GuideStateStore.state.value=GuideState()}
    }
    @Test fun googleFailureAndTimeoutBackOffWithoutStoppingGps() {
        val app=RuntimeEnvironment.getApplication();app.deleteDatabase("walkway-guidance.db");GuideStateStore.state.value=GuideState()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        val controller=Robolectric.buildService(GuideService::class.java,Intent(app,GuideService::class.java).setAction("GUIDE").putExtra("source","ASSISTED")).create()
        val service=controller.get();val input=FakeInput();service.assistedInput=input;service.networkSnapshot={"wifi" to true}
        try {
            controller.startCommand(0,1);drain(service)
            val point=Route.load(app).points[4]
            repeat(3) {advance(service,1);service.onLocationChanged(location().apply {provider="gps";latitude=point.lat;longitude=point.lon})}
            assertEquals(1,input.deliveries.size);assertNotNull(GuideStateStore.state.value.estimatedAlong)
            input.failures[0]();drain(service);assertTrue(GuideStateStore.state.value.running)
            assertNotNull(GuideStateStore.state.value.estimatedAlong) // A Google failure must not reset already-confirmed GPS guidance.
            service.onLocationChanged(location().apply {provider="gps"});assertEquals(4L,GuideStateStore.state.value.saved)
            advance(service,29);assertEquals(1,input.deliveries.size)
            advance(service,1);assertEquals(2,input.deliveries.size)
            advance(service,16);assertEquals(2,input.cancellations);assertTrue(GuideStateStore.state.value.running)
            advance(service,30);assertEquals(3,input.deliveries.size)
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("STOP"),0,2);drain(service)
        } finally {controller.destroy();drain(service);GuideStateStore.state.value=GuideState()}
    }
    @Test fun offlineWarningIsNotRepeatedAndIsRemovedWhenFinished() {
        val app=RuntimeEnvironment.getApplication();app.deleteDatabase("walkway-guidance.db");GuideStateStore.state.value=GuideState()
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(app.getSystemService(LocationManager::class.java)).setProviderEnabled(LocationManager.GPS_PROVIDER,true)
        val controller=Robolectric.buildService(GuideService::class.java,Intent(app,GuideService::class.java).setAction("LOCATE").putExtra("source","ASSISTED")).create()
        val service=controller.get();val input=FakeInput();service.assistedInput=input;service.networkSnapshot={null to false}
        val notifications=shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        try {
            controller.startCommand(0,1);drain(service);advance(service,3)
            val warning=notifications.getNotification(2);assertNotNull(warning)
            advance(service,35);assertSame(warning,notifications.getNotification(2));assertTrue(input.deliveries.isEmpty())
            service.onStartCommand(Intent(app,GuideService::class.java).setAction("STOP"),0,2);drain(service)
            assertNull(notifications.getNotification(2))
        } finally {controller.destroy();drain(service);GuideStateStore.state.value=GuideState()}
    }

}
