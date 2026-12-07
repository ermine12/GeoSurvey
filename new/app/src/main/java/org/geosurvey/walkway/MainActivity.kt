package org.geosurvey.walkway

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.*

private val Green=Color(0xFF12634B)
private val Blue=Color(0xFF1264D1)

class MainActivity: ComponentActivity() {
    private var requestedB=true
    private var requestedPath=PathCatalog.covered.id
    private var requestedSource=PositionSource.GPS
    private var requestedNavigation=true
    private var launchMessage by mutableStateOf<String?>(null)
    private val permissionRequest=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if(precise()) launchGuide() else launchMessage="Allow precise location to see where you are. You can still view the walkway without it."
    }
    private val exportRequest=registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if(uri!=null && !GuideStateStore.state.value.running && !EvidenceExportState.busy.value) {
            EvidenceExportState.busy.value=true
            launchMessage="Saving walk evidence…"
            Thread {
                val result=runCatching {contentResolver.openOutputStream(uri)?.use {exportEvidence(applicationContext,it)} ?: error("Cannot open export")}
                EvidenceExportState.busy.value=false
                runOnUiThread {launchMessage=if(result.isSuccess) "Walk evidence saved. It includes all location history from this app." else "Export failed. Saved readings are still on the phone; choose another destination and try again."}
            }.start()
        }
    }
    private fun precise()=ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
    private fun launchGuide() {
        if(EvidenceExportState.busy.value) {launchMessage="Wait for evidence export to finish, then start location.";return}
        val lm=getSystemService(LocationManager::class.java)
        if(requestedSource==PositionSource.GPS && !lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            launchMessage="This phone does not offer Satellite GPS. Choose Google assisted positioning if it is available.";return
        }
        if(!runCatching { if(requestedSource==PositionSource.GPS) lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
            else androidx.core.location.LocationManagerCompat.isLocationEnabled(lm) }.getOrDefault(false)) {
            launchMessage="Turn on phone location, then try again.";return
        }
        try {
            launchMessage=null
            ContextCompat.startForegroundService(this,Intent(this,GuideService::class.java)
                .setAction(if(requestedNavigation) "GUIDE" else "LOCATE")
                .putExtra("source",requestedSource.name).putExtra("toB",requestedB).putExtra("routeId",requestedPath))
        } catch(e: RuntimeException) { launchMessage="Could not start guidance. Check location permission in app settings and try again." }
    }
    private fun requestPosition(id: String,b: Boolean,source: PositionSource,navigate: Boolean) {
        requestedPath=id;requestedB=b;requestedSource=source;requestedNavigation=navigate
        if(!precise() || (Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)) {
            val permissions=mutableListOf(Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION)
            if(Build.VERSION.SDK_INT>=33) permissions+=Manifest.permission.POST_NOTIFICATIONS
            permissionRequest.launch(permissions.toTypedArray())
        } else launchGuide()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedB=savedInstanceState?.getBoolean("requestedB",true) ?: true
        requestedPath=savedInstanceState?.getString("requestedPath") ?: PathCatalog.covered.id
        requestedNavigation=savedInstanceState?.getBoolean("requestedNavigation",true) ?: true
        requestedSource=runCatching { PositionSource.valueOf(savedInstanceState?.getString("requestedSource")
            ?: "GPS") }.getOrDefault(PositionSource.GPS)
        enableEdgeToEdge()
        val routes=runCatching { PathCatalog.paths.map { Route.load(this,it.id) } }.getOrElse {
            setContent { MaterialTheme { Text("The walkway file could not be opened. Reinstall the app update; no navigation is available.",Modifier.padding(32.dp)) } };return
        }
        val unfinished=getSharedPreferences("guide",MODE_PRIVATE).getBoolean("unfinished",false)
        setContent {
            MaterialTheme(colorScheme=lightColorScheme(primary=Green,background=Color(0xFFF7F9F4),surface=Color(0xFFF7F9F4))) {
                val state by GuideStateStore.state.collectAsStateWithLifecycle()
                val exporting by EvidenceExportState.busy.collectAsStateWithLifecycle()
                GuideScreen(routes,state,launchMessage,unfinished,
                    initialSource=requestedSource,googleReady=googleAvailable(this),
                    onStart={ id,b,source -> requestPosition(id,b,source,true) },
                    onLocate={ source -> requestPosition(requestedPath,requestedB,source,false) },
                    onStop={ startService(Intent(this,GuideService::class.java).setAction("STOP")) },
                    onLocationSettings={ startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
                    onAppSettings={ startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) },
                    onAssistance={ enabled ->
                        requestedSource=if(enabled) PositionSource.ASSISTED else PositionSource.GPS
                        if(state.running) startService(Intent(this,GuideService::class.java).setAction("ASSISTANCE").putExtra("enabled",enabled))
                        else if(enabled) requestPosition(requestedPath,requestedB,requestedSource,false)
                    },
                    onExport={exportRequest.launch("walkway-evidence-${System.currentTimeMillis()}.zip")},exporting=exporting)
            }
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("requestedB",requestedB)
        outState.putString("requestedPath",requestedPath)
        outState.putString("requestedSource",requestedSource.name)
        outState.putBoolean("requestedNavigation",requestedNavigation)
        super.onSaveInstanceState(outState)
    }
}

@Composable
fun GuideScreen(routes: List<Route>,state: GuideState,message: String?,unfinished: Boolean,
                initialSource: PositionSource,googleReady: Boolean,onLocate: (PositionSource)->Unit,
                onStart: (String,Boolean,PositionSource)->Unit,onStop: ()->Unit,onLocationSettings: ()->Unit,onAppSettings: ()->Unit,onAssistance: (Boolean)->Unit={},onExport: ()->Unit={},exporting: Boolean=false) {
    var selectedB by rememberSaveable { mutableStateOf(true) }
    var selectedPath by rememberSaveable { mutableStateOf(PathCatalog.covered.id) }
    var selectedSource by rememberSaveable { mutableStateOf(initialSource.name) }
    var settings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.running) {if(!state.running) selectedSource=PositionSource.GPS.name}
    val guiding=state.running && state.navigating
    val source=if(state.running) {if(state.internetRequested) PositionSource.ASSISTED else PositionSource.GPS} else PositionSource.valueOf(selectedSource)
    LaunchedEffect(guiding,state.routeId) {
        if(guiding) {selectedPath=state.routeId;selectedB=state.toB}
    }
    val route=routes.first { it.info.id==if(guiding) state.routeId else selectedPath }
    var help by rememberSaveable { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    val toB=if(guiding) state.toB else selectedB
    val current=state.running && state.enabled && state.permission && currentPosition(state.fix,state.nowNs)
    val receivingUnusable=state.lastReceiptNs>0 && state.nowNs-state.lastReceiptNs in 0..5_000_000_000L && !current
    val title=when {
        state.error!=null -> "Guidance stopped"
        !state.running -> if(finished) "Walk finished" else "Where do you want to go?"
        !state.permission -> "Allow precise location"
        !state.enabled -> "Turn on phone location"
        !guiding -> if(current) "Your location is on the map" else if(receivingUnusable) "Waiting for a clearer position" else if(state.fix==null) "Finding you" else "Waiting for a new position"
        state.away -> "Check your walking direction"
        else -> state.cue?.title ?: "Finding your location"
    }
    val advice=when {
        state.error!=null -> state.error
        !state.running -> "Tap Find me to see your location. To walk a saved path, choose its end and tap Guide me."
        !state.permission -> "Guidance is paused. Open app settings and allow precise location."
        !state.enabled -> "Guidance is paused. Turn location back on to continue."
        !guiding -> if(current) "Your dot is a selected phone reading, even away from the path. Choose a path and an end for directions."
            else if(receivingUnusable) "Your phone is sending readings that are not suitable yet. Try a more open spot; the dot will return when readings are usable."
            else "Your phone is still trying to find you. Step outdoors, away from roofs and tall walls. GPS keeps searching while the app is running."
        state.away -> "You appear to be moving away from ${if(toB) "B" else "A"}. Check the map arrows before changing direction."
        else -> state.cue?.advice ?: "Stand near the walkway with a view of the sky."
    }
    Scaffold(containerColor=MaterialTheme.colorScheme.background,
        topBar={ Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Walkway Guide",fontSize=24.sp,fontWeight=FontWeight.Bold)
                Text("${route.info.name} · offline",fontSize=14.sp)
            }
            TextButton(onClick={help=true}) { Text("Help") }
        } },bottomBar={
            Surface(shadowElevation=6.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    if(guiding) {
                        Text("${route.info.name} · toward ${if(toB) "B" else "A"}",fontWeight=FontWeight.Bold)
                        Button(onClick={finished=true;onStop()},modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text("Finish guidance",fontSize=18.sp) }
                    } else {
                        if(state.running) TextButton(onClick=onStop,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {Text("Stop location")}
                        else OutlinedButton(onClick={finished=false;onLocate(source)},enabled=!exporting,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)) {Text("Find me",fontSize=18.sp)}
                        Button(onClick={finished=false;onStart(selectedPath,selectedB,source)},enabled=!exporting,modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) {
                            Text("Guide me to ${if(selectedB) "B" else "A"}",fontSize=18.sp)
                        }
                    }
                }
            }
        }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if(!guiding) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                routes.forEach { item ->
                    OutlinedButton(onClick={selectedPath=item.info.id;finished=false},enabled=!guiding,
                        modifier=Modifier.weight(1f).heightIn(min=52.dp)) {
                        Text("${if(route.info.id==item.info.id) "✓ " else ""}${item.info.name}",fontSize=16.sp)
                    }
                }
            }
            if(message!=null) {
                Text(message,color=MaterialTheme.colorScheme.error,fontSize=17.sp)
                Row { TextButton(onClick=onLocationSettings) {Text("Location settings")};TextButton(onClick=onAppSettings) {Text("App permissions")} }
            }
            if(unfinished && !state.running && !finished) Text("Your last guidance may have been interrupted. Start again when you are ready.",fontSize=16.sp)
            Surface(color=Color(0xFFE5EFE6),shape=MaterialTheme.shapes.large) {
                Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Text(title,fontSize=21.sp,fontWeight=FontWeight.Bold)
                    Text(if(guiding && !state.away && state.cue?.kind==GuideKind.FOLLOW) "Keep to the visible path. Your dot may drift." else advice,fontSize=16.sp)
                    if(state.running && state.permission && state.enabled) state.cue?.remaining?.let {
                        Text("About ${max(5, (round(it/5)*5).toInt())} m along the path",fontSize=24.sp,fontWeight=FontWeight.Bold)
                    }
                    if(state.running && (!state.enabled || !state.permission)) TextButton(onClick=if(!state.permission) onAppSettings else onLocationSettings) {Text("Open settings")}
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Internet assistance",fontSize=18.sp,fontWeight=FontWeight.Bold)
                    Text(if(state.running) "● ${state.assistanceStatus}" else "Off by default · GPS works offline",fontSize=14.sp,color=if(state.running && state.internetConnected) Blue else if(state.running) Color(0xFF9D2525) else Color.DarkGray)
                }
                Switch(enabled=!exporting,checked=source==PositionSource.ASSISTED,onCheckedChange={enabled ->
                    selectedSource=if(enabled) "ASSISTED" else "GPS";onAssistance(enabled)
                },modifier=Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).semantics {contentDescription="Internet assistance"})
            }
            key(route.info.id) { WalkwayMap(route,state,toB,onLocate={onLocate(source)}) }
            if(state.running) Text(if(state.internetConnected) "● Blue ring: internet connected. This does not mean accurate GPS." else "● Red ring: using offline mode. GPS can still work.",fontSize=14.sp,color=if(state.internetConnected) Blue else Color(0xFF9D2525))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick={selectedB=false},enabled=!guiding,modifier=Modifier.weight(1f).heightIn(min=52.dp)) {Text("${if(!toB) "✓ " else ""}To end A",fontSize=17.sp)}
                OutlinedButton(onClick={selectedB=true},enabled=!guiding,modifier=Modifier.weight(1f).heightIn(min=52.dp)) {Text("${if(toB) "✓ " else ""}To end B",fontSize=17.sp)}
            }
            TextButton(onClick={settings=true},modifier=Modifier.heightIn(min=48.dp)) {Text("How location and internet assistance work")}
            if(state.running) Text("Position used: ${state.source.label}. ${state.saved} readings saved.",fontSize=15.sp)
            OutlinedButton(onClick=onExport,enabled=!state.running && !exporting,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {Text("Export walk evidence")}
            Text(if(state.running) "Finish or stop location to export." else "Export includes all saved visits and original readings from this app. Share it only with people you choose.",fontSize=14.sp)
            Text(route.info.endpoints,fontSize=15.sp,fontWeight=FontWeight.Medium)
            Text("Showing ${route.info.name.lowercase()} at its recorded location. The two saved paths are separate; no connecting road is mapped.",fontSize=15.sp)
            if(state.running) {
                val age=state.fix?.let { max(0,(SystemClock.elapsedRealtimeNanos()-it.ns)/1_000_000_000) }
                Text(if(age==null) "Waiting for the first location." else "Last position: $age seconds ago. Phone's accuracy estimate: ${state.fix?.accuracy?.takeIf { it.isFinite() && it>0 }?.roundToInt()?.let { "about $it m" } ?: "unavailable"}.",fontSize=15.sp)
            }
            Text("Approx. ${route.length.roundToInt()} m long · ${route.info.attributes}\nPath conditions reported by you; position is unverified.",fontSize=14.sp,color=Color(0xFF43534B))
            Spacer(Modifier.height(8.dp))
        }
    }
    if(settings) AlertDialog(onDismissRequest={settings=false},confirmButton={TextButton(onClick={settings=false}){Text("Done")}},title={Text("How to find you")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("With the switch off, this app requests only Satellite GPS. It does not request Google assistance, even when you have internet.")
            Text("With the switch on, GPS keeps running. Android must report a working internet connection for a few seconds before we ask Google Play services for high-accuracy positions. Unstable connections are given time to settle. We select useful original readings; we do not average the two sources.")
            Text("If internet drops, Google requests stop and GPS continues. The ring turns red and a notification explains the change. When internet returns, assistance retries while your switch is still on. Allow notifications to hear or see alerts outside the app.")
            Text("Blue means internet is connected, not that your location is accurate or Google has supplied a position. The text says which source is being used. The wider grey circle is the phone’s accuracy estimate.")
            if(!googleReady) Text("Google positioning is unavailable on this phone. GPS remains available if supported. Internet alone cannot add Google Play services.")
            Text("This switch controls this app’s requests. Android and Google Play services may independently use network assistance or cached information under your phone settings. For a strict offline comparison, turn off Wi-Fi and mobile data in the phone settings.")
            Text("All delivered readings are saved, including ones not chosen for the dot. Neither proves you are on a 2–3 m wide path. The saved path itself may also be offset.")
        }
    })
    if(help) AlertDialog(onDismissRequest={help=false},confirmButton={TextButton(onClick={help=false}){Text("Got it")}},title={Text("Your first walk")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("1. Tap Find me and allow precise location. Your dot appears when the phone finds you, even far from these paths. Indoors this may take longer or fail; try outdoors.")
            Text("2. Choose Covered walkway or Dirt shortcut and end A or B, then tap Guide me. They are separate places; there is no known connecting route.")
            Text("Wait for your blue dot. Follow the arrows on the saved path toward the chosen letter. North is always at the top; turning the phone does not turn the map.")
            Text("3. The dot is a selected original phone reading. The wide grey circle is the phone’s estimated uncertainty, not a guarantee. A small blue ring means internet connected; a red ring means offline mode. It may extend beyond this narrow walkway.")
            Text("4. If location is lost or uncertain, directions pause. Stay on the real walkway. We cannot calculate a safe approach from outside this path.")
            Text("5. Near the chosen end, check the surroundings and tap Finish guidance. Endpoint names, doors and junctions are not known yet.")
            Text("Pinch or use + / − to zoom; drag to pan. Route shows the whole path; Me follows your phone position. A purple diamond is estimated progress on the saved path, not a corrected GPS reading. No diamond or remaining distance is shown when matching is uncertain. Guidance can continue with the screen locked; test this on your phone.")
            Text("Works without internet using the phone's GPS. No compass, step sensor or gyroscope is assumed. This is a field-test app, not a verified campus navigation map.")
        }
    })
}

@Composable
private fun WalkwayMap(route: Route,state: GuideState,toB: Boolean,onLocate: ()->Unit) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var onMe by remember { mutableStateOf(false) }
    var frozenCenter by remember { mutableStateOf<XY?>(null) }
    var centered by remember(state.startedNs) { mutableStateOf(false) }
    val fontScale=LocalDensity.current.fontScale
    val point=state.fix?.point?.takeIf { it.valid }
    val latestPoint by rememberUpdatedState(point)
    val fresh=state.running && state.permission && state.enabled && currentPosition(state.fix,state.nowNs)
    LaunchedEffect(fresh,centered) { if(fresh && !centered) {onMe=true;pan=Offset.Zero;centered=true} }
    val description="Map of ${route.info.name}. ${route.info.endpoints}. Arrows point toward ${if(toB) "B" else "A"}. ${if(point==null) "Your location is not available." else if(fresh) "Blue dot is your phone's reported position." else "Hollow marker is an uncertain or old position."}"
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Surface(shape=MaterialTheme.shapes.large,color=Color(0xFFEFF2E9)) {
            Canvas(Modifier.fillMaxWidth().height(if(state.running && state.navigating) 240.dp else 280.dp).semantics {contentDescription=description}
                .pointerInput(Unit) {detectTransformGestures { _,move,scale,_ ->
                    if(onMe && latestPoint!=null) {frozenCenter=route.xy(latestPoint!!);onMe=false}
                    zoom=(zoom*scale).coerceIn(.5f,8f);pan+=move
                }}) {
                val lowX=route.plane.minOf{it.x};val highX=route.plane.maxOf{it.x}
                val lowY=route.plane.minOf{it.y};val highY=route.plane.maxOf{it.y}
                val scale=min((size.width-100.dp.toPx())/(highX-lowX).coerceAtLeast(30.0),(size.height-96.dp.toPx())/(highY-lowY).coerceAtLeast(30.0)).toFloat()*zoom
                val center=if(onMe && point!=null) route.xy(point) else frozenCenter ?: XY((lowX+highX)/2,(lowY+highY)/2)
                fun screen(p: XY)=Offset(size.width/2+(p.x-center.x).toFloat()*scale,size.height/2-(p.y-center.y).toFloat()*scale)+pan
                val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textSize=16.dp.toPx()*fontScale;isFakeBoldText=true;color=android.graphics.Color.rgb(20,54,39) }
                // Light metric grid, not invented streets or buildings.
                val step=10*scale
                if(step>8) {
                    val origin=screen(XY(0.0,0.0))
                    var x=((origin.x%step)+step)%step
                    while(x<size.width) {drawLine(Color(0xFFDCE3D6),Offset(x,0f),Offset(x,size.height));x+=step}
                    var y=((origin.y%step)+step)%step
                    while(y<size.height) {drawLine(Color(0xFFDCE3D6),Offset(0f,y),Offset(size.width,y));y+=step}
                }
                val path=Path().apply {route.plane.forEachIndexed {i,p -> val q=screen(p);if(i==0) moveTo(q.x,q.y) else lineTo(q.x,q.y)}}
                drawPath(path,Color.White,style=Stroke(15.dp.toPx(),cap=StrokeCap.Round))
                drawPath(path,Green,style=Stroke(8.dp.toPx(),cap=StrokeCap.Round))
                for(s in listOf(20.0,45.0,70.0)) {
                    val a=screen(route.at(s));val b=screen(route.at(s+if(toB) 4 else -4));val v=b-a
                    val l=v.getDistance();if(l>0) {
                        val u=v/l;val normal=Offset(-u.y,u.x);val tip=a+u*7.dp.toPx()
                        drawLine(Color.White,tip,tip-u*9.dp.toPx()+normal*5.dp.toPx(),3.dp.toPx(),StrokeCap.Round)
                        drawLine(Color.White,tip,tip-u*9.dp.toPx()-normal*5.dp.toPx(),3.dp.toPx(),StrokeCap.Round)
                    }
                }
                listOf("A" to route.plane.first(),"B" to route.plane.last()).forEach { (letter,p) ->
                    val q=screen(p);drawCircle(if((letter=="B")==toB) Green else Color(0xFF54665E),18.dp.toPx(),q)
                    paint.color=android.graphics.Color.WHITE;paint.textAlign=android.graphics.Paint.Align.CENTER
                    drawContext.canvas.nativeCanvas.drawText(letter,q.x,q.y+6.dp.toPx(),paint)
                }
                if(fresh && state.navigating && state.estimatedAlong!=null) {
                    val q=screen(route.at(state.estimatedAlong));val r=12.dp.toPx()
                    val diamond=Path().apply {moveTo(q.x,q.y-r);lineTo(q.x+r,q.y);lineTo(q.x,q.y+r);lineTo(q.x-r,q.y);close()}
                    drawPath(diamond,Color(0xFF7C398E),style=Stroke(3.dp.toPx()))
                }
                if(point!=null) {
                    val q=screen(route.xy(point))
                    val radius=state.fix?.accuracy?.takeIf { it.isFinite() && it>0 }?.times(scale)?.toFloat()
                    if(fresh && radius!=null) {drawCircle(Color.Gray.copy(alpha=.12f),radius.coerceAtMost(5000f),q);drawCircle(Color.DarkGray.copy(alpha=.35f),radius.coerceAtMost(5000f),q,style=Stroke(1.dp.toPx()))}
                    drawCircle(if(state.internetConnected) Blue else Color(0xFFBA2929),15.dp.toPx(),q,style=Stroke(3.dp.toPx()))
                    drawCircle(Color.White,10.dp.toPx(),q)
                    if(fresh) drawCircle(Blue,7.dp.toPx(),q) else drawCircle(Color(0xFF856116),7.dp.toPx(),q,style=Stroke(3.dp.toPx()))
                }
                paint.color=android.graphics.Color.rgb(20,54,39);paint.textAlign=android.graphics.Paint.Align.LEFT
                drawContext.canvas.nativeCanvas.drawText("N ↑",16.dp.toPx(),28.dp.toPx(),paint)
                val bar=10*scale
                if(bar<size.width-40.dp.toPx()) {
                    val y=size.height-18.dp.toPx();drawLine(Color.DarkGray,Offset(16.dp.toPx(),y),Offset(16.dp.toPx()+bar,y),2.dp.toPx())
                    paint.textSize=12.dp.toPx()*fontScale
                    drawContext.canvas.nativeCanvas.drawText("10 m",16.dp.toPx(),y-6.dp.toPx(),paint)
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            TextButton(onClick={zoom=(zoom/1.5f).coerceAtLeast(.5f)},modifier=Modifier.semantics {contentDescription="Zoom out"}){Text("−",fontSize=24.sp)}
            TextButton(onClick={zoom=(zoom*1.5f).coerceAtMost(8f)},modifier=Modifier.semantics {contentDescription="Zoom in"}){Text("+",fontSize=24.sp)}
            TextButton(onClick={zoom=1f;pan=Offset.Zero;onMe=false;frozenCenter=null}) {Text("Route")}
            TextButton(onClick={onMe=true;pan=Offset.Zero;if(!state.running) onLocate()}) {Text("Me")}
        }
        Text(if(point==null) "Path arrows show your chosen direction. Waiting for your location." else if(fresh) "● Blue dot: your position estimate   •   Map points north ↑" else "○ Hollow dot: last position, currently uncertain",fontSize=14.sp)
        if(fresh && state.estimatedAlong!=null) Text("◇ Purple diamond: estimated progress on the path. The blue dot stays at the selected original phone position.",fontSize=14.sp)
        if(onMe && point!=null && route.project(point).distance>100) Text("You are away from this saved path. Tap Route to view it. No approach route is known.",fontSize=15.sp)
    }
}
