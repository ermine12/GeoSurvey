package org.geosurvey

import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],application=SurveyApplication::class)
class SurveySharingTest {
    @Test fun packagedProviderSharesOnlyPrivateSurveyCache() {
        val app=RuntimeEnvironment.getApplication()
        val provider=app.packageManager.resolveContentProvider("${app.packageName}.files",android.content.pm.PackageManager.GET_META_DATA)!!
        assertFalse(provider.exported);assertTrue(provider.grantUriPermissions)
        assertEquals(SurveyFileProvider::class.java.name,provider.name)
        val xml=app.resources.getXml(provider.metaData.getInt("android.support.FILE_PROVIDER_PATHS"))
        val roots=mutableListOf<Pair<String,String?>>()
        xml.use { while(it.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if(it.eventType==org.xmlpull.v1.XmlPullParser.START_TAG && it.name!="paths") roots+=it.name to it.getAttributeValue(null,"path")
        } }
        assertEquals(listOf("cache-path" to "shared-surveys/"),roots)
    }
    @Test fun shareUsesReadableContentUriWithTemporaryReadGrant()=runBlocking {
        // AndroidX checks root + '/'; Robolectric's java.io.File uses the host's separator.
        // Do not weaken production FileProvider roots to accommodate a Windows-only harness issue.
        assumeTrue("FileProvider round trip requires a Unix/Android filesystem; run on Linux or the phone",java.io.File.separatorChar=='/')
        val app=RuntimeEnvironment.getApplication()
        val id=withContext(Dispatchers.IO) { SurveyDatabase.get(app).recording().insert(Walk(
            mode="GPS",state="Stopped",segment=1,openedMs=1,inventory="test",build="test",
            controlLat=null,controlLon=null,controlNote=null)) }
        val first=SurveySharing.intent(app,id)
        val second=SurveySharing.intent(app,id)
        assertEquals(Intent.ACTION_SEND,first.action);assertEquals("application/zip",first.type)
        assertTrue(first.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val uri=first.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content",uri.scheme);assertEquals("${app.packageName}.files",uri.authority)
        assertEquals(uri,first.clipData!!.getItemAt(0).uri)
        assertNotEquals(uri,second.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        withContext(Dispatchers.IO) {
            ZipInputStream(app.contentResolver.openInputStream(uri)!!).use { zip ->
                val names=mutableListOf<String>();while(true) { val next=zip.nextEntry ?: break;names+=next.name }
                assertTrue("manifest.json" in names);assertTrue("walking-legs.jsonl" in names)
            }
        }
    }
}
