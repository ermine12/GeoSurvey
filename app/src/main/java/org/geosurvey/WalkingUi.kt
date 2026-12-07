package org.geosurvey

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.hypot

@Composable fun NoticeCard(title: String, instruction: String) {
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,style=MaterialTheme.typography.headlineSmall)
        Text(instruction,style=MaterialTheme.typography.bodyLarge)
    } }
}

@Composable fun AlertOptions(mode: String, available: Boolean, change: (String)->Unit, test: ()->Unit) {
    Text("How should the phone alert you?",style=MaterialTheme.typography.titleMedium)
    listOf("vibrate" to "Vibration", "sound" to "Sound and vibration", "silent" to "On-screen only (silent)").forEach { (value,label) ->
        OutlinedButton(onClick={change(value)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text("${if(mode==value) "✓ " else ""}$label") }
    }
    if(!available && mode!="silent") Text("Notifications are blocked. Enable them in phone settings; otherwise alerts stay silent.")
    TextButton(onClick=test,modifier=Modifier.heightIn(min=48.dp)) { Text("Test selected alert") }
    Text("Phone volume, notification settings and Do Not Disturb can silence alerts. Check that you actually feel or hear this test.")
}

@Composable fun SurveySetup(resume: Boolean, mode: PositionMode, primary: String, google: Boolean,
    info: Inventory, checking: Boolean, alert: String, notifications: Boolean,
    changeMode: (PositionMode)->Unit, changePrimary: (String)->Unit, changeAlert: (String)->Unit,
    testAlert: ()->String, permission: ()->Unit, location: ()->Unit, dismiss: ()->Unit, begin: ()->Unit, resumeMode: String?) {
    var choseAlert by rememberSaveable { mutableStateOf(false) }
    var testResult by rememberSaveable { mutableStateOf<String?>(null) }
    val selected=if(resume) PositionMode.valueOf(resumeMode ?: mode.name) else mode
    val eligible=info.access==Access.Precise && info.locationOn &&
        ("GPS" !in selected.sources || info.canProbe) && ("FUSED" !in selected.sources || google) && !checking
    AlertDialog(onDismissRequest=dismiss,title={Text(if(resume) "Resume your survey" else "New survey")},
        text={ Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("First we find your starting point. Your walking route begins only when you press Start walking on the next screen.")
            AlertOptions(alert,notifications,{choseAlert=true;changeAlert(it)},{testResult=testAlert()})
            testResult?.let { Text(it) }
            if(!choseAlert) Text("Choose an alert option above, including silent if that is what you want.")
            if(info.access!=Access.Precise) Button(onClick=permission) { Text("Allow precise location") }
            if(!info.locationOn || "GPS" in selected.sources && !info.gpsEnabled) Button(onClick=location) { Text("Turn on phone Location") }
            if(checking) Text("End the one-minute check before starting this survey.")
            Text("Collection: ${selected.friendlyName()}")
            if("FUSED" in selected.sources && !google) {
                Text("Google positioning is unavailable on this phone. Nothing will switch automatically.")
                if(!resume) Button(onClick={changeMode(PositionMode.GPS)}) { Text("Use standard only for this survey") }
                else Text("Finish this old survey first, then create a standard-only survey.")
            }
            if(!resume) Explanation("Collection choices") {
                PositionMode.entries.forEach { choice ->
                    OutlinedButton(onClick={changeMode(choice)},modifier=Modifier.fillMaxWidth()) { Text("${if(mode==choice) "✓ " else ""}${choice.friendlyName()}") }
                }
                Text("Comparison saves two sources separately. It does not combine them or guarantee better accuracy.")
                if(mode==PositionMode.BOTH) {
                    Text("Choose the source for the displayed path and starting-point check. It stays fixed throughout this survey.")
                    listOf("GPS" to "Standard satellite path", "FUSED" to "Google assisted path").forEach { (value,label) ->
                        OutlinedButton(onClick={changePrimary(value)},modifier=Modifier.fillMaxWidth()) { Text("${if(primary==value) "✓ " else ""}$label") }
                    }
                }
            }
            if(resume) Text("The previous survey's sources stay selected. A new part begins after you confirm Start walking.")
        } },confirmButton={Button(onClick=begin,enabled=eligible && choseAlert) { Text("Find my starting point") }},
        dismissButton={TextButton(onClick=dismiss) { Text("Cancel") }})
}

@Composable fun WalkingMap(fixes: List<WalkFix>, marks: List<FieldMark>, review: Set<Long>) {
    var zoom by remember(fixes.firstOrNull()?.streamId) { mutableFloatStateOf(1f) }
    var pan by remember(fixes.firstOrNull()?.streamId) { mutableStateOf(Offset.Zero) }
    Card { Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Your recorded path",style=MaterialTheme.typography.titleMedium)
        if(fixes.isEmpty()) Text("Your walking path will appear after you press Start walking and new positions are saved.")
        Canvas(Modifier.fillMaxWidth().height(240.dp).clipToBounds()
            .semantics { contentDescription="Recorded path, ${fixes.size} visible observations. Crosses mark positions needing review. Start is a square; latest position is a diamond. North is up." }
            .pointerInput(Unit) { detectTransformGestures { _,movement,scale,_ -> zoom=(zoom*scale).coerceIn(1f,8f);pan+=movement } }) {
            val points=sketchPoints(fixes,size.width.toDouble(),size.height.toDouble())
            fun position(p: SketchPoint)=Offset((p.x.toFloat()-size.width/2)*zoom+size.width/2+pan.x,(p.y.toFloat()-size.height/2)*zoom+size.height/2+pan.y)
            val indices=fixes.mapIndexed { i,f -> f.id to i }.toMap()
            points.zipWithNext().forEach { (a,b) ->
                if(a.fix.suitable() && b.fix.suitable() && a.fix.id !in review && b.fix.id !in review && continuous(a.fix,b.fix) && indices[b.fix.id]==(indices[a.fix.id] ?: -2)+1)
                    drawLine(Color(0xFF075E50),position(a),position(b),3.dp.toPx())
            }
            points.forEach { p ->
                val center=position(p)
                if(p.fix.suitable() && p.fix.id !in review) drawCircle(Color(0xFF075E50),2.dp.toPx(),center)
                else { val d=4.dp.toPx();drawLine(Color(0xFF9A4C00),center-Offset(d,d),center+Offset(d,d),2.dp.toPx());drawLine(Color(0xFF9A4C00),center-Offset(d,-d),center+Offset(d,-d),2.dp.toPx()) }
                if(marks.any { it.fixId==p.fix.id }) drawCircle(Color(0xFF183A80),8.dp.toPx(),center,style=Stroke(3.dp.toPx()))
            }
            points.firstOrNull()?.let { val q=position(it);drawRect(Color.Black,q-Offset(6.dp.toPx(),6.dp.toPx()),Size(12.dp.toPx(),12.dp.toPx()),style=Stroke(2.dp.toPx())) }
            points.lastOrNull()?.let { val q=position(it);val r=7.dp.toPx();drawPath(Path().apply{moveTo(q.x,q.y-r);lineTo(q.x+r,q.y);lineTo(q.x,q.y+r);lineTo(q.x-r,q.y);close()},Color(0xFFB3261E)) }
            if(points.size>=2) {
                val a=points[points.lastIndex-1];val b=points.last()
                if(a.fix.suitable() && b.fix.suitable() && a.fix.id !in review && b.fix.id !in review && continuous(a.fix,b.fix)) {
                    val start=position(a);val end=position(b);val dx=end.x-start.x;val dy=end.y-start.y;val length=hypot(dx,dy)
                    if(length>2) { val u=Offset(dx/length,dy/length);val tip=end+u*20.dp.toPx();val normal=Offset(-u.y,u.x)*5.dp.toPx();drawLine(Color.Black,end,tip,2.dp.toPx());drawLine(Color.Black,tip,tip-u*8.dp.toPx()+normal,2.dp.toPx());drawLine(Color.Black,tip,tip-u*8.dp.toPx()-normal,2.dp.toPx()) }
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick={zoom=(zoom/1.5f).coerceAtLeast(1f)},modifier=Modifier.weight(1f).heightIn(min=48.dp)) { Text("Zoom out") }
            OutlinedButton(onClick={zoom=(zoom*1.5f).coerceAtMost(8f)},modifier=Modifier.weight(1f).heightIn(min=48.dp)) { Text("Zoom in") }
        }
        TextButton(onClick={zoom=1f;pan=Offset.Zero},modifier=Modifier.fillMaxWidth()) { Text("Show whole visible path") }
        Text("North up · square: first visible point · diamond: latest point · rings: marked features · crosses: needs checking. Arrow shows last recorded movement, not a compass. Gaps stay disconnected.")
    } }
}
