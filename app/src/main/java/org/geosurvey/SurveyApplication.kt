package org.geosurvey

import android.app.Application
import androidx.room.Room

class SurveyApplication : Application() {
    val database by lazy { Room.databaseBuilder(this, SurveyDatabase::class.java, "surveys.db").build() }
    val recorder by lazy { RecordingEngine(this) }
}
