package org.geosurvey.walkway
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
@RunWith(RobolectricTestRunner::class)
class GuideServiceTest {
 @Test fun campusVisitAndLandmarkRemainReadable(){PositionJournal(RuntimeEnvironment.getApplication()).use{j->
 val id=j.begin(true,"campus",PositionSource.GPS,false);j.event(id,"LANDMARK");j.end(id,"Finished")
 j.readableDatabase.rawQuery("SELECT route_id,position_source FROM visits WHERE id=?",arrayOf(id.toString())).use{assertTrue(it.moveToFirst());assertEquals("campus",it.getString(0));assertEquals("GPS",it.getString(1))}
 }}
}