package org.geosurvey.walkway

import android.location.Location
import android.os.Parcel
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class EvidenceTest {
    @Test fun populatedVersionThreeMigratesAndExportKeepsOriginalsAndDecisions() {
        val app=RuntimeEnvironment.getApplication();app.deleteDatabase("walkway-guidance.db")
        val original=Location("gps").apply {latitude=9.4;longitude=42.1;time=123;elapsedRealtimeNanos=100;accuracy=6f}
        val parcel=Parcel.obtain();original.writeToParcel(parcel,0);val bytes=parcel.marshall();parcel.recycle()
        val db=app.openOrCreateDatabase("walkway-guidance.db",0,null)
        db.execSQL("CREATE TABLE visits(id INTEGER PRIMARY KEY,started_ms INTEGER NOT NULL,destination TEXT NOT NULL,ended_ms INTEGER,outcome TEXT NOT NULL,route_id TEXT NOT NULL,position_source TEXT NOT NULL,purpose TEXT NOT NULL)")
        db.execSQL("CREATE TABLE observations(id INTEGER PRIMARY KEY,visit_id INTEGER NOT NULL,receipt_ns INTEGER NOT NULL,fix_ns INTEGER NOT NULL,utc_ms INTEGER NOT NULL,provider TEXT,latitude REAL,longitude REAL,accuracy_m REAL,flags TEXT NOT NULL,original_parcel BLOB NOT NULL)")
        db.execSQL("INSERT INTO visits VALUES(1,123,'B',NULL,'Active','covered-walkway','GPS','GUIDANCE')")
        db.execSQL("INSERT INTO observations VALUES(1,1,100,100,123,'gps',9.4,42.1,6,'',?)",arrayOf(bytes))
        db.version=3;db.close()
        PositionJournal(app).use { journal ->
            assertEquals(4,journal.writableDatabase.version)
            journal.readableDatabase.rawQuery("SELECT original_parcel,requested_source FROM observations WHERE id=1",null).use {
                it.moveToFirst();assertArrayEquals(bytes,it.getBlob(0));assertTrue(it.isNull(1))
            }
            val id=journal.save(1,Location(original).apply {speed=Float.NaN},200,"REPEATED_TIME","GPS","native-test")
            journal.decision(id,Selection(null,false,"REPEATED_TIME"),JSONObject().put("accepted",false))
            journal.event(1,"TEST_EVENT")
        }
        val output=ByteArrayOutputStream();exportEvidence(app,output)
        val contents=mutableMapOf<String,ByteArray>()
        ZipInputStream(output.toByteArray().inputStream()).use { zip ->
            while(true) {val entry=zip.nextEntry ?: break;contents[entry.name]=zip.readBytes()}
        }
        val rows=contents.getValue("observations.jsonl").decodeToString().trim().lines().map(::JSONObject)
        assertEquals(2,rows.size);assertEquals(9.4,rows[0].getDouble("latitude"),0.0)
        assertEquals("REPEATED_TIME",rows[1].getString("flags"))
        assertTrue(JSONObject(rows[1].getString("detail_json")).isNull("speed_mps"))
        assertTrue(JSONObject(contents.getValue("decisions.jsonl").decodeToString()).isNull("selected_id"))
        val manifest=JSONObject(contents.getValue("manifest.json").decodeToString()).getJSONObject("entries")
        contents.filterKeys {it!="manifest.json"}.forEach { (name,data) ->
            assertEquals(MessageDigest.getInstance("SHA-256").digest(data).joinToString("") {"%02x".format(it)},manifest.getJSONObject(name).getString("sha256"))
        }
    }
}
