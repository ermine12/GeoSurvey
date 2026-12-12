package org.geosurvey.walkway

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.*
import java.util.concurrent.atomic.AtomicBoolean

internal fun interface LocationSubscription {fun cancel()}
internal interface AssistedInput {
    fun available(): Boolean
    fun request(looper: Looper,locations: (List<Location>)->Unit,failure: ()->Unit): LocationSubscription
}

/** Small boundary allows service behavior to be tested without pretending to test Google servers. */
internal class GoogleAssistedInput(private val context: Context): AssistedInput {
    override fun available()=googleAvailable(context)
    @SuppressLint("MissingPermission")
    override fun request(looper: Looper,locations: (List<Location>)->Unit,failure: ()->Unit): LocationSubscription {
        val client=LocationServices.getFusedLocationProviderClient(context)
        val cancelled=AtomicBoolean(false)
        val callback=object: LocationCallback() {
            // Keep late callbacks: the service archives them with an inactive-generation flag.
            override fun onLocationResult(result: LocationResult) {locations(result.locations)}
        }
        val request=LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY,1000)
            .setMinUpdateIntervalMillis(1000).setMinUpdateDistanceMeters(0f)
            .setMaxUpdateAgeMillis(0).setMaxUpdateDelayMillis(0).setWaitForAccurateLocation(false).build()
        val registration=client.requestLocationUpdates(request,callback,looper)
            .addOnFailureListener {failure()}
            .addOnSuccessListener {if(cancelled.get()) client.removeLocationUpdates(callback)}
        return LocationSubscription {
            cancelled.set(true)
            // Called on the acquisition looper, never the UI. Finish registration/removal
            // before a stopped session can expose the other mode.
            runCatching { com.google.android.gms.tasks.Tasks.await(registration) }
            com.google.android.gms.tasks.Tasks.await(client.removeLocationUpdates(callback))
        }
    }
}
