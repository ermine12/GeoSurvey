package org.geosurvey

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import java.io.StringWriter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = SurveyApplication::class)
class DiagnosticExportTest {
    @Test fun walkingPackageKeepsPreparationAndReviewFlagsSeparate() {
        val app=RuntimeEnvironment.getApplication();val db=SurveyDatabase.get(app)
        val worker=Executors.newSingleThreadExecutor();val file=File.createTempFile("walking-export", ".zip",app.cacheDir)
        try { worker.submit {
            val walk=Walk(id=1,mode="GPS",state="Stopped",segment=1,openedMs=1,inventory="fixture",build="fixture",controlLat=null,controlLon=null,controlNote=null)
            val stream=TrackStream(id=1,walkId=1,segment=1,source="GPS",startNs=SECOND)
            db.recording().insert(walk);db.recording().insert(stream)
            val fixes=(1L..6L).map { evidenceFix(it) };fixes.forEach { db.recording().insert(it) }
            val leg=WalkingLeg(1,1,"GPS",SECOND,3*SECOND,3000,6*SECOND,6000,"Stopped")
            db.walking().insert(leg);db.walking().flag(listOf(ReviewFlag(4,"POSSIBLE_LOOP")))
            db.walking().insert(PathSection(id="section-test",walkId=1,segment=1,source="GPS",kind="Shortcut",
                startNs=3*SECOND,startMs=3000,startFixId=3,state="Unfinished"))
            val identity=SurveySharing.identifier(app,1)
            assertEquals(identity,SurveySharing.identifier(app,1));assertNotEquals(identity,SurveySharing.identifier(app,2))
            DiagnosticExport.build(app,1,file);DiagnosticExport.verify(file)
            ZipFile(file).use { zip ->
                fun read(name: String)=zip.getInputStream(zip.getEntry(name)).bufferedReader().use { it.readText() }
                assertEquals(6,read("observations.jsonl").lineSequence().count { it.isNotBlank() })
                assertEquals(3,"<trkpt ".toRegex().findAll(read("review.gpx")).count())
                assertEquals(2,"<trkseg>".toRegex().findAll(read("review.gpx")).count())
                assertEquals(identity,JSONObject(read("manifest.json")).getString("surveyUuid"))
                assertTrue(read("review-flags.jsonl").contains("POSSIBLE_LOOP"))
                assertTrue(JSONObject(read("path-sections.jsonl")).isNull("endNs"))
                assertEquals(3*SECOND,JSONObject(read("walking-legs.jsonl")).getLong("walkingStartNs"))
            }
            val out=StringWriter();FieldExport.gpx(out,walk,listOf(stream),fixes,emptyList(),emptyList(),listOf(leg),setOf(4L))
            assertEquals(6,"<trkpt ".toRegex().findAll(out.toString()).count())
            assertTrue(out.toString().contains("outside-walking-interval"))
            assertTrue(db.field().allFixes(1).all { it.flags=="" && it.original.longitude==42.0 })
        }.get(30,TimeUnit.SECONDS) } finally { worker.shutdownNow();file.delete() }
    }
    @Test fun packagePreservesOriginalsAndSeparatesProvisionalReview() {
        val app = RuntimeEnvironment.getApplication()
        val db = SurveyDatabase.get(app)
        val reader = Executors.newSingleThreadExecutor()
        val file = File.createTempFile("diagnostic-test", ".zip", app.cacheDir)
        try {
            reader.submit {
                val walk = Walk(id=1,mode="BOTH",state="Stopped",segment=1,openedMs=1,
                    inventory="capture inventory",build="capture fingerprint",controlLat=null,controlLon=null,controlNote=null)
                db.recording().insert(walk)
                val streams = listOf(TrackStream(id=1,walkId=1,segment=1,source="GPS",startNs=SECOND),
                    TrackStream(id=2,walkId=1,segment=1,source="FUSED",startNs=SECOND))
                streams.forEach { db.recording().insert(it) }
                val fixes = listOf(evidenceFix(1), evidenceFix(2,flags="SUSPICIOUS_JUMP",lon=43.0),
                    evidenceFix(3), evidenceFix(4,stream=2,radius=null).let { it.copy(original=it.original.copy(altitudeM=Double.POSITIVE_INFINITY)) })
                fixes.forEach { db.recording().insert(it) }
                // Feature evidence must stop at tap time and must not borrow another provider's fix.
                assertEquals(2L, db.field().candidateAt(1,2*SECOND)?.id)
                assertNull(db.field().candidateAt(1,0))
                assertNull(db.field().candidateAt(2,3*SECOND))
                db.recording().insert(WalkEvent(walkId=1,segment=1,utcMs=1,elapsedNs=SECOND,kind="User note",detail="በር — between buildings"))
                db.field().add(FieldMark(walkId=1,segment=1,kind="Junction",createdMs=1,createdNs=SECOND,
                    streamId=null,fixId=null,latitude=null,longitude=null,reportedRadiusM=null,needsRevisit=true))
                DiagnosticExport.build(app,1,file)
                DiagnosticExport.verify(file)
                ZipFile(file).use { zip ->
                    fun read(name: String) = zip.getInputStream(zip.getEntry(name)).bufferedReader().use { it.readText() }
                    val originals = read("observations.jsonl").lineSequence().filter { it.isNotBlank() }.map(::JSONObject).sortedBy { it.getLong("id") }.toList()
                    assertEquals(4, originals.size)
                    assertEquals("AQID", originals[0].getString("platformParcel"))
                    assertEquals(43.0,originals[1].getDouble("longitude"),0.0)
                    assertEquals("SUSPICIOUS_JUMP",originals[1].getString("flags"))
                    assertTrue(originals[3].isNull("reportedRadiusM"))
                    assertEquals("Infinity",originals[3].getJSONObject("altitudeM").getString("nonFinite"))
                    assertTrue(read("events.jsonl").contains("በር"))
                    assertTrue(JSONObject(read("marks.jsonl")).isNull("latitude"))
                    val review = read("review.gpx")
                    assertEquals(2,"<trkpt ".toRegex().findAll(review).count())
                    assertEquals(2,"<trkseg>".toRegex().findAll(review).count())
                    assertTrue(review.contains("FUSED")); assertTrue(read("observations.csv").contains("FUSED"))
                    assertEquals("capture fingerprint",JSONObject(read("manifest.json")).getString("captureBuild"))
                }
                assertEquals(4,db.field().allFixes(1).size)
                val out = StringWriter()
                FieldExport.gpx(out,walk,streams,fixes,emptyList(),emptyList())
                assertEquals(4,"<trkpt ".toRegex().findAll(out.toString()).count())
                assertEquals(4,"<trkseg>".toRegex().findAll(out.toString()).count())
                assertTrue(out.toString().contains("SUSPICIOUS_JUMP"))
                db.recording().update(walk.copy(state="Recording"))
                try { DiagnosticExport.build(app,1,file); fail("Must not export an actively recording session") }
                catch (expected: IllegalStateException) { assertTrue(expected.message!!.contains("Pause or stop")) }
            }.get(30,TimeUnit.SECONDS)
        } finally { reader.shutdownNow(); file.delete() }
    }
}
