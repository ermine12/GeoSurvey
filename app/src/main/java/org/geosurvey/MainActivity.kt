package org.geosurvey

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.os.SystemClock
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private var refresh by mutableIntStateOf(0)
    override fun onResume() { super.onResume(); refresh++ }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db=SurveyDatabase.get(this); val engine=RecordingEngine.get(this)
        val prefs=getSharedPreferences("pilot-settings",MODE_PRIVATE)
        setContent {
            val scope=rememberCoroutineScope()
            val info=remember(refresh) { inventory(this) }
            val google=remember(refresh) { playReady(this) }
            var page by rememberSaveable { mutableStateOf("Home") }
            var detailId by rememberSaveable { mutableLongStateOf(-1) }
            var setup by rememberSaveable { mutableStateOf(false) }
            var resumeId by rememberSaveable { mutableLongStateOf(-1) }
            var finishConfirm by rememberSaveable { mutableStateOf(false) }
            var closePrevious by rememberSaveable { mutableStateOf(false) }
            var addPlace by rememberSaveable { mutableStateOf(false) }
            var noteSurvey by rememberSaveable { mutableLongStateOf(-1) }
            var busy by remember { mutableStateOf(false) }
            var result by rememberSaveable { mutableStateOf<String?>(null) }
            var now by remember { mutableLongStateOf(SystemClock.elapsedRealtimeNanos()) }
            val latest by remember { db.recording().latest() }.collectAsStateWithLifecycle(initialValue=null)
            val surveys by remember { db.field().surveys() }.collectAsStateWithLifecycle(initialValue=emptyList())
            val places by remember { db.field().places() }.collectAsStateWithLifecycle(initialValue=emptyList())
            val active=latest?.state=="Recording"
            val status by engine.walkingStatus.collectAsStateWithLifecycle()
            val error by engine.error.collectAsStateWithLifecycle()
            val message by engine.fieldMessage.collectAsStateWithLifecycle()
            val warning by engine.diagnosticWarning.collectAsStateWithLifecycle()
            val providerWarning by engine.providerWarning.collectAsStateWithLifecycle()
            val counts by engine.counts.collectAsStateWithLifecycle()
            val checkStart by ProbeService.startedNs.collectAsStateWithLifecycle()
            val viewedId=if(page=="Details") detailId else latest?.id ?: -1
            val viewed=surveys.firstOrNull { it.id==viewedId }
            val fixes by remember(viewedId) { db.field().fixes(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val streams by remember(viewedId) { db.recording().streams(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val marks by remember(viewedId) { db.field().marks(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val notes by remember(viewedId) { db.recording().notes(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val legs by remember(viewedId) { db.walking().observeLegs(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val sections by remember(viewedId) { db.walking().sections(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val flags by remember(viewedId) { db.walking().flags(viewedId) }.collectAsStateWithLifecycle(initialValue=emptyList())
            val totals by remember(viewedId) { db.walking().totals(viewedId) }.collectAsStateWithLifecycle(initialValue=WalkTotals(0,0,0))
            val gaps by remember(viewedId) { db.walking().observedGaps(viewedId) }.collectAsStateWithLifecycle(initialValue=0)
            val feedback=remember { SurveyFeedback(this) }
            var alertMode by remember { mutableStateOf(feedback.mode) }
            var mode by rememberSaveable { mutableStateOf(runCatching { PositionMode.valueOf(prefs.getString("mode","BOTH")!!) }.getOrDefault(PositionMode.BOTH)) }
            var primary by rememberSaveable { mutableStateOf(prefs.getString("primary","GPS") ?: "GPS") }
            var exportId by rememberSaveable { mutableLongStateOf(-1) }
            var format by rememberSaveable { mutableStateOf("ZIP") }
            LaunchedEffect(Unit) { var tick=0; while(true) { now=SystemClock.elapsedRealtimeNanos(); if(tick++%5==0) refresh++; delay(1000) } }
            BackHandler(page!="Home") { page="Home" }
            val askLocation=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
            val askNotifications=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refresh++ }
            fun chooseAlert(value: String) { alertMode=value; feedback.mode=value
                if(value!="silent" && Build.VERSION.SDK_INT>=33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
            fun phoneSettings() { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName"))) }
            val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
                if(uri!=null) scope.launch { busy=true; result=try {
                    if(exportId==0L) "Saved ${FieldExport.writePlaces(this@MainActivity,uri)} places"
                    else if(format=="ZIP") DiagnosticExport.write(this@MainActivity,exportId,uri)
                    else "Saved ${FieldExport.write(this@MainActivity,exportId,uri,format)} original measurements"
                } catch(e:Exception) { "Export failed. Your survey is still on this phone. ${e.message}" }; busy=false }
            }
            fun export(id: Long,type: String) { exportId=id; format=type
                create.launch(if(id==0L) "geosurvey-places.csv" else SurveySharing.filename(this,id,type.lowercase())) }
            fun share(id: Long) { scope.launch { busy=true; result="Preparing the survey package…"
                try { val intent=SurveySharing.intent(this@MainActivity,id)
                    startActivity(Intent.createChooser(intent,"Share survey for review")); result="Package checked. Choose a recipient in the sharing window. Includes private route and notes."
                } catch(e:Exception) { result="Could not share. Your survey remains saved. ${e.message}" }; busy=false
            } }
            fun prepare(id: Long?) {
                val intent=Intent(this,RecordingService::class.java).putExtra("mode",mode.name).putExtra("primarySource",primary)
                    .putExtra("requestedNs",SystemClock.elapsedRealtimeNanos()).putExtra("requestedMs",System.currentTimeMillis())
                if(id!=null) intent.putExtra("resume",id)
                try { ContextCompat.startForegroundService(this,intent); page="Walk"; result=null }
                catch(e:Exception) { result="Could not begin. Check phone Location and permission, then try again." }
            }
            fun newSetup(id: Long?=null) { resumeId=id ?: -1; setup=true }
            val currentStatus=status.takeIf { active && it.walkId==latest?.id && it.segment==latest?.segment }
            val running=currentStatus?.preparing==false
            val canStart=currentStatus?.let { it.canStart && now<=it.readyUntilNs && now-it.updatedNs<=3*SECOND } == true
            MaterialTheme(colorScheme=lightColorScheme(primary=Color(0xFF075E50))) {
                Scaffold(bottomBar={ Column {
                    if(active) Surface(shadowElevation=8.dp,tonalElevation=3.dp) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            if(page!="Walk") TextButton(onClick={page="Walk"},modifier=Modifier.fillMaxWidth()) { Text("Return to current walk") }
                            if(!running) Button(onClick={latest?.let { engine.startWalking(it.id) }},enabled=canStart && error==null,
                                modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text(if(canStart) "Start walking" else "Finding your starting point…") }
                            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                if(running) OutlinedButton(onClick={latest?.let { engine.finish(it.id,true) }},modifier=Modifier.weight(1f).heightIn(min=56.dp)) { Text("Pause") }
                                Button(onClick={finishConfirm=true},modifier=Modifier.weight(1f).heightIn(min=56.dp)) { Text(if(running) "Finish walk" else "Finish this attempt") }
                            }
                        }
                    }
                    NavigationBar { listOf("Home","Surveys","Places","Settings").forEach { name ->
                        NavigationBarItem(selected=page==name || name=="Surveys" && page in listOf("Walk","Details"),onClick={page=name},
                            icon={Icon(painterResource(when(name){"Home"->R.drawable.ic_home;"Surveys"->R.drawable.ic_survey;"Places"->R.drawable.ic_place;else->R.drawable.ic_settings}),null)},label={Text(name)})
                    } }
                } }) { inset ->
                    Column(Modifier.padding(inset).safeDrawingPadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        if(active) NoticeCard(if(error!=null) "Recording needs attention" else currentStatus?.title ?: "Opening your survey",
                            if(error!=null) "Some data may not be saved. Finish this attempt and open Help & diagnostics. Do not clear app data."
                            else currentStatus?.instruction ?: "Stay here while the recorder starts.")
                        if(latest?.state=="Interrupted") NoticeCard("Your previous walk was interrupted","Saved measurements remain. Resume it explicitly or finish it before starting a new survey.")
                        if(!active && error!=null) NoticeCard("Recording needs attention","A recording or saving problem was reported. Open Help & diagnostics for the reason. Preserve your surveys; do not clear app data.")
                        warning?.let { Text(it) }
                        if(active) providerWarning?.let { NoticeCard("One position source stopped",it) }
                        when(page) {
                            "Home" -> {
                                Text("GeoSurvey",style=MaterialTheme.typography.headlineLarge)
                                Text("Record a campus path. Mark what you find.")
                                if(active) Button(onClick={page="Walk"},modifier=Modifier.fillMaxWidth().heightIn(min=64.dp)) { Text("Open current walk") }
                                else {
                                    if(latest?.state in listOf("Paused","Interrupted")) {
                                        Button(onClick={newSetup(latest!!.id)},modifier=Modifier.fillMaxWidth().heightIn(min=56.dp)) { Text("Resume survey ${latest!!.id}") }
                                        Text("Started ${DateFormat.getDateTimeInstance().format(Date(latest!!.openedMs))}")
                                    }
                                    Button(onClick={if(latest?.state in listOf("Paused","Interrupted")) closePrevious=true else newSetup()},enabled=checkStart==null,
                                        modifier=Modifier.fillMaxWidth().heightIn(min=64.dp)) { Text("New survey") }
                                }
                                Text("1. Find your starting point.  2. Press Start walking.  3. Finish and share for review.")
                                if(checkStart!=null) Text("A location check is running. End it in Help & diagnostics before starting a walk.")
                                OutlinedButton(onClick={addPlace=true},modifier=Modifier.fillMaxWidth()) { Text("Name a place") }
                                Text("${surveys.size} surveys · ${places.size} named places")
                                TextButton(onClick={page="Diagnostics"}) { Text("Help & diagnostics") }
                            }
                            "Walk", "Details" -> viewed?.let { w ->
                                val leg=legs.firstOrNull { it.walkId==w.id && it.segment==w.segment }
                                val current=streams.filter { it.walkId==w.id && it.segment==w.segment }
                                val source=current.firstOrNull { it.source==(leg?.primarySource ?: "GPS") } ?: current.firstOrNull()
                                val rows=fixes.filter { it.streamId==source?.id }
                                val route=if(leg==null) rows else rows.filter(leg::includes)
                                val review=flags.map { it.fixId }.toSet()
                                val thisActive=active && w.id==latest?.id
                                val waitingToSave=streams.filter { it.walkId==w.id }.sumOf { counts[it.id]?.pending ?: 0 }
                                Text(if(thisActive) "Your walk" else "Survey ${w.id} · ${w.state}",style=MaterialTheme.typography.headlineMedium)
                                if(waitingToSave>0) Text("Saving: $waitingToSave received measurements are waiting. Sharing becomes available when saving finishes.")
                                if(!thisActive && w.state=="Stopped" && waitingToSave==0L) NoticeCard("Walk saved on this phone",
                                    "${totals.walking} walking measurements · ${totals.total-totals.walking} starting-point checks. ${totals.review} measurements need checking. Saved does not mean geographically verified.")
                                if(leg!=null && leg.walkingStartNs==null) Text("No walking route started in this part. Starting-point readings are preserved.")
                                if(leg==null) Text("Older recording: starting-point checks were not separated from walking.")
                                val end=leg?.endNs ?: now.takeIf { thisActive }
                                val elapsed=leg?.walkingStartNs?.let { start -> end?.let { (it-start).coerceAtLeast(0)/SECOND } }
                                Text("${elapsed?.let { "${it/60} min ${it%60} sec in this part" } ?: "Walking duration unavailable"} · ${totals.total} measurements saved on this phone",style=MaterialTheme.typography.titleMedium)
                                if(!thisActive) Text("$gaps recorded gaps across sources · ${sections.count { it.state=="Unfinished" }} sections without an end. Other missing intervals may be unknown.")
                                if(source!=null) Text("Displayed path: ${if(source.source=="GPS") "Standard (satellite)" else "Google assisted"}. Additional sources stay separate.")
                                if(thisActive && current.size>1) current.filter { it.id!=source?.id }.forEach { other ->
                                    val last=fixes.lastOrNull { it.streamId==other.id }
                                    val recent=last?.let { isRecent(it.original.fixNs,now,other.startNs) } == true
                                    Text("${if(other.source=="GPS") "Standard" else "Google assisted"} comparison: ${counts[other.id]?.committed ?: other.committed} saved. ${if(recent) "Positions arriving; accuracy not verified." else "No recent position from this source. Its missing parts stay missing."}")
                                }
                                WalkingMap(route,marks.filter { it.walkId==w.id },review)
                                if(thisActive && running) {
                                    val open=sections.firstOrNull { it.walkId==w.id && it.state=="Open" }
                                    if(open!=null) Button(onClick={engine.section(open.kind)},modifier=Modifier.fillMaxWidth().heightIn(min=60.dp)) { Text("End ${open.kind.lowercase()}") }
                                    else {
                                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                            Button(onClick={engine.section("Shortcut")},modifier=Modifier.weight(1f).heightIn(min=56.dp)) { Text("Start shortcut") }
                                            OutlinedButton(onClick={engine.section("Stairs")},modifier=Modifier.weight(1f).heightIn(min=56.dp)) { Text("Start stairs") }
                                        }
                                        OutlinedButton(onClick={engine.section("Pedestrian path")},modifier=Modifier.fillMaxWidth()) { Text("Start path section") }
                                    }
                                    listOf("Entrance","Gate","Junction").forEach { kind -> OutlinedButton(onClick={engine.mark(kind)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text("Mark $kind") } }
                                    Button(onClick={addPlace=true},modifier=Modifier.fillMaxWidth()) { Text("Name this place") }
                                }
                                if(!thisActive && w.id==latest?.id && w.state in listOf("Paused","Interrupted")) {
                                    Button(onClick={newSetup(w.id)},modifier=Modifier.fillMaxWidth()) { Text("Resume this survey") }
                                    OutlinedButton(onClick={engine.finish(w.id,false)},modifier=Modifier.fillMaxWidth()) { Text("Finish this survey") }
                                }
                                message?.let { Text(it) }
                                OutlinedButton(onClick={noteSurvey=w.id},modifier=Modifier.fillMaxWidth()) { Text("Note an event or problem") }
                                sections.filter { it.walkId==w.id }.forEach { section -> Text("${section.kind}: ${when(section.state){"Open"->"In progress — mark its end";"Unfinished"->"End not marked — needs checking";else->if(section.needsReview) "Saved — needs checking" else "Start and end saved"}}") }
                                marks.filter { it.walkId==w.id }.take(8).forEach { Text("${it.kind}: ${if(it.needsRevisit) "Location missing — revisit" else "Saved point — needs geographical verification"}") }
                                notes.filter { it.walkId==w.id }.forEach { e -> runCatching { org.json.JSONObject(e.detail) }.getOrNull()?.let { Text("${DateFormat.getTimeInstance().format(Date(it.optLong("occurredUtcMs",e.utcMs)))}${if(it.optBoolean("approximateTime")) " (approximate)" else ""} · ${it.optString("text")}") } }
                                if(!thisActive) {
                                    Button(onClick={share(w.id)},enabled=!busy && waitingToSave==0L,modifier=Modifier.fillMaxWidth().heightIn(min=60.dp)) { Text("Share survey for review") }
                                    OutlinedButton(onClick={export(w.id,"ZIP")},enabled=!busy && waitingToSave==0L,modifier=Modifier.fillMaxWidth()) { Text("Save diagnostic ZIP") }
                                }
                                Explanation("More recording details") {
                                    Text("Raw distance in this view: ${"%.0f".format(rawMetres(route))} m. Includes position noise; not verified walking distance. View limited to the latest 1,500 survey observations.")
                                    streams.forEach { s -> Text("${s.source} part ${s.segment}: ${counts[s.id]?.committed ?: s.committed} saved; ${counts[s.id]?.pending ?: 0} pending; ${counts[s.id]?.failed ?: s.failed} failed") }
                                    if(!thisActive && waitingToSave==0L) Row { TextButton(onClick={export(w.id,"CSV")}) { Text("Original CSV") }; TextButton(onClick={export(w.id,"GPX")}) { Text("Original GPX") } }
                                    TextButton(onClick={page="Diagnostics"}) { Text("Open diagnostics") }
                                }
                            } ?: Text("Opening the survey…")
                            "Surveys" -> {
                                Text("Saved surveys",style=MaterialTheme.typography.headlineMedium)
                                surveys.forEach { w -> Card { Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                    Text("Survey ${w.id} · ${if(w.state=="Recording") "Active" else w.state}",style=MaterialTheme.typography.titleLarge)
                                    Text(DateFormat.getDateTimeInstance().format(Date(w.openedMs)))
                                    Button(onClick={detailId=w.id;page=if(w.state=="Recording") "Walk" else "Details"},modifier=Modifier.fillMaxWidth()) { Text(if(w.state=="Recording") "Open current walk" else "Review and share") }
                                } } }
                            }
                            "Places" -> {
                                Text("Named places",style=MaterialTheme.typography.headlineMedium)
                                Button(onClick={addPlace=true},modifier=Modifier.fillMaxWidth()) { Text("Name a place") }
                                places.forEach { p -> Card { Column(Modifier.fillMaxWidth().padding(14.dp)) { Text(p.name,style=MaterialTheme.typography.titleLarge);Text("${p.category} · ${if(p.occupationStartNs!=null && p.occupationEndNs==null) "Stay here: collecting for 45 seconds" else if(p.needsRevisit) "Needs a revisit" else "Location saved — needs checking"}");Text(p.notes);if(p.photoUri!=null) Text("Photo attached") } } }
                                TextButton(onClick={export(0,"CSV")}) { Text("Save places CSV") }
                            }
                            "Diagnostics" -> {
                                Text("Help & diagnostics",style=MaterialTheme.typography.headlineMedium)
                                Text("Optional troubleshooting. You do not need to run a satellite check before every walk.")
                                GpsHealthScreen(db,info,viewed,streams,fixes,counts,error,now,
                                    requestPermission={askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))},
                                    appSettings={phoneSettings()},locationSettings={startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))},
                                    startCheck={runCatching { ContextCompat.startForegroundService(this@MainActivity,Intent(this@MainActivity,ProbeService::class.java)) }.onFailure { result="Could not begin the check. Check Location permissions." }},
                                    stopCheck={stopService(Intent(this@MainActivity,ProbeService::class.java))},openSurveys={page=if(active) "Walk" else "Home"})
                            }
                            else -> {
                                Text("Settings",style=MaterialTheme.typography.headlineMedium)
                                AlertOptions(alertMode,feedback.available(),::chooseAlert,{result=feedback.alert("GeoSurvey test alert","Test only. This does not mean your location is ready.")})
                                TextButton(onClick={phoneSettings()}) { Text("Phone notification settings") }
                                Text("Comparison is the pilot default. Both sources are saved separately; this does not guarantee better accuracy.")
                                TextButton(onClick={page="Diagnostics"}) { Text("Help, satellite check & advanced diagnostics") }
                                Text("Offline map background is not included yet. The path view works without internet; no automatic road snapping is used.")
                            }
                        }
                        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        result?.let { Text(it) }
                    }
                }
                if(setup) SurveySetup(resumeId>0,mode,primary,google,info,checkStart!=null,alertMode,feedback.available(),
                    changeMode={mode=it;primary=it.sources.first()},changePrimary={primary=it},changeAlert=::chooseAlert,
                    testAlert={feedback.alert("GeoSurvey test alert","Test only. Choose Start walking separately.")},
                    permission={askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))},
                    location={startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))},dismiss={setup=false},begin={
                        prefs.edit().putString("mode",mode.name).putString("primary",primary).apply()
                        setup=false;prepare(resumeId.takeIf { it>0 })
                    },resumeMode=latest?.mode)
                if(finishConfirm) AlertDialog(onDismissRequest={finishConfirm=false},title={Text("Finish this walk?")},text={Text("Your saved measurements stay on this phone. Any section without an end will need checking.")},confirmButton={Button(onClick={latest?.let { detailId=it.id;engine.finish(it.id,false) };finishConfirm=false;page="Details"}){Text("Finish and save")}},dismissButton={TextButton(onClick={finishConfirm=false}){Text("Keep recording")}})
                if(closePrevious) AlertDialog(onDismissRequest={closePrevious=false},title={Text("Start a separate survey?")},text={Text("This finishes survey ${latest?.id} and keeps its data. The new walk will have its own survey number.")},confirmButton={Button(onClick={latest?.let { engine.finish(it.id,false) };closePrevious=false;newSetup()}){Text("Finish previous & create new")}},dismissButton={TextButton(onClick={closePrevious=false}){Text("Cancel")}})
                if(addPlace) PlaceEditor(running,{addPlace=false}) { name,category,notes,photo,occupy -> engine.place(name,category,notes,photo,occupy);addPlace=false }
                if(noteSurvey>0) EventNoteEditor({noteSurvey=-1}) { text,ago -> engine.note(noteSurvey,text,ago);noteSurvey=-1 }
            }
        }
    }
}

internal fun rawMetres(points: List<WalkFix>): Double = points.zipWithNext().sumOf { (a,b) ->
    val x=Point(a.original.latitude ?: return@sumOf 0.0,a.original.longitude ?: return@sumOf 0.0)
    val y=Point(b.original.latitude ?: return@sumOf 0.0,b.original.longitude ?: return@sumOf 0.0)
    if(!x.valid || !y.valid || !continuous(a,b)) 0.0 else x.distance(y)
}
