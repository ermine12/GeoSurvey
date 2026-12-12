package org.geosurvey.walkway

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale

class MainActivity:ComponentActivity(){
    private var online=true
    private var message by mutableStateOf("")
    private fun precise()=ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
    private val permission=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        if(precise())start() else message="Permission needed · allow precise location in Settings"
    }
    private fun start(){
        if(GuideStateStore.state.value.running || EvidenceExportState.busy.value)return
        message=""
        ContextCompat.startForegroundService(this,Intent(this,GuideService::class.java).setAction("START").putExtra("online",online))
    }
    private val export=registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")){uri->
        if(uri!=null && !GuideStateStore.state.value.running){
            EvidenceExportState.busy.value=true
            Thread {val ok=runCatching {contentResolver.openOutputStream(uri)?.use{exportEvidence(applicationContext,it)} ?: error("Unavailable")}.isSuccess
                EvidenceExportState.busy.value=false;runOnUiThread {message=if(ok)"Evidence saved" else "Export failed · try another folder"}
            }.start()
        }
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putBoolean("online",online);super.onSaveInstanceState(outState)}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState);online=savedInstanceState?.getBoolean("online",true) ?: true
        val shapes=campusShapes(this)
        setContent {MaterialTheme{
            val s by GuideStateStore.state.collectAsStateWithLifecycle()
            val busy by EvidenceExportState.busy.collectAsStateWithLifecycle()
            var center by remember {mutableIntStateOf(0)}
            var menu by remember {mutableStateOf(false)}
            fun choose(value:Boolean){
                online=value;message=""
                if(precise())start() else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            Box(Modifier.fillMaxSize().systemBarsPadding()){
                CampusMap(shapes,s,center,Modifier.fillMaxSize())
                Surface(Modifier.align(Alignment.TopCenter).padding(12.dp).fillMaxWidth(),shape=RoundedCornerShape(16.dp),shadowElevation=3.dp){
                    Column(Modifier.padding(horizontal=14.dp,vertical=8.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text("Haramaya University",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                            TextButton(onClick={menu=true}){Text("Menu")}
                            DropdownMenu(menu,{menu=false}){
                                DropdownMenuItem(text={Text("Export walk evidence")},enabled=!s.running && !busy,onClick={menu=false;export.launch("walkway-evidence-"+System.currentTimeMillis()+".zip")})
                                DropdownMenuItem(text={Text("Location settings")},onClick={menu=false;startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))})
                                DropdownMenuItem(text={Text("App permissions")},onClick={menu=false;startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+packageName)))})
                            }
                        }
                        if(s.running)Text(s.network,color=if(s.network=="Online · Connected")Color(0xff135bac) else Color(0xff703b32))
                        Text(message.ifEmpty{s.status},style=MaterialTheme.typography.bodyMedium)
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp)){
                    Text("© OpenStreetMap contributors · ODbL",Modifier.background(Color.White).padding(3.dp),fontSize=11.sp)
                    Surface(shape=RoundedCornerShape(16.dp),shadowElevation=3.dp){Column(Modifier.fillMaxWidth().padding(10.dp)){
                        val f=s.fix
                        fun fmt(n:Double?)=n?.let{String.format(Locale.US,"%.6f",it)} ?: "—"
                        Text("Lat "+fmt(f?.point?.lat)+"   Lon "+fmt(f?.point?.lon),fontSize=15.sp)
                        Text("Radius "+(f?.accuracy?.let{String.format(Locale.US,"%.1f m",it)} ?: "—")+"   Age "+(f?.let{((s.nowNs-it.ns).coerceAtLeast(0)/1000000000).toString()+" s"} ?: "—")+"   "+(if(!s.running)"—" else if(s.source==PositionSource.ASSISTED)"Google Fused" else "Phone GPS"),fontSize=13.sp)
                        if(s.running)Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            Button(onClick={center++}){Text("Me")}
                            OutlinedButton(enabled=!s.closing,onClick={command("MARK")}){Text(if(s.marks==0)"Mark" else "Mark ("+s.marks+")")}
                            TextButton(enabled=!s.closing,onClick={command("STOP")}){Text("Stop")}
                        }else Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            Button(enabled=!busy,onClick={choose(true)}){Text("Online (Google Fused)",fontSize=13.sp)}
                            OutlinedButton(enabled=!busy,onClick={choose(false)}){Text("Offline (Phone GPS)",fontSize=13.sp)}
                        }
                    }}
                }
            }
        }}
    }
    private fun command(action:String){startService(Intent(this,GuideService::class.java).setAction(action))}
}