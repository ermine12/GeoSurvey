package org.geosurvey.walkway

import android.content.Context
import android.location.Location
import android.database.sqlite.SQLiteDatabase
import android.os.Parcel
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[33])
class JournalTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    @Test fun versionTwoUpgradeKeepsOriginalRowsAndAddsExplicitSourceAndPurpose() {
        context.deleteDatabase("walkway-guidance.db")
        val file=context.getDatabasePath("walkway-guidance.db");file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            db.execSQL("CREATE TABLE visits(id INTEGER PRIMARY KEY, started_ms INTEGER NOT NULL, destination TEXT NOT NULL, ended_ms INTEGER, outcome TEXT NOT NULL, route_id TEXT NOT NULL DEFAULT 'covered-walkway')")
            db.execSQL("CREATE TABLE observations(id INTEGER PRIMARY KEY, visit_id INTEGER NOT NULL, receipt_ns INTEGER NOT NULL, fix_ns INTEGER NOT NULL, utc_ms INTEGER NOT NULL, provider TEXT, latitude REAL, longitude REAL, accuracy_m REAL, flags TEXT NOT NULL, original_parcel BLOB NOT NULL)")
            db.execSQL("INSERT INTO visits VALUES(7,123,'A',456,'Finished','dirt-shortcut')")
            db.execSQL("INSERT INTO observations VALUES(9,7,100,90,123,'gps',9.42,42.03,NULL,'STALE',X'010203')")
            db.version=2
        }
        PositionJournal(context).use { journal ->
            journal.readableDatabase.rawQuery("SELECT route_id,position_source,purpose FROM visits WHERE id=7",null).use {
                assertTrue(it.moveToFirst());assertEquals("dirt-shortcut",it.getString(0));assertEquals("GPS",it.getString(1));assertEquals("GUIDANCE",it.getString(2))
            }
            journal.readableDatabase.rawQuery("SELECT latitude,accuracy_m,original_parcel FROM observations WHERE id=9",null).use {
                assertTrue(it.moveToFirst());assertEquals(9.42,it.getDouble(0),0.0);assertTrue(it.isNull(1));assertArrayEquals(byteArrayOf(1,2,3),it.getBlob(2))
            }
            val id=journal.begin(true,PathCatalog.covered.id,PositionSource.ASSISTED,false)
            journal.readableDatabase.rawQuery("SELECT position_source,purpose FROM visits WHERE id=?",arrayOf(id.toString())).use {
                assertTrue(it.moveToFirst());assertEquals("ASSISTED",it.getString(0));assertEquals("LOCATION",it.getString(1))
            }
        }
    }
    @Test fun bundledTrackRetainsAllSourceCoordinates() {
        val r=Route.load(context)
        assertEquals(11,r.points.size)
        assertEquals(GeoPoint(9.4214392,42.0330768),r.points.first())
        assertEquals(GeoPoint(9.4219947,42.0337476),r.points.last())
        assertEquals(100.492,r.length,.01)
    }
    @Test fun shortcutIsLoadedAtItsOwnLocationWithItsOwnConditions() {
        val r=Route.load(context,PathCatalog.shortcut.id)
        assertEquals(10,r.points.size)
        assertEquals(GeoPoint(9.424648,42.038806),r.points.first())
        assertEquals(GeoPoint(9.424745,42.03964),r.points.last())
        assertEquals(95.051,r.length,.01)
        assertTrue(r.info.attributes.contains("2 m"));assertTrue(r.info.attributes.contains("no roof"))
        val covered=Route.load(context)
        assertTrue(covered.project(r.points.first()).distance>600)
        val fix=NavFix(covered.points.last(),10_000_000_000L,5.0)
        assertEquals(GuideKind.OUTSIDE,guidance(r,fix,fix.ns,true).kind)
        val onShortcut=NavFix(r.points[4],fix.ns,5.0)
        assertEquals(GuideKind.FOLLOW,guidance(r,onShortcut,fix.ns,true).kind)
        assertTrue(guidance(r,onShortcut,fix.ns,false).remaining!!>0)
    }
    @Test fun versionOneUpgradePreservesRowsAndAttributesOnlyHistoricalKnownPath() {
        context.deleteDatabase("walkway-guidance.db")
        val file=context.getDatabasePath("walkway-guidance.db")
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file,null).use { db ->
            db.execSQL("CREATE TABLE visits(id INTEGER PRIMARY KEY, started_ms INTEGER NOT NULL, destination TEXT NOT NULL, ended_ms INTEGER, outcome TEXT NOT NULL)")
            db.execSQL("CREATE TABLE observations(id INTEGER PRIMARY KEY, visit_id INTEGER NOT NULL, receipt_ns INTEGER NOT NULL, fix_ns INTEGER NOT NULL, utc_ms INTEGER NOT NULL, provider TEXT, latitude REAL, longitude REAL, accuracy_m REAL, flags TEXT NOT NULL, original_parcel BLOB NOT NULL)")
            db.execSQL("INSERT INTO visits VALUES(7,123,'A',456,'Finished')")
            db.execSQL("INSERT INTO observations VALUES(9,7,100,90,123,'gps',9.42,42.03,NULL,'STALE',X'010203')")
            db.version=1
        }
        PositionJournal(context).use { db ->
            db.readableDatabase.rawQuery("SELECT * FROM visits WHERE id=7",null).use { c ->
                assertTrue(c.moveToFirst());assertEquals(123L,c.getLong(c.getColumnIndexOrThrow("started_ms")))
                assertEquals(456L,c.getLong(c.getColumnIndexOrThrow("ended_ms")))
                assertEquals("Finished",c.getString(c.getColumnIndexOrThrow("outcome")))
                assertEquals("A",c.getString(c.getColumnIndexOrThrow("destination")))
                assertEquals(PathCatalog.covered.id,c.getString(c.getColumnIndexOrThrow("route_id")))
            }
            db.readableDatabase.rawQuery("SELECT * FROM observations WHERE id=9",null).use { c ->
                assertTrue(c.moveToFirst());assertEquals(7L,c.getLong(c.getColumnIndexOrThrow("visit_id")))
                assertEquals(9.42,c.getDouble(c.getColumnIndexOrThrow("latitude")),0.0)
                assertEquals(42.03,c.getDouble(c.getColumnIndexOrThrow("longitude")),0.0)
                assertTrue(c.isNull(c.getColumnIndexOrThrow("accuracy_m")))
                assertEquals("STALE",c.getString(c.getColumnIndexOrThrow("flags")))
                assertArrayEquals(byteArrayOf(1,2,3),c.getBlob(c.getColumnIndexOrThrow("original_parcel")))
            }
            val next=db.begin(true,PathCatalog.shortcut.id)
            db.readableDatabase.rawQuery("SELECT route_id FROM visits WHERE id=?",arrayOf(next.toString())).use { c ->
                c.moveToFirst();assertEquals(PathCatalog.shortcut.id,c.getString(0))
            }
        }
    }
    @Test fun originalsDuplicatesOptionalNullsAndInterruptedVisitsArePreserved() {
        context.deleteDatabase("walkway-guidance.db")
        val location=Location("gps").apply {latitude=9.42;longitude=42.03;time=123456;elapsedRealtimeNanos=1000;speed=1.5f;bearing=42f;altitude=2010.0}
        PositionJournal(context).use { db ->
            val id=db.begin(true)
            db.save(id,location,1100,"")
            db.save(id,location,1200,"REPEATED_TIME")
            db.readableDatabase.rawQuery("SELECT * FROM observations ORDER BY id",null).use { c ->
                assertEquals(2,c.count);c.moveToFirst()
                assertTrue(c.isNull(c.getColumnIndexOrThrow("accuracy_m")))
                val bytes=c.getBlob(c.getColumnIndexOrThrow("original_parcel"));val p=Parcel.obtain()
                try {
                    p.unmarshall(bytes,0,bytes.size);p.setDataPosition(0)
                    val read=Location.CREATOR.createFromParcel(p)
                    assertEquals(location.latitude,read.latitude,0.0);assertEquals(1.5f,read.speed,0f)
                    assertEquals(2010.0,read.altitude,0.0);assertEquals(42f,read.bearing,0f);assertFalse(read.hasAccuracy())
                } finally {p.recycle()}
                c.moveToNext();assertEquals("REPEATED_TIME",c.getString(c.getColumnIndexOrThrow("flags")))
            }
        }
        PositionJournal(context).use { db ->
            val second=db.begin(false);db.end(second,"Finished")
            db.readableDatabase.rawQuery("SELECT outcome FROM visits ORDER BY id",null).use { c ->
                c.moveToFirst();assertEquals("Interrupted",c.getString(0));c.moveToNext();assertEquals("Finished",c.getString(0))
            }
            db.readableDatabase.rawQuery("SELECT count(*) FROM observations",null).use { c -> c.moveToFirst();assertEquals(2,c.getInt(0)) }
        }
    }
    @Test fun originalFlagsExposeStaleOutOfOrderAndRepeatedTimes() {
        val previous=Location("gps").apply {elapsedRealtimeNanos=20_000_000_000}
        assertTrue(originalFlags(previous,20_000_000_100,10_000_000_000,previous).contains("REPEATED_TIME"))
        val older=Location(previous).apply {elapsedRealtimeNanos=11_000_000_000}
        val flags=originalFlags(older,20_000_000_000,12_000_000_000,previous)
        assertTrue(flags.contains("STALE"));assertTrue(flags.contains("OUT_OF_ORDER"))
    }
}
