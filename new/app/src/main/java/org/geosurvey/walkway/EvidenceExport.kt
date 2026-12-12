package org.geosurvey.walkway

import android.content.Context
import android.database.Cursor
import android.os.Build
import android.util.Base64
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.security.MessageDigest

internal object EvidenceExportState {val busy=kotlinx.coroutines.flow.MutableStateFlow(false)}

/** Consistent SQLite read snapshot. No live database copy and no coordinate transformation. */
fun exportEvidence(context: Context,output: OutputStream) {
    PositionJournal(context).use { journal ->
        val db=journal.readableDatabase
        db.beginTransactionNonExclusive()
        try {
            ZipOutputStream(output).use { zip ->
                val entries=JSONObject()
                fun entry(name: String,write: ((String)->Unit)->Unit) {
                    zip.putNextEntry(ZipEntry(name))
                    val hash=MessageDigest.getInstance("SHA-256")
                    var lines=0
                    write { text -> val bytes=text.toByteArray(Charsets.UTF_8);zip.write(bytes);hash.update(bytes);lines++ }
                    zip.closeEntry()
                    entries.put(name,JSONObject().put("lines",lines).put("sha256",hash.digest().joinToString("") {"%02x".format(it)}))
                }
                for(table in listOf("visits","observations","decisions","events")) entry("$table.jsonl") { line ->
                    db.rawQuery("SELECT * FROM $table ORDER BY id",null).use { cursor ->
                        while(cursor.moveToNext()) {
                            val row=JSONObject()
                            for(i in 0 until cursor.columnCount) {
                                val value: Any=when(cursor.getType(i)) {
                                    Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(i)
                                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(i).takeIf {it.isFinite()} ?: JSONObject.NULL
                                    Cursor.FIELD_TYPE_BLOB -> Base64.encodeToString(cursor.getBlob(i),Base64.NO_WRAP)
                                    else -> cursor.getString(i)
                                }
                                row.put(cursor.getColumnName(i),value)
                            }
                            line(row.toString()+"\n")
                        }
                    }
                }
                for(asset in listOf("walkway-original.geojson","shortcut-original.geojson","campus.json","OSM-LICENSE.txt")) entry(asset) { line ->
                    context.assets.open(asset).bufferedReader().use {line(it.readText())}
                }
                entry("README.txt") { line -> line("""
                    Walkway Guide evidence, schema 4 / policy 0.5.
                    Contains ALL visits saved in this installation, including location previews and interrupted visits.
                    observations.jsonl contains delivered original positions, including rejected, stale, duplicate and inactive-source callbacks.
                    original_parcel is Android Location parcel bytes in Base64 (Android-version dependent); coordinates and optional detail_json are also explicit.
                    Null means unavailable or non-finite in JSON. The original parcel preserves the delivered fields.
                    requested_source identifies GPS versus ASSISTED subscriptions; provider alone does not reveal what Google fused internally.
                    decisions links each observation to the selected original observation_id, or null. Selection never averages coordinates.
                    events includes timestamped LANDMARK checkpoints and observed network changes. Historical visits may include path-matching decisions.
                    elapsed timestamps share the phone boot clock only; UTC times depend on the phone clock. Legacy observations have null provenance fields.
                    Reported accuracy is a phone estimate, not measured geographic error. A validated connection does not prove network assistance was used in a fix.
                    GeoJSON files are original imported paths; their geographical accuracy is unverified. These paths are not connected.
                    This file contains sensitive location history. Share only with people you choose.
                """.trimIndent()+"\n") }
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(JSONObject().put("format","walkway-evidence-1").put("app_version","0.5").put("schema",4)
                    .put("created_utc_ms",System.currentTimeMillis()).put("manufacturer",Build.MANUFACTURER).put("model",Build.MODEL)
                    .put("api",Build.VERSION.SDK_INT).put("build_fingerprint",Build.FINGERPRINT).put("entries",entries).toString(2).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            db.setTransactionSuccessful()
        } finally {db.endTransaction()}
    }
}
