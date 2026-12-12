package org.geosurvey.walkway

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import kotlin.math.*

internal object CampusPlane {
    const val lat=9.42
    const val lon=42.036
    fun point(latitude:Double,longitude:Double)=Offset(((longitude-lon)*111195*cos(Math.toRadians(lat))).toFloat(),((latitude-lat)*111195).toFloat())
}
internal class MapShape(val kind:String,val name:String,val points:List<Offset>){
    val left=points.minOf{it.x};val right=points.maxOf{it.x}
    val bottom=points.minOf{it.y};val top=points.maxOf{it.y}
}
internal fun campusShapes(ctx:Context):List<MapShape>{
    val features=JSONArray(ctx.assets.open("campus.json").bufferedReader().use{it.readText()})
    return buildList {
        for(i in 0 until features.length()){
            val row=features.getJSONArray(i);val coords=row.getJSONArray(2)
            add(MapShape(row.getString(0),row.getString(1),List(coords.length()){j->val p=coords.getJSONArray(j);CampusPlane.point(p.getDouble(1),p.getDouble(0))}))
        }
        PathCatalog.paths.forEach {info->add(MapShape("survey",info.name,Route.load(ctx,info.id).points.map{CampusPlane.point(it.lat,it.lon)}))}
    }.sortedBy{when(it.kind){"building"->0;"survey"->3;"label"->4;else->1}}
}
@Composable internal fun CampusMap(shapes:List<MapShape>,s:GuideState,recenter:Int,modifier:Modifier){
    var focus by remember {mutableStateOf(Offset.Zero)}
    var follow by remember {mutableStateOf(true)}
    var zoom by remember {mutableFloatStateOf(1f)}
    var unit by remember {mutableFloatStateOf(1f)}
    val point=s.fix?.let{CampusPlane.point(it.point.lat,it.point.lon)}
    val centre=if(follow && point!=null)point else focus
    val latest by rememberUpdatedState(centre)
    var framedUser by remember {mutableStateOf(false)}
    LaunchedEffect(point!=null,s.running){
        if(point!=null && s.running && !framedUser){
            if(follow) zoom=8f
            framedUser=true
        }
        if(!s.running)framedUser=false
    }
    LaunchedEffect(recenter){follow=true;if(recenter>0 && point!=null)zoom=zoom.coerceAtLeast(8f)}
    Canvas(modifier.pointerInput(Unit){detectTransformGestures {anchor,pan,factor,_->
        val next=(zoom*factor).coerceIn(.2f,45f)
        val oldScale=unit*zoom;val newScale=unit*next
        val vector=anchor-Offset(size.width/2f,size.height/2f)
        val shift=vector*(1/oldScale-1/newScale)-pan/newScale
        focus=(if(follow)latest else focus)+Offset(shift.x,-shift.y);follow=false;zoom=next
    }}){
        unit=(size.minDimension/1700f).coerceAtLeast(.05f)
        val scale=unit*zoom
        fun screen(p:Offset)=center+Offset((p.x-centre.x)*scale,(centre.y-p.y)*scale)
        drawRect(Color(0xfff1f3e9))
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {textSize=13.dp.toPx();color=android.graphics.Color.rgb(45,60,53)}
        val labels=mutableListOf<Pair<String,Offset>>()
        shapes.forEach {f->
            if(f.right<centre.x-center.x/scale || f.left>centre.x+center.x/scale || f.top<centre.y-center.y/scale || f.bottom>centre.y+center.y/scale)return@forEach
            val path=Path();f.points.forEachIndexed{i,p->val q=screen(p);if(i==0)path.moveTo(q.x,q.y)else path.lineTo(q.x,q.y)}
            when(f.kind){
                "building"->{path.close();drawPath(path,Color(0xffcad0c5))}
                "label"->Unit
                "survey"->drawPath(path,Color(0xff007965),style=Stroke(4.dp.toPx(),cap=StrokeCap.Round))
                "path","footway","steps"->drawPath(path,Color(0xffa08259),style=Stroke(1.6.dp.toPx()))
                else->drawPath(path,Color(0xff98a49c),style=Stroke(2.dp.toPx()))
            }
            if(f.name.isNotBlank() && (zoom>2 || f.kind=="survey"))labels.add(f.name to screen(f.points[f.points.size/2]))
        }
        val used=mutableSetOf<Pair<Int,Int>>()
        labels.asReversed().forEach{(label,p)->if(used.add((p.x/120.dp.toPx()).toInt() to (p.y/24.dp.toPx()).toInt())){
            paint.style=Paint.Style.STROKE;paint.strokeWidth=3.dp.toPx();paint.color=android.graphics.Color.WHITE
            drawContext.canvas.nativeCanvas.drawText(label,p.x,p.y,paint)
            paint.style=Paint.Style.FILL;paint.color=android.graphics.Color.DKGRAY
            drawContext.canvas.nativeCanvas.drawText(label,p.x,p.y,paint)
        }}
        if(point!=null){
            val q=screen(point);val fresh=s.status in listOf("Following you","Approximate") && currentPosition(s.fix,s.nowNs)
            if(fresh){
                val radius=(s.fix!!.accuracy!!*scale).toFloat()
                drawCircle(Color(0x254773a7),radius,q);drawCircle(Color(0x80527799),radius,q,style=Stroke(1.dp.toPx()))
                drawCircle(Color.White,9.dp.toPx(),q);drawCircle(Color(0xff176bc1),6.dp.toPx(),q)
            }else{drawCircle(Color.White,8.dp.toPx(),q);drawCircle(Color.Gray,7.dp.toPx(),q,style=Stroke(2.dp.toPx()))}
        }
    }
}