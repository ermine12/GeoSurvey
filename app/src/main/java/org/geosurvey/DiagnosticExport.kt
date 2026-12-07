package org.geosurvey

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Versioned diagnostic evidence, not an application backup or a public navigation release. */
object DiagnosticExport {
    suspend fun write(context: Context, id: Long, destination: Uri): String = withContext(Dispatchers.IO) {
        val file = File.createTempFile("survey-evidence-", ".zip", context.cacheDir)
        try {
            build(context, id, file)
            verify(file)
            context.contentResolver.openOutputStream(destination, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("Could not open destination")
            // Read back the actual SAF destination, not just the privately staged ZIP.
            val expected = file.inputStream().use(::sha256)
            val actual = context.contentResolver.openInputStream(destination)?.use(::sha256)
                ?: error("Package was written but could not be read back. Verify destination before relying on it.")
            check(expected == actual) { "Destination verification failed. Export again to a new file; this copy may be incomplete." }
            "Diagnostic package saved and checksum verified. Includes private route and notes; share only with your intended reviewer."
        } finally { file.delete() }
    }

    internal fun sha256(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun build(context: Context, id: Long, file: File) {
        val db = SurveyDatabase.get(context)
        val entries = JSONArray()
        val manifest = JSONObject().put("format", "geosurvey-diagnostic-v2").put("exporterVersion", "0.7")
            .put("databaseSchema", 4).put("surveyId", id).put("surveyUuid",SurveySharing.identifier(context,id))
            .put("installationId",SurveySharing.installation(context)).put("exportUtcMs", System.currentTimeMillis())
            .put("exportDevice", inventory(context).device).put("entries", entries)
            .put("notABackup", true).put("coordinates", "WGS84 latitude/longitude degrees; original doubles; no snapping or interpolation")
            .put("time", "utcMs is Unix milliseconds. Elapsed nanoseconds only compare within the same boot; segment boundaries must be respected.")
            .put("originalEvidence", "observations.jsonl includes original platform parcels as base64. Their layout depends on the capture Android build.")
            .put("nonFiniteNumbers", "A non-finite SQLite floating value is represented as an object with nonFinite holding its string value. It is not replaced by a coordinate or null. SQLite may already store NaN as null; consult the original platform parcel.")
            .put("reviewPolicy", "review.gpx uses walking intervals only for 0.6 segments, with fresh unflagged valid coordinates and reported radius 0..25 m, excluding separately stored review warnings. Gaps >5 s, non-increasing times and all unsuitable rows break the line. Older segments without walking-leg metadata retain their original interval; preparation cannot be reconstructed. This is provisional, not verified accuracy.")
            .put("pedestrianReview", "pedestrian-review-v1: >3 m and >4 m/s between consecutive suitable positions within 5 s flags both points. Possible loops: return within 3 m after 8..30 s with >=15 m accumulated displacement and >=5 m excursion; flag supporting points. These uncalibrated review cues can flag genuine turns/running and cannot detect all bias. Original flags/coordinates are unchanged.")
            .put("sections", "PathSection stores explicit start/end tap times and source fix IDs. Unfinished sections have no inferred end. Raw observations between endpoints remain in observations.jsonl, separately per provider. Stored needsReview can be supplemented by later ReviewFlag rows; none are geographically verified.")
            .put("limitations", JSONArray(listOf("Not a restorable application backup", "Photo bytes and separate one-minute diagnostic-probe sessions are not included",
                "No call logs or call identity collected", "Historical missing events/timings remain missing; nothing reconstructed",
                "From capture version 0.7, callbackHandledNs is on the acquisition thread, before journal queuing; earlier versions used the journal worker. Neither is Android internal queue time",
                "Timing/alert events can be missing after process death or diagnostic-write failure; absent evidence is not a zero delay",
                "Reported radius is an estimate, not measured ground error", "Current export device/version may differ from capture; use session and Start timing events for capture evidence")))
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            fun entry(name: String, action: (Writer) -> Long) {
                zip.putNextEntry(ZipEntry(name))
                val digest = MessageDigest.getInstance("SHA-256")
                val writer = OutputStreamWriter(DigestOutputStream(zip, digest), Charsets.UTF_8).buffered()
                val count = action(writer)
                writer.flush()
                zip.closeEntry()
                entries.put(JSONObject().put("name", name).put("records", count)
                    .put("sha256", digest.digest().joinToString("") { "%02x".format(it) }))
            }
            db.runInTransaction {
                val walk = db.field().survey(id) ?: error("Survey not found")
                check(walk.state != "Recording") { "Pause or stop this survey before exporting its diagnostic package." }
                val sql = db.openHelper.readableDatabase
                fun jsonRows(name: String, query: String) = entry(name) { out ->
                    sql.query(query).use { cursor ->
                        var count = 0L
                        while (cursor.moveToNext()) {
                            val row = JSONObject()
                            for (c in 0 until cursor.columnCount) row.put(cursor.getColumnName(c), when (cursor.getType(c)) {
                                Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(c)
                                Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(c).let { if (it.isFinite()) it else JSONObject().put("nonFinite", it.toString()) }
                                Cursor.FIELD_TYPE_BLOB -> Base64.encodeToString(cursor.getBlob(c), Base64.NO_WRAP)
                                else -> cursor.getString(c)
                            })
                            out.append(row.toString()).append('\n'); count++
                        }; count
                    }
                }
                val observations = "SELECT f.* FROM WalkFix f JOIN TrackStream s ON f.streamId=s.id WHERE s.walkId=$id ORDER BY s.segment,s.source,f.id"
                jsonRows("session.jsonl", "SELECT * FROM Walk WHERE id=$id")
                jsonRows("streams.jsonl", "SELECT * FROM TrackStream WHERE walkId=$id ORDER BY segment,source")
                jsonRows("observations.jsonl", observations)
                jsonRows("events.jsonl", "SELECT * FROM WalkEvent WHERE walkId=$id ORDER BY id")
                jsonRows("walking-legs.jsonl", "SELECT * FROM WalkingLeg WHERE walkId=$id ORDER BY segment")
                jsonRows("path-sections.jsonl", "SELECT * FROM PathSection WHERE walkId=$id ORDER BY startMs")
                jsonRows("review-flags.jsonl", "SELECT r.* FROM ReviewFlag r JOIN WalkFix f ON r.fixId=f.id JOIN TrackStream s ON f.streamId=s.id WHERE s.walkId=$id ORDER BY r.fixId,r.reason")
                jsonRows("marks.jsonl", "SELECT * FROM FieldMark WHERE walkId=$id ORDER BY id")
                jsonRows("places.jsonl", "SELECT * FROM Place WHERE walkId=$id ORDER BY id")
                jsonRows("place-fix-links.jsonl", "SELECT l.* FROM PlaceFix l JOIN Place p ON l.placeId=p.id WHERE p.walkId=$id ORDER BY l.placeId,l.fixId")
                entry("observations.csv") { out ->
                    sql.query("SELECT s.source,s.segment,f.* FROM WalkFix f JOIN TrackStream s ON f.streamId=s.id WHERE s.walkId=$id ORDER BY s.segment,s.source,f.id").use { cursor ->
                        val columns = (0 until cursor.columnCount).filter { cursor.getColumnName(it) != "platformParcel" }
                        fun quoted(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
                        out.append(columns.joinToString(",") { quoted(cursor.getColumnName(it)) }).append('\n')
                        var count = 0L
                        while (cursor.moveToNext()) {
                            out.append(columns.joinToString(",") { if (cursor.isNull(it)) "" else quoted(cursor.getString(it)) }).append('\n'); count++
                        }; count
                    }
                }
                entry("review.gpx") { out ->
                    out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"GeoSurvey provisional review\" xmlns=\"http://www.topografix.com/GPX/1/1\">")
                    val date = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                    var total = 0L
                    db.field().segments(id).forEach { stream ->
                        val stage=db.walking().leg(id,stream.segment)
                        out.append("<trk><name>Provisional ${stream.source} segment ${stream.segment}</name>")
                        var open = false
                        var previous: Long? = null
                        sql.query("SELECT f.*, EXISTS(SELECT 1 FROM ReviewFlag r WHERE r.fixId=f.id) AS reviewWarning FROM WalkFix f WHERE streamId=${stream.id} ORDER BY id").use { c ->
                            fun n(name: String) = c.getColumnIndexOrThrow(name)
                            while (c.moveToNext()) {
                                val time = c.getLong(n("fixNs"))
                                val receipt=c.getLong(n("receiptNs"))
                                val walking=stage==null || stage.walkingStartNs?.let { time>=it && receipt>=it &&
                                    (stage.endNs==null || time<=stage.endNs && receipt<=stage.endNs) } == true
                                val valid = walking && c.getInt(n("reviewWarning"))==0 && !c.isNull(n("latitude")) && !c.isNull(n("longitude")) &&
                                    Point(c.getDouble(n("latitude")),c.getDouble(n("longitude"))).valid &&
                                    c.getInt(n("fresh")) == 1 && c.getString(n("flags")).isEmpty() &&
                                    !c.isNull(n("reportedRadiusM")) && c.getDouble(n("reportedRadiusM")) in 0.0..25.0
                                if (!valid || previous?.let { time <= it || time-it > FRESH_WINDOW } == true) {
                                    if (open) out.append("</trkseg>")
                                    open = false
                                }
                                if (!valid) { previous = null; continue }
                                if (!open) { out.append("<trkseg>"); open = true }
                                out.append("<trkpt lat=\"${c.getDouble(n("latitude"))}\" lon=\"${c.getDouble(n("longitude"))}\"><time>${date.format(Date(c.getLong(n("utcMs"))))}</time></trkpt>")
                                previous = time; total++
                            }
                        }
                        if (open) out.append("</trkseg>")
                        out.append("</trk>")
                    }
                    out.append("</gpx>"); total
                }
                manifest.put("captureBuild", walk.build).put("captureInventory", walk.inventory)
                    .put("state", walk.state).put("uncertainTail", walk.uncertainTail)
            }
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8)); zip.closeEntry()
        }
    }

    internal fun verify(file: File) {
        ZipFile(file).use { zip ->
            val manifest = JSONObject(zip.getInputStream(zip.getEntry("manifest.json") ?: error("Missing manifest")).bufferedReader().use { it.readText() })
            val entries = manifest.getJSONArray("entries")
            check(zip.size() == entries.length()+1) { "Unexpected archive entries" }
            for (i in 0 until entries.length()) {
                val item = entries.getJSONObject(i)
                val entry = zip.getEntry(item.getString("name")) ?: error("Missing evidence entry")
                check(zip.getInputStream(entry).use(::sha256) == item.getString("sha256")) { "Evidence checksum mismatch" }
                if (entry.name.endsWith(".jsonl")) {
                    val lines = zip.getInputStream(entry).bufferedReader().useLines { it.count { line -> JSONObject(line); true }.toLong() }
                    check(lines == item.getLong("records")) { "Evidence row count mismatch" }
                }
            }
        }
    }
}
