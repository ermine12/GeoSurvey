package org.geosurvey

import android.location.Location
import android.os.Build
import android.os.Parcel

data class OriginalFix(
    val receiptNs: Long, val fixNs: Long, val utcMs: Long, val provider: String?,
    val latitude: Double?, val longitude: Double?, val reportedRadiusM: Float?,
    val altitudeM: Double?, val speedMps: Float?, val bearingDeg: Float?,
    val verticalAccuracyM: Float?, val speedAccuracyMps: Float?, val bearingAccuracyDeg: Float?,
    val elapsedUncertaintyNs: Double?, val mslAltitudeM: Double?, val mslAccuracyM: Float?,
    val mock: Boolean, val platformParcel: ByteArray
)

fun captureOriginal(fix: Location, received: Long): OriginalFix {
    val parcel = Parcel.obtain()
    val original = try { fix.writeToParcel(parcel, 0); parcel.marshall() } finally { parcel.recycle() }
    return OriginalFix(receiptNs = received, fixNs = fix.elapsedRealtimeNanos,
        utcMs = fix.time, provider = fix.provider, latitude = fix.latitude.takeUnless(Double::isNaN), longitude = fix.longitude.takeUnless(Double::isNaN),
        reportedRadiusM = fix.accuracy.takeIf { fix.hasAccuracy() },
        altitudeM = fix.altitude.takeIf { fix.hasAltitude() }, speedMps = fix.speed.takeIf { fix.hasSpeed() },
        bearingDeg = fix.bearing.takeIf { fix.hasBearing() },
        verticalAccuracyM = if (Build.VERSION.SDK_INT >= 26 && fix.hasVerticalAccuracy()) fix.verticalAccuracyMeters else null,
        speedAccuracyMps = if (Build.VERSION.SDK_INT >= 26 && fix.hasSpeedAccuracy()) fix.speedAccuracyMetersPerSecond else null,
        bearingAccuracyDeg = if (Build.VERSION.SDK_INT >= 26 && fix.hasBearingAccuracy()) fix.bearingAccuracyDegrees else null,
        elapsedUncertaintyNs = if (Build.VERSION.SDK_INT >= 29 && fix.hasElapsedRealtimeUncertaintyNanos()) fix.elapsedRealtimeUncertaintyNanos else null,
        mslAltitudeM = if (Build.VERSION.SDK_INT >= 34 && fix.hasMslAltitude()) fix.mslAltitudeMeters else null,
        mslAccuracyM = if (Build.VERSION.SDK_INT >= 34 && fix.hasMslAltitudeAccuracy()) fix.mslAltitudeAccuracyMeters else null,
        mock = if (Build.VERSION.SDK_INT >= 31) fix.isMock else fix.isFromMockProvider,
        platformParcel = original)
}


