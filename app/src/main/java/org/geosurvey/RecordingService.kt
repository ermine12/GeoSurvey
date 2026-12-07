package org.geosurvey

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat

class RecordingService : Service() {
    private val engine by lazy { RecordingEngine.get(this) }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val serviceEnteredNs = android.os.SystemClock.elapsedRealtimeNanos()
        try {
            val note = SurveyFeedback(this).recording("Session starting · waiting for positions")
            ServiceCompat.startForeground(this, 2, note, if (Build.VERSION.SDK_INT >= 29)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
            val request = requireNotNull(intent)
            val mode = PositionMode.valueOf(requireNotNull(request.getStringExtra("mode")))
            val resume = if (request.hasExtra("resume")) request.getLongExtra("resume", -1) else null
            val control = if (request.hasExtra("latitude") && request.hasExtra("longitude"))
                Control(Point(request.getDoubleExtra("latitude", Double.NaN), request.getDoubleExtra("longitude", Double.NaN)),
                    request.getStringExtra("reference").orEmpty()) else null
            engine.begin(this, resume, mode, control,
                request.getLongExtra("requestedNs", -1).takeIf { it >= 0 },
                request.getLongExtra("requestedMs", -1).takeIf { it >= 0 },
                serviceEnteredNs, request.getStringExtra("primarySource")) { stopSelfResult(startId) }
        } catch (e: RuntimeException) {
            engine.error.value = "Unable to start recorder: ${e.message}"
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { engine.detached(this); super.onDestroy() }
    override fun onBind(intent: Intent?) = null
}

