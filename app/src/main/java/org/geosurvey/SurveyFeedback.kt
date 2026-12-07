package org.geosurvey

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

// Android channels respect the user's sound, vibration, permission and Do Not Disturb settings.
class SurveyFeedback(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val prefs = context.getSharedPreferences("survey-feedback", Context.MODE_PRIVATE)
    var mode: String
        get() = prefs.getString("mode", "silent") ?: "silent"
        set(value) { prefs.edit().putString("mode", value).apply() }
    fun available() = runCatching { NotificationManagerCompat.from(context).areNotificationsEnabled() }.getOrDefault(false)
    private fun open() = PendingIntent.getActivity(context, 1, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    fun recording(text: String): Notification {
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(
            "walking-survey", "Walking survey status", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(context, "walking-survey").setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("GeoSurvey · session active").setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open())
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }
    fun update(text: String) { runCatching { manager.notify(2, recording(text)) } }
    fun alert(title: String, message: String): String {
        if (mode == "silent") return "on-screen only"
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return "notification permission denied"
        if (!available()) return "notifications disabled"
        return runCatching {
            val channel = "survey-alerts-$mode-v1"
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channel,
                if (mode == "vibrate") "Survey alerts · vibration" else "Survey alerts · sound and vibration",
                NotificationManager.IMPORTANCE_DEFAULT).apply {
                enableVibration(true)
                if (mode == "vibrate") setSound(null, null)
            })
            val builder = NotificationCompat.Builder(context, channel).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title).setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(open()).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_DEFAULT)
            if (Build.VERSION.SDK_INT < 26) builder.setDefaults(if (mode == "vibrate") Notification.DEFAULT_VIBRATE
                else Notification.DEFAULT_VIBRATE or Notification.DEFAULT_SOUND)
            manager.notify(3, builder.build())
            "notification requested; delivery, sound and vibration depend on Android settings"
        }.getOrElse { "notification failed: ${it.javaClass.simpleName}" }
    }
}
