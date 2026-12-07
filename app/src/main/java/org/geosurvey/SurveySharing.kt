package org.geosurvey

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class SurveyFileProvider : FileProvider()

object SurveySharing {
    @Synchronized fun installation(context: Context): String {
        val prefs=context.getSharedPreferences("survey-identity",Context.MODE_PRIVATE)
        return prefs.getString("id",null) ?: UUID.randomUUID().toString().also {
            check(prefs.edit().putString("id",it).commit()) { "Could not save export identity" }
        }
    }
    fun identifier(context: Context,id: Long) = UUID.nameUUIDFromBytes("${installation(context)}:$id".toByteArray()).toString()
    fun filename(context: Context,id: Long,type: String) = "geosurvey-${identifier(context,id)}.$type"
    suspend fun intent(context: Context,id: Long): Intent = withContext(Dispatchers.IO) {
        val dir=File(context.cacheDir,"shared-surveys").apply { mkdirs() }
        // Each export gets a distinct filename so an earlier shared snapshot cannot change underneath a reader.
        val file=File(dir,"geosurvey-${identifier(context,id)}-${UUID.randomUUID().toString().take(8)}.zip")
        try { DiagnosticExport.build(context,id,file); DiagnosticExport.verify(file) }
        catch(e: Exception) { file.delete(); throw e }
        val uri=FileProvider.getUriForFile(context,"${context.packageName}.files",file)
        Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .apply { clipData=android.content.ClipData.newRawUri("Survey for review",uri) }
    }
}
