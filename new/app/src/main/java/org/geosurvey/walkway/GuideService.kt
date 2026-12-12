package org.geosurvey.walkway

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.net.*
import android.os.*
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

enum class PositionSource { GPS, ASSISTED }
fun googleAvailable(context: Context) = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)==ConnectionResult.SUCCESS
data class GuideState(val running:Boolean=false,val source:PositionSource=PositionSource.ASSISTED,
    val fix:NavFix?=null,val nowNs:Long=0,val network:String="Checking internet",
    val status:String="Choose a mode",val marks:Int=0,val closing:Boolean=false)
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


class GuideService: Service(), LocationListener {
    private val worker=HandlerThread("walkway-acquisition")
    private lateinit var handler:Handler
    private lateinit var lm:LocationManager
    private lateinit var cm:ConnectivityManager
    internal lateinit var assistedInput:AssistedInput
    private lateinit var journal:PositionJournal
    private val writer=ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,ArrayBlockingQueue<Runnable>(128),
        java.util.concurrent.RejectedExecutionHandler { job, pool -> if(!pool.isShutdown) pool.queue.put(job) else throw java.util.concurrent.RejectedExecutionException() })
    private var visit=0L // writer thread only
    private var lastSelectedId:Long?=null // writer thread only
    private val stream=UUID.randomUUID().toString()
    private val selector=PositionSelector()
    private var previous:Location?=null
    private var startNs=0L
    private var online=false
    private var sub:LocationSubscription?=null
    @Volatile private var closing=false
    @Volatile private var failed=false
    private var lastChip=""
    private val state get()=GuideStateStore.state
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){
        super.onCreate();worker.start();handler=Handler(worker.looper)
        lm=getSystemService(LocationManager::class.java);cm=getSystemService(ConnectivityManager::class.java)
        assistedInput=GoogleAssistedInput(this);journal=PositionJournal(this)
    }
    private fun write(job:()->Unit){writer.execute {
        if(!failed) try {job()} catch(e:Exception){failed=true;handler.post { end("Storage error · check free space") }}
    }}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val tap=SystemClock.elapsedRealtimeNanos()
        when(intent?.action){
            "STOP" -> handler.post {end("Stopped")}
            "MARK" -> {val snap=state.value; val utc=System.currentTimeMillis(); handler.post {
                if(!closing && snap.running && !snap.closing) write {
                    val f=snap.fix
                    journal.event(visit,"LANDMARK",JSONObject().put("tap_elapsed_ns",tap).put("tap_utc_ms",utc)
                        .put("source",snap.source.name).put("network",snap.network)
                        .put("fix_ns",f?.ns ?: JSONObject.NULL).put("latitude",f?.point?.lat ?: JSONObject.NULL)
                        .put("longitude",f?.point?.lon ?: JSONObject.NULL).put("radius_m",f?.accuracy ?: JSONObject.NULL)
                        .put("fresh",currentPosition(f,tap)))
                    handler.post {if(!closing) state.value=state.value.copy(marks=state.value.marks+1)}
                }
            }}
            "START" -> if(!state.value.running){
                online=intent.getBooleanExtra("online",true)
                val mode=if(online) PositionSource.ASSISTED else PositionSource.GPS
                state.value=GuideState(true,mode,status="Finding you")
                if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java)
                    .createNotificationChannel(NotificationChannel("guidance","Live location",NotificationManager.IMPORTANCE_LOW))
                startForeground(1,notification("Finding you"))
                handler.post {begin(mode)}
            }
        }
        return START_NOT_STICKY
    }
    private fun notification(text:String)=NotificationCompat.Builder(this,"guidance").setSmallIcon(R.drawable.ic_walkway)
        .setContentTitle("Campus location").setContentText(text).setOnlyAlertOnce(true).setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE))
        .addAction(0,"Stop",PendingIntent.getService(this,1,Intent(this,GuideService::class.java).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE)).build()
    @SuppressLint("MissingPermission")
    private fun begin(mode:PositionSource){
        startNs=SystemClock.elapsedRealtimeNanos()
        write {visit=journal.begin(true,"campus",mode,false);journal.event(visit,"START",JSONObject().put("stream",stream).put("source",mode.name))}
        try{
            if(online){
                if(!assistedInput.available()){end("Google location unavailable");return}
                sub=assistedInput.request(worker.looper,{batch->batch.forEach(::receive)},{handler.post {end("Google location unavailable")}})
            }else lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,1000,0f,this,worker.looper)
            tick.run()
        }catch(e:SecurityException){end("Permission needed")}catch(e:RuntimeException){end("Location unavailable")}
    }
    override fun onLocationChanged(location:Location)=receive(location)
    override fun onLocationChanged(locations:MutableList<Location>){locations.forEach(::receive)}
    override fun onProviderEnabled(provider:String){}
    override fun onProviderDisabled(provider:String){}
    @Deprecated("legacy callback") override fun onStatusChanged(provider:String?,status:Int,extras:Bundle?){}
    private fun receive(loc:Location){
        if(writer.isShutdown)return
        val raw=Location(loc);val now=SystemClock.elapsedRealtimeNanos()
        val flags=listOf(originalFlags(raw,now,startNs,previous),if(closing)"SOURCE_INACTIVE" else "").filter(String::isNotEmpty).joinToString("|")
        if(raw.elapsedRealtimeNanos<=now && raw.elapsedRealtimeNanos>(previous?.elapsedRealtimeNanos ?: 0L))previous=raw
        val source=state.value.source.name
        val f=NavFix(GeoPoint(raw.latitude,raw.longitude),raw.elapsedRealtimeNanos,if(raw.hasAccuracy()) raw.accuracy.toDouble() else null,flags,source)
        val decision=if(closing) Selection(selector.selected,false,"SOURCE_INACTIVE") else selector.consider(f,now)
        if(!closing) publishPosition(now)
        write {val id=journal.save(visit,raw,now,flags,source,stream)
            if(decision.accepted) lastSelectedId=id
            journal.decision(id,decision.copy(selected=decision.selected?.copy(observationId=lastSelectedId ?: 0)),JSONObject().put("input",source).put("accepted",decision.accepted))}
    }
    private fun network():String{
        if(!online)return "Offline · Phone GPS"
        val c=cm.getNetworkCapabilities(cm.activeNetwork) ?: return "No internet · GPS active"
        val wifi=c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);val cell=c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        if(!(wifi||cell)||!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)||!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return "No internet · GPS active"
        val dbm=if(Build.VERSION.SDK_INT>=29)c.signalStrength else Int.MIN_VALUE
        val level=if(cell && Build.VERSION.SDK_INT>=28)runCatching {getSystemService(TelephonyManager::class.java).signalStrength?.level}.getOrNull() else null
        val wifiDbm=if(wifi && dbm==Int.MIN_VALUE) runCatching { applicationContext.getSystemService(android.net.wifi.WifiManager::class.java).connectionInfo.rssi }.getOrNull() else null
        val weak=(wifiDbm!=null && wifiDbm in -126..-80) || (dbm in -150..(if(wifi)-80 else -110)) || level==1
        return if(weak) "Weak internet · GPS active" else "Online · Connected"
    }
    internal var readNetworkStatus:()->String={network()}
    private fun refresh(now:Long){
        val chip=readNetworkStatus()
        publishPosition(now,chip)
        if(chip!=lastChip){lastChip=chip;write {journal.event(visit,"NETWORK",JSONObject().put("state",chip))}}
    }
    private fun publishPosition(now:Long,chip:String=state.value.network){
        val f=selector.selected
        val status=when {
            ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED -> "Permission needed"
            !LocationManagerCompat.isLocationEnabled(lm) || (!online && !lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) -> "Location off"
            f==null -> "Finding you"
            !currentPosition(f,now) -> "Stale"
            f.accuracy!!>10 -> "Approximate"
            else -> "Following you"
        }
        state.value=state.value.copy(fix=f,nowNs=now,status=status,network=chip)
        val line="$status · $chip"
        if(lastNotification!=line){lastNotification=line;runCatching {getSystemService(NotificationManager::class.java).notify(1,notification(line))}}
    }
    private var lastNotification=""
    private val tick=object:Runnable {override fun run(){if(!closing){refresh(SystemClock.elapsedRealtimeNanos());handler.postDelayed(this,500)}}}
    private fun end(message:String){
        if(closing)return
        closing=true;state.value=state.value.copy(closing=true,status=message)
        handler.removeCallbacks(tick)
        try {
            if(online)sub?.cancel() else lm.removeUpdates(this)
        } catch(e:Exception){
            closing=false;state.value=state.value.copy(closing=false,status="Could not stop location · tap Stop again")
            return
        }
        handler.post {finishJournal(message)}
    }
    private fun finishJournal(message:String){
        writer.execute {try {if(visit!=0L)journal.end(visit,if(message=="Stopped") "Finished" else "Interrupted")}finally{
            journal.close();handler.post {state.value=state.value.copy(status=if(failed)"Storage error · check free space" else message);stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
        }}
        writer.shutdown()
    }
    override fun onDestroy(){
        if(closing){
            state.value=GuideState(status=state.value.status)
            worker.quitSafely()
        } else handler.post {
            end("Interrupted")
            handler.post {
                state.value=GuideState(status="Interrupted")
                worker.quitSafely()
            }
        }
        super.onDestroy()
    }
}
