package org.geosurvey

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executor

class ProbeService : Service() {
    companion object {
        const val DURATION_MS = 60_000L
        val error = MutableStateFlow<String?>(null)
        val activeId = MutableStateFlow<Long?>(null)
        // Presentation clock only; collection timeout and persisted observations are unchanged.
        val startedNs = MutableStateFlow<Long?>(null)
    }

    private val thread = HandlerThread("capability-probe")
    private lateinit var worker: Handler
    private val main = Handler(Looper.getMainLooper())
    private val location by lazy { requireNotNull(getSystemService(LocationManager::class.java)) }
    private val dao by lazy { SurveyDatabase.get(this).probes() }
    private var run: ProbeRun? = null // Worker thread owns the run and its callbacks.
    private var launched = false
    private var ending = false
    private var outcome = "Stopped"
    private var count = 0
    private val timeout = Runnable { worker.post { finishProbe("Completed") } }

    override fun onCreate() {
        super.onCreate()
        thread.start()
        worker = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (launched) return START_NOT_STICKY
        launched = true
        error.value = null
        startedNs.value = SystemClock.elapsedRealtimeNanos()
        try {
            val channel = "device-check"
            if (Build.VERSION.SDK_INT >= 26) requireNotNull(getSystemService(NotificationManager::class.java))
                .createNotificationChannel(NotificationChannel(channel, "Device checks", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = NotificationCompat.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("Checking satellite reception")
                .setContentText("One-minute check · tap to view or stop").setContentIntent(open)
                .setOngoing(true).build()
            ServiceCompat.startForeground(this, 1, notification, if (Build.VERSION.SDK_INT >= 29)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
            worker.post { guarded { begin() } }
            main.postDelayed(timeout, DURATION_MS)
        } catch (ex: RuntimeException) {
            error.value = "Unable to start device check: ${ex.javaClass.simpleName}"
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun begin() {
        val snapshot = inventory(this)
        dao.recover(SurveyDatabase.processId)
        val initial = ProbeRun(startedMs = System.currentTimeMillis(), processId = SurveyDatabase.processId,
            inventory = snapshot.describe(), fingerprint = snapshot.fingerprint)
        run = initial.copy(id = dao.start(initial))
        activeId.value = run?.id
        if (!snapshot.canProbe) {
            finishProbe("Precise location and enabled GPS required")
            return
        }
        location.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, fixes, thread.looper)
        val status = registration { location.registerGnssStatusCallback(satellites, worker) }
        val raw = registration {
            LocationManagerCompat.registerGnssMeasurementsCallback(location, Executor { worker.post(it) }, measurements)
        }
        change { it.copy(statusStream = status, rawStream = raw) }
    }

    private fun registration(register: () -> Boolean) = try {
        if (register()) "Registered · no observations yet" else "Registration declined"
    } catch (ex: RuntimeException) { "Registration failed (${ex.javaClass.simpleName})" }

    private fun guarded(action: () -> Unit) {
        if (ending) return
        try { action() } catch (ex: RuntimeException) {
            error.value = "Device check interrupted: ${ex.javaClass.simpleName}"
            finishProbe("Interrupted · ${ex.javaClass.simpleName}")
        }
    }

    private fun change(transform: (ProbeRun) -> ProbeRun) {
        val old = run ?: return
        val next = transform(old)
        if (old != next) { dao.update(next); run = next }
    }

    private val fixes = object : LocationListener {
        override fun onLocationChanged(fix: Location) = guarded {
            val id = requireNotNull(run).id
            val received = SystemClock.elapsedRealtimeNanos()
            val fixRow = ProbeFix(runId = id, original = captureOriginal(fix, received))
            count++
            val next = requireNotNull(run).copy(fixStream = "$count saved")
            SurveyDatabase.get(this@ProbeService).runInTransaction {
                dao.append(fixRow)
                dao.update(next)
            }
            run = next
        }

        override fun onProviderDisabled(provider: String) = finishProbe("GPS disabled")
        override fun onProviderEnabled(provider: String) = Unit
        @Deprecated("Platform callback")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private val satellites = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) = guarded {
            val indices = 0 until status.satelliteCount
            val signals = if (Build.VERSION.SDK_INT >= 26) indices.filter { status.hasCarrierFrequencyHz(it) }
                .map { Signal(status.getConstellationType(it), status.getSvid(it), status.getCarrierFrequencyHz(it)) }
                else emptyList()
            val observations = org.json.JSONArray()
            for (i in indices) {
                val sv = org.json.JSONObject()
                    .put("constellation", status.getConstellationType(i)).put("svid", status.getSvid(i))
                    .put("used", status.usedInFix(i)).put("cn0DbHz", status.getCn0DbHz(i).toString())
                    .put("elevationDeg", status.getElevationDegrees(i).toString())
                    .put("azimuthDeg", status.getAzimuthDegrees(i).toString())
                if (Build.VERSION.SDK_INT >= 26 && status.hasCarrierFrequencyHz(i)) {
                    sv.put("carrierHz", status.getCarrierFrequencyHz(i).toString())
                }
                observations.put(sv)
            }
            dao.append(SignalEvent(runId = requireNotNull(run).id, receiptNs = SystemClock.elapsedRealtimeNanos(),
                kind = "satellites-json-v1", payload = observations.toString().toByteArray()))
            val used = indices.count { status.usedInFix(it) }
            change { it.copy(statusStream = "${status.satelliteCount} signals listed · $used used in fix",
                multiBand = it.multiBand || hasMultipleBands(signals)) }
        }
    }

    private val measurements = object : GnssMeasurementsEvent.Callback() {
        override fun onGnssMeasurementsReceived(event: GnssMeasurementsEvent) = guarded {
            val received = SystemClock.elapsedRealtimeNanos()
            val parcel = Parcel.obtain()
            val payload = try { event.writeToParcel(parcel, 0); parcel.marshall() } finally { parcel.recycle() }
            dao.append(SignalEvent(runId = requireNotNull(run).id, receiptNs = received,
                kind = "gnss-measurements-platform-parcel", payload = payload))
            val signals = event.measurements.filter { it.hasCarrierFrequencyHz() }
                .map { Signal(it.constellationType, it.svid, it.carrierFrequencyHz) }
            change { it.copy(rawStream = "Callback observed · ${event.measurements.size} measurements in latest event",
                multiBand = it.multiBand || hasMultipleBands(signals)) }
        }
    }

    private fun finishProbe(reason: String) {
        if (ending) return
        outcome = reason
        ending = true
        stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacks(timeout)
        worker.post {
            ending = true
            try {
                runCatching { location.removeUpdates(fixes) }
                runCatching { location.unregisterGnssStatusCallback(satellites) }
                runCatching { LocationManagerCompat.unregisterGnssMeasurementsCallback(location, measurements) }
                change { it.copy(state = outcome) }
            } catch (ex: RuntimeException) {
                error.value = "Could not finalize the check: ${ex.javaClass.simpleName}"
            } finally {
                activeId.compareAndSet(run?.id, null)
                startedNs.value = null
                thread.quitSafely()
            }
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null
}






