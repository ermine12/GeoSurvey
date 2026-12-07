package org.geosurvey

import org.junit.Assert.*
import org.junit.Test
import java.io.StringWriter

class FieldExportTest {
    private val survey = Walk(mode="GPS",state="Stopped",segment=2,openedMs=0,inventory="",build="",
        controlLat=null,controlLon=null,controlNote=null,id=1)
    private val streams = listOf(TrackStream(id=7,walkId=1,segment=1,source="GPS",startNs=1),
        TrackStream(id=8,walkId=1,segment=2,source="GPS",startNs=9))
    private fun fix(id: Long, stream: Long, ns: Long) = WalkFix(id=id,streamId=stream,flags="",fresh=true,
        network="No active network",controlErrorM=null,
        original=OriginalFix(receiptNs=ns,fixNs=ns,utcMs=1000L*id,provider="gps",
            latitude=9.4,longitude=42.0+id/1000.0,reportedRadiusM=null,altitudeM=null,
            speedMps=null,bearingDeg=null,verticalAccuracyM=null,speedAccuracyMps=null,
            bearingAccuracyDeg=null,elapsedUncertaintyNs=null,mslAltitudeM=null,mslAccuracyM=null,
            mock=false,platformParcel=byteArrayOf(1)))

    @Test fun csvRetainsUnicodeAndMissingAccuracy() {
        val out=StringWriter()
        FieldExport.csv(out,survey,streams,listOf(fix(1,7,1)),emptyList(),
            listOf(Place(id=1,name="በር \"አንድ\"",category="Gate",notes="ማስታወሻ",createdMs=1,
                walkId=1,markId=null,latitude=null,longitude=null,provisional=true,needsRevisit=true)))
        assertTrue(out.toString().contains("በር \"\"አንድ\"\""))
        assertTrue(out.toString().contains("\"fix\""))
    }

    @Test fun gpxSeparatesSegmentsAndEscapesNames() {
        val out=StringWriter()
        val first = fix(1,7,1).let { it.copy(original = it.original.copy(altitudeM = 2000.0)) }
        FieldExport.gpx(out,survey,streams,listOf(first,fix(2,8,9)),emptyList(),
            listOf(Place(id=1,name="Gate & stairs",category="Gate",notes="",createdMs=1,
                walkId=1,markId=null,latitude=9.4,longitude=42.0,provisional=true,needsRevisit=false)))
        assertEquals(2,"<trkseg>".toRegex().findAll(out.toString()).count())
        assertTrue(out.toString().contains("Gate &amp; stairs"))
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(java.io.ByteArrayInputStream(out.toString().toByteArray()))
        fun children(tag: String) = doc.getElementsByTagName(tag).item(0).childNodes.let { nodes ->
            (0 until nodes.length).map { nodes.item(it).nodeName }
        }
        assertEquals(listOf("ele", "time", "extensions"), children("trkpt"))
        assertEquals(listOf("time", "name", "desc"), children("wpt"))
    }
}
