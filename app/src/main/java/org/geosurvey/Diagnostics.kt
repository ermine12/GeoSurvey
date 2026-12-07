package org.geosurvey

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.location.LocationManager
import android.os.Build
import androidx.core.location.LocationManagerCompat

fun inventory(context: Context): Inventory {
    val lm = context.getSystemService(LocationManager::class.java)
    val sm = context.getSystemService(SensorManager::class.java)
    fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    val types = listOf(
        "Accelerometer" to Sensor.TYPE_ACCELEROMETER, "Gyroscope" to Sensor.TYPE_GYROSCOPE,
        "Magnetic field" to Sensor.TYPE_MAGNETIC_FIELD, "Step detector" to Sensor.TYPE_STEP_DETECTOR,
        "Step counter" to Sensor.TYPE_STEP_COUNTER, "Pressure" to Sensor.TYPE_PRESSURE
    )
    return Inventory(
        "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        Build.FINGERPRINT, permissionLevel(granted(Manifest.permission.ACCESS_FINE_LOCATION),
            granted(Manifest.permission.ACCESS_COARSE_LOCATION)), lm?.let { LocationManagerCompat.isLocationEnabled(it) } == true,
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS),
        lm?.allProviders.orEmpty().sorted(), lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true,
        types.map { (label, type) ->
            val sensor = sm?.getDefaultSensor(type)
            "$label: " + (sensor?.let { "${it.name} (${it.vendor})" } ?: "none listed")
        }
    )
}



