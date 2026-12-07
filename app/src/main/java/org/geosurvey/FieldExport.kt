package org.geosurvey

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private fun csv(value: Any?): String = "\"" + (value?.toString() ?: "").replace("\"", "\"\"") + "\""
private fun Writer.row(vararg values: Any?) { append(values.joinToString(",", transform = ::csv)); append('\n') }
private fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
private fun utc(ms: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
    .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(ms))

object FieldExport {
    suspend fun writePlaces(context: Context, destination: Uri) = withContext(Dispatchers.IO) {
        val places = SurveyDatabase.get(context).field().allPlaces()
        context.contentResolver.openOutputStream(destination, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { out ->
            out.row("id", "name", "category", "notes", "latitude", "longitude", "provisional",
                "needs_revisit", "survey_id", "photo_uri", "occupation_start_ns", "occupation_end_ns")
            places.forEach { p -> out.row(p.id,p.name,p.category,p.notes,p.latitude,p.longitude,
                p.provisional,p.needsRevisit,p.walkId,p.photoUri,p.occupationStartNs,p.occupationEndNs) }
        } ?: error("Could not open the selected file")
        places.size
    }
    suspend fun write(context: Context, id: Long, destination: Uri, format: String) = withContext(Dispatchers.IO) {
        val db = SurveyDatabase.get(context)
        val field = db.field()
        val walk = field.survey(id) ?: error("Survey is missing")
        val streams = field.segments(id)
        val fixes = field.allFixes(id)
        val marks = field.allMarks(id)
        val places = field.allPlaces(id)
        context.contentResolver.openOutputStream(destination, "wt")?.bufferedWriter(Charsets.UTF_8)?.use { out ->
            if (format == "CSV") csv(out, walk, streams, fixes, marks, places)
            else gpx(out, walk, streams, fixes, marks, places,db.walking().legs(id),db.walking().allFlags(id).map { it.fixId }.toSet())
        } ?: error("Could not open the selected file")
        fixes.size
    }

    internal fun csv(out: Writer, walk: Walk, streams: List<TrackStream>, fixes: List<WalkFix>,
                    marks: List<FieldMark>, places: List<Place>) {
        out.row("record_type", "survey_id", "segment", "source", "id", "time_utc_ms", "receipt_elapsed_ns",
            "fix_elapsed_ns", "latitude", "longitude", "reported_radius_m", "speed_mps", "bearing_deg",
            "ellipsoid_height_m", "vertical_accuracy_m", "speed_accuracy_mps", "bearing_accuracy_deg",
            "msl_height_m", "msl_accuracy_m", "provider", "flags", "name_or_type", "category", "notes",
            "provisional", "revisit", "linked_fix_id", "photo_uri")
        val byId = streams.associateBy { it.id }
        for (fix in fixes) {
            val o = fix.original
            val stream = byId[fix.streamId] ?: continue
            out.row("fix", walk.id, stream.segment, stream.source, fix.id, o.utcMs, o.receiptNs, o.fixNs,
                o.latitude, o.longitude, o.reportedRadiusM, o.speedMps, o.bearingDeg, o.altitudeM,
                o.verticalAccuracyM, o.speedAccuracyMps, o.bearingAccuracyDeg, o.mslAltitudeM,
                o.mslAccuracyM, o.provider, fix.flags, null, null, null, null, null, null, null)
        }
        for (mark in marks) out.row("mark", walk.id, mark.segment, null, mark.id, mark.createdMs,
            mark.createdNs, null, mark.latitude, mark.longitude, mark.reportedRadiusM,
            null, null, null, null, null, null, null, null, null, null, mark.kind,
            null, null, null, mark.needsRevisit, mark.fixId, null)
        for (place in places) out.row("place", walk.id, null, null, place.id, place.createdMs,
            null, null, place.latitude, place.longitude, null, null, null, null, null, null, null,
            null, null, null, null, place.name, place.category, place.notes, place.provisional,
            place.needsRevisit, place.markId, place.photoUri)
    }

    internal fun gpx(out: Writer, walk: Walk, streams: List<TrackStream>, fixes: List<WalkFix>,
                    marks: List<FieldMark>, places: List<Place>, legs: List<WalkingLeg> = emptyList(), review: Set<Long> = emptySet()) {
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><gpx version=\"1.1\" creator=\"GeoSurvey 0.7 original observations\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:gs=\"urn:geosurvey:evidence:1\">")
        for (mark in marks) if (mark.latitude != null && mark.longitude != null) {
            out.append("<wpt lat=\"${mark.latitude}\" lon=\"${mark.longitude}\"><time>${utc(mark.createdMs)}</time><name>${xml(mark.kind)}</name></wpt>")
        }
        for (place in places) if (place.latitude != null && place.longitude != null) {
            out.append("<wpt lat=\"${place.latitude}\" lon=\"${place.longitude}\"><time>${utc(place.createdMs)}</time><name>${xml(place.name)}</name><desc>${xml(place.category + ": " + place.notes + " (provisional)")}</desc></wpt>")
        }
        for (stream in streams) {
            val stage=legs.firstOrNull { it.walkId==walk.id && it.segment==stream.segment }
            fun phase(f: WalkFix) = if(stage==null) "legacy-unspecified" else if(stage.includes(f)) "walking" else "outside-walking-interval"
            out.append("<trk><name>Survey ${walk.id} · ${stream.source} · segment ${stream.segment}</name>")
            var opened = false
            var previous: WalkFix? = null
            for (fix in fixes.filter { it.streamId == stream.id }) {
                val o = fix.original
                if (o.latitude == null || o.longitude == null || o.latitude !in -90.0..90.0 ||
                    o.longitude !in -180.0..180.0) { if (opened) out.append("</trkseg>"); opened = false; previous = null; continue }
                val gap = previous?.let { !continuous(it,fix) || !it.suitable() || !fix.suitable() || it.id in review || fix.id in review || phase(it)!=phase(fix) } ?: false
                if (gap && opened) { out.append("</trkseg>"); opened = false }
                if (!opened) { out.append("<trkseg>"); opened = true }
                out.append("<trkpt lat=\"${o.latitude}\" lon=\"${o.longitude}\">")
                o.altitudeM?.takeIf { it.isFinite() }?.let { out.append("<ele>$it</ele>") }
                out.append("<time>${utc(o.utcMs)}</time>")
                out.append("<extensions><gs:fixId>${fix.id}</gs:fixId><gs:flags>${xml(fix.flags)}</gs:flags><gs:reviewRequired>${!fix.suitable() || fix.id in review}</gs:reviewRequired><gs:phase>${phase(fix)}</gs:phase>")
                o.reportedRadiusM?.let { out.append("<gs:reportedRadiusM>$it</gs:reportedRadiusM>") }
                out.append("<gs:heightDatum>WGS84 ellipsoid; not terrain elevation</gs:heightDatum></extensions>")
                out.append("</trkpt>")
                previous = fix
            }
            if (opened) out.append("</trkseg>")
            out.append("</trk>")
        }
        out.append("</gpx>")
    }
}
