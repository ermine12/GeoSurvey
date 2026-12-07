package org.geosurvey

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.*
import android.location.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Handler
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.util.concurrent.Executor

fun playReady(context: Context) = GoogleApiAvailability.getInstance()
    .isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS

fun networkCondition(context: Context): String = try {
    val cm = context.getSystemService(ConnectivityManager::class.java)
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
    when {
        cm == null -> "Unknown"
        caps == null -> "No active network"
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "Validated network"
        else -> "Unvalidated network"
    }
} catch (_: SecurityException) { "Unknown" }

// A subscription belongs to exactly one recording segment. Late callbacks retain that identity.
@SuppressLint("MissingPermission")
class RecordingInputs(
    private val context: Context, private val worker: Handler,
    private val fixes: (String, List<Location>) -> Unit,
    private val status: (String, String) -> Unit, private val diagnostic: (String, String) -> Unit,
    private val unavailable: (String, String) -> Unit
) : RecordingSubscription {
    private val lm = context.getSystemService(LocationManager::class.java)
    private val sm = context.getSystemService(SensorManager::class.java)
    private val executor = Executor { worker.post(it) }
    private var fused: FusedLocationProviderClient? = null
    @Volatile private var closed = false
    private val gps = object : LocationListener {
        override fun onLocationChanged(location: Location) = fixes("GPS", listOf(location))
        override fun onLocationChanged(locations: MutableList<Location>) = fixes("GPS", locations)
        override fun onProviderDisabled(provider: String) { if (!closed) status("GPS", "GPS disabled") }
        override fun onProviderEnabled(provider: String) { if (!closed) status("GPS", "Waiting for fix") }
        @Deprecated("Legacy platform callback")
        override fun onStatusChanged(provider: String?, value: Int, extras: Bundle?) = Unit
    }
    private val google = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) = fixes("FUSED", result.locations)
        override fun onLocationAvailability(value: com.google.android.gms.location.LocationAvailability) {
            if (!closed) status("FUSED", if (value.isLocationAvailable) "Listening" else "Availability uncertain")
        }
    }

    private var lastSv = Long.MIN_VALUE
    private val satellite = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(value: GnssStatus) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (closed || (lastSv != Long.MIN_VALUE && now - lastSv < 5000)) return
            lastSv = now
            val used = (0 until value.satelliteCount).count(value::usedInFix)
            diagnostic("Satellites", "${value.satelliteCount} signals visible, $used used")
        }
    }
    private val sensor = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: SensorEvent) {
            if (!closed) {
                diagnostic("Sensor observed", "${event.sensor.name}, elapsed ns ${event.timestamp}")
                sm?.unregisterListener(this, event.sensor)
            }
        }
    }

    override fun start(mode: PositionMode) {
        if ("GPS" in mode.sources) {
          try {
            requireNotNull(lm).requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, worker.looper)
            status("GPS", "Listening")
            val registered = runCatching { lm.registerGnssStatusCallback(satellite, worker) }.getOrDefault(false)
            diagnostic("Satellite diagnostics", if (registered) "Registered" else "Unavailable")
          } catch(e: RuntimeException) { unavailable("GPS","GPS request failed: ${e.message}") }
        }
        if ("FUSED" in mode.sources) {
          try {
            check(playReady(context)) { "Google Play services unavailable" }
            val client = LocationServices.getFusedLocationProviderClient(context)
            fused = client
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(1000L).setMinUpdateDistanceMeters(0f)
                .setMaxUpdateDelayMillis(0).setMaxUpdateAgeMillis(0).build()
            client.requestLocationUpdates(request, google, worker.looper)
                .addOnSuccessListener(executor) {
                    if (closed) client.removeLocationUpdates(google) else status("FUSED", "Listening")
                }.addOnFailureListener(executor) { if (!closed) unavailable("FUSED","Google request failed: ${it.message}") }
          } catch(e: RuntimeException) { unavailable("FUSED","Google request failed: ${e.message}") }
        }
        for (type in listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_MAGNETIC_FIELD)) {
            val device = sm?.getDefaultSensor(type) ?: continue
            val registered = runCatching { sm.registerListener(sensor, device, SensorManager.SENSOR_DELAY_NORMAL, worker) }
                .getOrDefault(false)
            if (!registered) diagnostic("Sensor unavailable", device.name)
        }
    }

    override fun close() {
        closed = true
        runCatching { lm?.removeUpdates(gps) }
        runCatching { lm?.unregisterGnssStatusCallback(satellite) }
        runCatching { fused?.removeLocationUpdates(google) }
        runCatching { sm?.unregisterListener(sensor) }
    }
}
