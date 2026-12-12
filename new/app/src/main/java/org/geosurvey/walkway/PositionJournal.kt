package org.geosurvey.walkway

import android.content.*
import android.database.sqlite.*
import android.location.Location
import android.os.*
import org.json.JSONObject

class PositionJournal(context: Context): SQLiteOpenHelper(context,"walkway-guidance.db",null,4) {
    init {setWriteAheadLoggingEnabled(true)}
    override fun onConfigure(db: SQLiteDatabase) {db.execSQL("PRAGMA synchronous=NORMAL")}
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE visits(id INTEGER PRIMARY KEY, started_ms INTEGER NOT NULL, destination TEXT NOT NULL, ended_ms INTEGER, outcome TEXT NOT NULL, route_id TEXT NOT NULL DEFAULT 'covered-walkway', position_source TEXT NOT NULL DEFAULT 'GPS', purpose TEXT NOT NULL DEFAULT 'GUIDANCE')")
        db.execSQL("CREATE TABLE observations(id INTEGER PRIMARY KEY, visit_id INTEGER NOT NULL, receipt_ns INTEGER NOT NULL, fix_ns INTEGER NOT NULL, utc_ms INTEGER NOT NULL, provider TEXT, latitude REAL, longitude REAL, accuracy_m REAL, flags TEXT NOT NULL, original_parcel BLOB NOT NULL, requested_source TEXT, stream_id TEXT, detail_json TEXT)")
        evidenceTables(db)
    }
    private fun evidenceTables(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY, visit_id INTEGER NOT NULL, elapsed_ns INTEGER NOT NULL, utc_ms INTEGER NOT NULL, type TEXT NOT NULL, detail_json TEXT NOT NULL)")
        db.execSQL("CREATE TABLE decisions(id INTEGER PRIMARY KEY, observation_id INTEGER NOT NULL, selected_id INTEGER, elapsed_ns INTEGER NOT NULL, reason TEXT NOT NULL, detail_json TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase,old: Int,new: Int) {
        check(old in 1..3 && new==4)
        if(old<2) db.execSQL("ALTER TABLE visits ADD COLUMN route_id TEXT NOT NULL DEFAULT 'covered-walkway'")
        if(old<3) {
            db.execSQL("ALTER TABLE visits ADD COLUMN position_source TEXT NOT NULL DEFAULT 'GPS'")
            db.execSQL("ALTER TABLE visits ADD COLUMN purpose TEXT NOT NULL DEFAULT 'GUIDANCE'")
        }
        db.execSQL("ALTER TABLE observations ADD COLUMN requested_source TEXT")
        db.execSQL("ALTER TABLE observations ADD COLUMN stream_id TEXT")
        db.execSQL("ALTER TABLE observations ADD COLUMN detail_json TEXT")
        evidenceTables(db)
    }
    fun begin(toB: Boolean,routeId: String=PathCatalog.covered.id,source: PositionSource=PositionSource.GPS,navigating: Boolean=true): Long {
        if(routeId!="campus") PathCatalog.get(routeId)
        val db=writableDatabase;db.beginTransaction()
        try {
            db.execSQL("UPDATE visits SET outcome='Interrupted' WHERE outcome='Active'")
            val id=db.insertOrThrow("visits",null,ContentValues().apply {
                put("started_ms",System.currentTimeMillis());put("destination",if(routeId=="campus") "" else if(toB) "B" else "A")
                put("outcome","Active");put("route_id",routeId);put("position_source",source.name)
                put("purpose",if(navigating) "GUIDANCE" else "LOCATION")
            });db.setTransactionSuccessful();return id
        } finally {db.endTransaction()}
    }
    fun save(visit: Long,original: Location,receipt: Long,flags: String,source: String="GPS",stream: String?=null): Long {
        val p=Parcel.obtain()
        val bytes=try {original.writeToParcel(p,0);p.marshall()} finally {p.recycle()}
        fun number(value: Number?): Any = value?.takeIf {it.toDouble().isFinite()} ?: JSONObject.NULL
        val details=JSONObject().apply {
            listOf("speed_accuracy_mps","bearing_accuracy_degrees","vertical_accuracy_m","elapsed_uncertainty_ns","msl_altitude_m","msl_altitude_accuracy_m").forEach {put(it,JSONObject.NULL)}
            put("speed_mps",number(if(original.hasSpeed()) original.speed else null))
            put("bearing_degrees",number(if(original.hasBearing()) original.bearing else null))
            put("altitude_m",number(if(original.hasAltitude()) original.altitude else null))
            if(Build.VERSION.SDK_INT>=26) {
                put("speed_accuracy_mps",number(if(original.hasSpeedAccuracy()) original.speedAccuracyMetersPerSecond else null))
                put("bearing_accuracy_degrees",number(if(original.hasBearingAccuracy()) original.bearingAccuracyDegrees else null))
                put("vertical_accuracy_m",number(if(original.hasVerticalAccuracy()) original.verticalAccuracyMeters else null))
            }
            if(Build.VERSION.SDK_INT>=29) put("elapsed_uncertainty_ns",number(if(original.hasElapsedRealtimeUncertaintyNanos()) original.elapsedRealtimeUncertaintyNanos else null))
            if(Build.VERSION.SDK_INT>=34) {
                put("msl_altitude_m",number(if(original.hasMslAltitude()) original.mslAltitudeMeters else null))
                put("msl_altitude_accuracy_m",number(if(original.hasMslAltitudeAccuracy()) original.mslAltitudeAccuracyMeters else null))
            }
            put("receipt_utc_ms",System.currentTimeMillis())
        }
        val row=ContentValues().apply {
            put("visit_id",visit);put("receipt_ns",receipt);put("fix_ns",original.elapsedRealtimeNanos);put("utc_ms",original.time)
            put("provider",original.provider);put("latitude",original.latitude);put("longitude",original.longitude)
            if(original.hasAccuracy()) put("accuracy_m",original.accuracy) else putNull("accuracy_m")
            put("flags",flags);put("original_parcel",bytes);put("requested_source",source);put("stream_id",stream)
            put("detail_json",details.toString())
        }
        val db=writableDatabase;db.beginTransaction()
        try {val id=db.insertOrThrow("observations",null,row);db.setTransactionSuccessful();return id} finally {db.endTransaction()}
    }
    fun event(visit: Long,type: String,detail: JSONObject=JSONObject()) {
        writableDatabase.insertOrThrow("events",null,ContentValues().apply {
            put("visit_id",visit);put("elapsed_ns",SystemClock.elapsedRealtimeNanos());put("utc_ms",System.currentTimeMillis())
            put("type",type);put("detail_json",detail.toString())
        })
    }
    fun decision(id: Long,selection: Selection,detail: JSONObject) {
        writableDatabase.insertOrThrow("decisions",null,ContentValues().apply {
            put("observation_id",id);selection.selected?.let {put("selected_id",it.observationId)} ?: putNull("selected_id")
            put("elapsed_ns",SystemClock.elapsedRealtimeNanos());put("reason",selection.reason);put("detail_json",detail.toString())
        })
    }
    fun end(visit: Long,outcome: String) {writableDatabase.update("visits",ContentValues().apply {
        put("ended_ms",System.currentTimeMillis());put("outcome",outcome)
    },"id=?",arrayOf(visit.toString()))}
}
