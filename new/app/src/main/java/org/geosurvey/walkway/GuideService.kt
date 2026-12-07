package org.geosurvey.walkway
import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.database.sqlite.*
import android.location.*
import android.os.*
import android.net.*
import org.json.JSONObject
import java.util.UUID
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.ConnectionResult
enum class PositionSource(val label: String) { GPS("Satellite GPS"), ASSISTED("Google assisted") }
fun googleAvailable(context: Context)=GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)==ConnectionResult.SUCCESS
data class GuideState(val running: Boolean=false, val toB: Boolean=true, val fix: NavFix?=null,
    val cue: Guidance?=null, val saved: Long=0, val error: String?=null,
    val enabled: Boolean=true, val away: Boolean=false, val permission: Boolean=true,
    val routeId: String=PathCatalog.covered.id, val navigating: Boolean=true,
    val source: PositionSource=PositionSource.GPS, val estimatedAlong: Double?=null,
    val nowNs: Long=0, val startedNs: Long=0,
    val internetRequested: Boolean=false, val internetConnected: Boolean=false,
    val assistanceStatus: String="Internet assistance off · using GPS", val selectionReason: String="WAITING", val lastReceiptNs: Long=0)
object GuideStateStore { val state=MutableStateFlow(GuideState()) }
fun originalFlags(location: Location, receipt: Long, start: Long, previous: Location?): String = buildList {
    if(location.elapsedRealtimeNanos<start || receipt-location.elapsedRealtimeNanos>5_000_000_000L) add("STALE")
    if(location.hasAccuracy() && (!location.accuracy.isFinite() || location.accuracy<=0)) add("INVALID_ACCURACY")
    if(location.elapsedRealtimeNanos>receipt || !GeoPoint(location.latitude,location.longitude).valid) add("INVALID")
    @Suppress("DEPRECATION")
    if(location.isFromMockProvider) add("MOCK")
    if(previous!=null) {
        if(location.elapsedRealtimeNanos<previous.elapsedRealtimeNanos) add("OUT_OF_ORDER")
        if(location.elapsedRealtimeNanos==previous.elapsedRealtimeNanos) add("REPEATED_TIME")
    }
}.joinToString("|")
/** Acquisition and durable evidence run on a dedicated looper, never owned by Compose. */
class GuideService: Service(), LocationListener {
    private lateinit var worker: HandlerThread
    private lateinit var handler: Handler
    private lateinit var lm: LocationManager
    private lateinit var cm: ConnectivityManager
    private lateinit var journal: PositionJournal
    private lateinit var route: Route
    private val progress=ProgressWatch()
    private val pathProgress=PathProgress()
    private val selector=PositionSelector()
    private val gate=InternetGate()
    private var source=PositionSource.GPS
    private var navigating=true
    private var requested=false
    private var connected=false
    private var assistance="Internet assistance off · using GPS"
    internal lateinit var assistedInput: AssistedInput
    internal lateinit var networkSnapshot: ()->Pair<String?,Boolean>
    private var googleSubscription: LocationSubscription?=null
    @Volatile private var generation=0
    private var googleStarted=0L
    private var googleLast=0L
    private var retryAfter=0L
    private val gpsStream=UUID.randomUUID().toString()
    private val previous=mutableMapOf<String,Location>()
    private var visit=0L
    private var started=0L
    private var toB=true
    private var routeId=PathCatalog.covered.id
    @Volatile private var stopping=false
    private var closed=false
    private var normalStop=false
    private var lastNotification=""
    private var lastConnection=""
    private var lastHealth=""
    private var offlineAlertPending=false
    private var lastAlert=Long.MIN_VALUE
    private var lastProgressNs: Long?=null
    private val networks=object: ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { handler.post { safeUpdate() } }
        override fun onLost(network: Network) { handler.post { safeUpdate() } }
        override fun onCapabilitiesChanged(network: Network,caps: NetworkCapabilities) {handler.post {safeUpdate()}}
    }
    override fun onBind(intent: Intent?)=null
    override fun onCreate() {
        super.onCreate()
        worker=HandlerThread("walkway-position-journal").apply {start()};handler=Handler(worker.looper)
        lm=getSystemService(LocationManager::class.java);cm=getSystemService(ConnectivityManager::class.java)
        journal=PositionJournal(this)
        assistedInput=GoogleAssistedInput(this)
        networkSnapshot={
            val network=cm.activeNetwork
            val caps=network?.let {cm.getNetworkCapabilities(it)}
            network?.toString() to (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL))
        }
    }
    override fun onStartCommand(intent: Intent?,flags: Int,startId: Int): Int {
        if(intent?.action=="STOP") {handler.post {finish()};return START_NOT_STICKY}
        if(stopping) return START_NOT_STICKY
        if(intent?.action=="ASSISTANCE") {
            handler.post {
                if(!stopping && visit!=0L) try {
                    requested=intent.getBooleanExtra("enabled",false)
                    offlineAlertPending=requested && !connected
                    journal.event(visit,"INTERNET_CHOICE",JSONObject().put("enabled",requested))
                    safeUpdate()
                } catch(e: RuntimeException) {storageFailure()}
            }
            return START_NOT_STICKY
        }
        if(GuideStateStore.state.value.running) {
            if(intent?.action!="LOCATE") handler.post {
                try {
                    val id=intent?.getStringExtra("routeId") ?: routeId
                    val next=Route.load(this,id)
                    journal.end(visit,"Changed destination")
                    toB=intent?.getBooleanExtra("toB",true) ?: true
                    routeId=id;route=next;navigating=true
                    visit=journal.begin(toB,routeId,source,true)
                    pathProgress.reset();progress.reset();lastProgressNs=null
                    journal.event(visit,"GUIDANCE_STARTED",JSONObject().put("internet_requested",requested))
                    GuideStateStore.state.value=GuideStateStore.state.value.copy(navigating=true,routeId=id,toB=toB,estimatedAlong=null)
                    safeUpdate()
                } catch(e: RuntimeException) {storageFailure()}
            }
            return START_NOT_STICKY
        }
        navigating=intent?.action!="LOCATE"
        // Only an explicit user request opts in. Never restore the legacy source preference.
        requested=intent?.getStringExtra("source")=="ASSISTED"
        offlineAlertPending=requested
        toB=intent?.getBooleanExtra("toB",true) ?: true
        routeId=intent?.getStringExtra("routeId") ?: PathCatalog.covered.id
        if(PathCatalog.paths.none {it.id==routeId}) {fail("This saved path cannot be opened. Choose another path.");return START_NOT_STICKY}
        started=SystemClock.elapsedRealtimeNanos()
        GuideStateStore.state.value=GuideState(running=true,toB=toB,routeId=routeId,navigating=navigating,startedNs=started,internetRequested=requested)
        try {
            if(Build.VERSION.SDK_INT>=26) getSystemService(NotificationManager::class.java).apply {
                createNotificationChannel(NotificationChannel("guidance","Walking guidance",NotificationManager.IMPORTANCE_LOW))
                createNotificationChannel(NotificationChannel("connection","Internet assistance changes",NotificationManager.IMPORTANCE_DEFAULT))
            }
            startForeground(1,notification("Finding your location"));handler.post {startGuidance()}
        } catch(e: RuntimeException) {fail("Could not start location. Allow precise location and try again.")}
        return START_NOT_STICKY
    }
    @SuppressLint("MissingPermission")
    private fun startGuidance() {
        try {
            route=Route.load(this,routeId)
            visit=journal.begin(toB,routeId,PositionSource.GPS,navigating)
            getSharedPreferences("guide",MODE_PRIVATE).edit().putBoolean("unfinished",true).commit()
            journal.event(visit,"START",JSONObject().put("internet_requested",requested).put("gps_stream",gpsStream).put("policy","0.4"))
            started=SystemClock.elapsedRealtimeNanos()
            if(lm.allProviders.contains(LocationManager.GPS_PROVIDER)) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000,0f,this,worker.looper)
            else journal.event(visit,"GPS_UNAVAILABLE")
            cm.registerDefaultNetworkCallback(networks)
            handler.post(tick)
        } catch(e: SecurityException) {fail("Location permission is missing. Allow precise location in app settings, then start again.")}
        catch(e: RuntimeException) {fail("Location could not start. Check phone location and free storage, then try again.")}
    }
    @SuppressLint("MissingPermission")
    private fun startGoogle(now: Long) {
        val token=++generation;val stream=UUID.randomUUID().toString()
        googleStarted=now;googleLast=0
        journal.event(visit,"GOOGLE_REQUEST",JSONObject().put("stream",stream).put("generation",token))
        try {
            googleSubscription=assistedInput.request(worker.looper,{ locations ->
                locations.forEach {receive(it,"ASSISTED",stream,token==generation && requested && connected && !stopping)}
            },{handler.post {if(!stopping && token==generation) {
                try {stopGoogle("GOOGLE_REQUEST_FAILED");retryAfter=SystemClock.elapsedRealtimeNanos()+30_000_000_000L;safeUpdate()} catch(e: RuntimeException){storageFailure()}
            }}})
        } catch(e: RuntimeException) {stopGoogle("GOOGLE_REQUEST_FAILED");retryAfter=now+30_000_000_000L}
    }
    private fun stopGoogle(reason: String) {
        val subscription=googleSubscription
        googleSubscription=null;generation++
        runCatching {subscription?.cancel()}
        journal.event(visit,reason)
        val previousSelection=selector.selected
        val choice=selector.removeAssisted(SystemClock.elapsedRealtimeNanos())
        val changed=previousSelection?.source!=choice.selected?.source
        source=PositionSource.GPS
        journal.event(visit,"GPS_FALLBACK",JSONObject().put("selected_id",choice.selected?.observationId ?: JSONObject.NULL).put("reason",choice.reason))
        if(changed) {pathProgress.suspend();progress.reset()}
        GuideStateStore.state.value=GuideStateStore.state.value.copy(fix=choice.selected,source=PositionSource.GPS,estimatedAlong=if(changed) null else GuideStateStore.state.value.estimatedAlong,selectionReason=choice.reason)
    }
    private fun updateInternet(now: Long,permitted: Boolean,enabled: Boolean) {
        val (network,validated)=networkSnapshot()
        gate.observe(network,validated,now)
        val was=connected
        connected=requested && gate.usable(now)
        if(was && !connected && requested) offlineAlertPending=true
        if(connected || !requested) offlineAlertPending=false
        if((!connected || !permitted || !enabled) && googleSubscription!=null) stopGoogle("GOOGLE_STOPPED_FOR_FALLBACK")
        if(!requested && selector.selected?.source=="ASSISTED") stopGoogle("USER_DISABLED_ASSISTANCE")
        if(connected && permitted && enabled && googleSubscription!=null &&
            ((googleLast==0L && now-googleStarted>15_000_000_000L) || (googleLast!=0L && now-googleLast>30_000_000_000L))) {
            stopGoogle("GOOGLE_NO_USABLE_FIX_TIMEOUT");retryAfter=now+30_000_000_000L
        }
        val available=if(connected) assistedInput.available() else false
        if(connected && permitted && enabled && available && googleSubscription==null && now>=retryAfter) startGoogle(now)
        assistance=when {
            !requested -> "Internet assistance off · using GPS"
            !connected -> if(validated) "Checking connection · GPS continues" else "Internet unavailable or unreliable · GPS continues"
            !available -> "Internet connected · Google unavailable on this phone"
            !permitted || !enabled -> "Internet connected · allow phone location to use it"
            now<retryAfter -> "Internet connected · Google not responding; GPS continues"
            selector.selected?.source=="ASSISTED" && currentPosition(selector.selected,now) -> "Internet connected · using Google-assisted position"
            else -> "Internet connected · GPS continues while Google is checked"
        }
        val status="$requested|$connected|$assistance"
        if(status!=lastConnection) {
            journal.event(visit,"ASSISTANCE_STATE",JSONObject().put("requested",requested).put("connected",connected).put("android_validated",validated).put("message",assistance))
        }
            if(offlineAlertPending && requested && !connected && (was || now-started>=3_000_000_000L) && (lastAlert==Long.MIN_VALUE || now-lastAlert>=30_000_000_000L)) {
                lastAlert=now;offlineAlertPending=false
                runCatching {getSystemService(NotificationManager::class.java).notify(2,NotificationCompat.Builder(this,"connection")
                    .setSmallIcon(R.drawable.ic_walkway).setContentTitle("Internet is not reliable")
                    .setContentText("GPS continues. Assistance will retry when the connection settles.")
                    .setContentIntent(openIntent()).setAutoCancel(true).build())}
            }
            lastConnection=status
        if(connected || !requested) getSystemService(NotificationManager::class.java).cancel(2)
    }
    override fun onLocationChanged(location: Location) {receive(location,"GPS",gpsStream,!stopping)}
    override fun onLocationChanged(locations: MutableList<Location>) {locations.forEach(::onLocationChanged)}
    internal fun receive(location: Location,input: String,stream: String,active: Boolean) {
        if(closed || visit==0L) return
        val copy=Location(location);val receipt=SystemClock.elapsedRealtimeNanos()
        val flags=listOf(originalFlags(copy,receipt,started,previous[stream]),if(active) "" else "SOURCE_INACTIVE").filter {it.isNotEmpty()}.joinToString("|")
        try {
            val id=journal.save(visit,copy,receipt,flags,input,stream)
            val fix=NavFix(GeoPoint(copy.latitude,copy.longitude),copy.elapsedRealtimeNanos,
                if(copy.hasAccuracy()) copy.accuracy.toDouble() else null,flags,input,
                if(copy.hasSpeed()) copy.speed.toDouble() else null,if(copy.hasBearing()) copy.bearing.toDouble() else null,id)
            val old=GuideStateStore.state.value
            val choice=if(active) selector.consider(fix,receipt) else Selection(selector.selected,false,"SOURCE_INACTIVE")
            if(input=="ASSISTED" && active && currentPosition(fix,receipt) && fix.accuracy!!<=50) googleLast=receipt
            if(choice.selected?.source!=old.fix?.source) {pathProgress.suspend();progress.reset()}
            source=if(choice.selected?.source=="ASSISTED") PositionSource.ASSISTED else PositionSource.GPS
            journal.decision(id,choice,JSONObject().put("accepted",choice.accepted).put("input",input))
            GuideStateStore.state.value=old.copy(fix=choice.selected,saved=old.saved+1,source=source,selectionReason=choice.reason,lastReceiptNs=if(active) receipt else old.lastReceiptNs)
            if(copy.elapsedRealtimeNanos<=receipt && (previous[stream]==null || copy.elapsedRealtimeNanos>previous.getValue(stream).elapsedRealtimeNanos)) previous[stream]=copy
            safeUpdate()
        } catch(e: RuntimeException) {storageFailure()}
    }
    override fun onProviderDisabled(provider: String) {safeUpdate()}
    override fun onProviderEnabled(provider: String) {safeUpdate()}
    @Deprecated("Legacy Android callback")
    override fun onStatusChanged(provider: String?,status: Int,extras: Bundle?)=Unit
    private val tick=object: Runnable {override fun run() {if(!stopping) {safeUpdate();handler.postDelayed(this,1000)}}}
    private fun safeUpdate() {
        if(stopping || visit==0L || !::route.isInitialized) return
        try {update()} catch(e: RuntimeException) {
            if(e is SQLiteException) storageFailure()
            else {
                runCatching {journal.event(visit,"GUIDANCE_ERROR",JSONObject().put("exception_class",e.javaClass.name))}
                fail("Guidance stopped after an unexpected location problem. Saved readings remain. Export the walk evidence, then start again.")
            }
        }
    }
    private fun update() {
        val permitted=ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        val systemEnabled=androidx.core.location.LocationManagerCompat.isLocationEnabled(lm)
        val now=SystemClock.elapsedRealtimeNanos()
        updateInternet(now,permitted,systemEnabled)
        val old=GuideStateStore.state.value
        val enabled=systemEnabled && (old.source==PositionSource.ASSISTED || runCatching {lm.isProviderEnabled(LocationManager.GPS_PROVIDER)}.getOrDefault(false))
        val health="$permitted|$enabled"
        if(health!=lastHealth) {
            journal.event(visit,"LOCATION_HEALTH",JSONObject().put("precise_permission",permitted).put("location_enabled",enabled))
            lastHealth=health
        }
        var cue=guidance(route,old.fix,now,toB)
        if(cue.kind in listOf(GuideKind.WAITING,GuideKind.LOST) && old.lastReceiptNs>0 && now-old.lastReceiptNs<=5_000_000_000L) {
            cue=Guidance(GuideKind.UNCERTAIN,"Waiting for a clearer position","Your phone is sending readings, but they disagree or are too uncertain. Try a more open spot. Directions are paused.")
        }
        var estimate: Double?=null
        val good=permitted && enabled && navigating && cue.kind in listOf(GuideKind.FOLLOW,GuideKind.NEAR_END)
        if(!good) {pathProgress.suspend();progress.reset()}
        else {
            estimate=old.fix?.let {pathProgress.update(route,it,now)}
            if(estimate==null) {
                progress.reset();cue=Guidance(GuideKind.WAITING,"Checking your place on the path","Your dot is shown. Directions will appear after consistent readings place you on this path. Keep to the real walkway.")
            } else cue=guidance(route,old.fix,now,toB,estimate)
        }
        var away=old.away
        if(!navigating || cue.remaining==null) away=false
        else if(old.fix?.ns!=lastProgressNs) {lastProgressNs=old.fix?.ns;away=progress.away(old.fix!!.ns,cue.remaining)}
        if(estimate!=old.estimatedAlong || (old.cue?.kind!=cue.kind && navigating)) journal.event(visit,"PATH_DECISION",JSONObject()
            .put("observation_id",old.fix?.observationId ?: JSONObject.NULL).put("along_m",estimate ?: JSONObject.NULL)
            .put("reason",pathProgress.reason).put("cue",cue.kind.name))
        GuideStateStore.state.value=old.copy(cue=if(navigating) cue else null,enabled=enabled,permission=permitted,away=away,
            estimatedAlong=estimate,nowNs=now,internetRequested=requested,internetConnected=connected,assistanceStatus=assistance)
        val message=when { !permitted -> "Allow precise location";!enabled -> "Turn on phone location";
            !navigating -> if(currentPosition(old.fix,now)) "Your location is on the map" else "Finding your location";
            away -> "Check your walking direction";else -> cue.title }
        val combined="$message · $assistance"
        if(combined!=lastNotification) {lastNotification=combined;runCatching {getSystemService(NotificationManager::class.java).notify(1,notification(combined))}}
    }
    private fun openIntent()=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun notification(text: String): Notification {
        val stop=PendingIntent.getService(this,1,Intent(this,GuideService::class.java).setAction("STOP"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,"guidance").setSmallIcon(R.drawable.ic_walkway)
            .setContentTitle(if(navigating) "${PathCatalog.get(routeId).name} · toward ${if(toB) "B" else "A"}" else "Walkway Guide · finding you")
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent()).setOngoing(true).setOnlyAlertOnce(true).addAction(0,"Finish",stop).build()
    }
    private fun unsubscribe() {
        runCatching {lm.removeUpdates(this)}
        runCatching {googleSubscription?.cancel()}
        googleSubscription=null;generation++
        runCatching {cm.unregisterNetworkCallback(networks)}
        handler.removeCallbacks(tick)
        runCatching {getSystemService(NotificationManager::class.java).cancel(2)}
    }
    private fun finish() {
        if(stopping) return
        normalStop=true;stopping=true;unsubscribe()
        handler.post {
            try {
                if(visit!=0L) {journal.event(visit,"FINISH");journal.end(visit,"Finished")}
                getSharedPreferences("guide",MODE_PRIVATE).edit().putBoolean("unfinished",false).commit()
                GuideStateStore.state.value=GuideStateStore.state.value.copy(running=false,cue=null,internetConnected=false,internetRequested=false)
            } catch(e: RuntimeException) {GuideStateStore.state.value=GuideStateStore.state.value.copy(running=false,error="Could not save the finish. Saved readings remain; this visit may be marked interrupted.")}
            stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
        }
    }
    private fun storageFailure()=fail("Unable to save location evidence. Guidance stopped. Free some phone storage, then try again. Previously saved readings remain.")
    private fun fail(message: String) {stopping=true;unsubscribe();GuideStateStore.state.value=GuideStateStore.state.value.copy(running=false,error=message,internetConnected=false);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy() {
        stopping=true;unsubscribe()
        handler.post {runCatching {if(!normalStop && visit!=0L) journal.end(visit,"Interrupted")};closed=true;journal.close();worker.quitSafely()}
        if(GuideStateStore.state.value.running) GuideStateStore.state.value=GuideStateStore.state.value.copy(running=false,internetConnected=false,error="Guidance was interrupted. Tap Find me or Guide me to start again.")
        super.onDestroy()
    }
}
