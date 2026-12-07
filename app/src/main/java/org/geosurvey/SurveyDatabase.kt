package org.geosurvey

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity
data class ProbeRun(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedMs: Long, val processId: String, val inventory: String, val fingerprint: String,
    val state: String = "Running", val fixStream: String = "Waiting",
    val statusStream: String = "Waiting", val rawStream: String = "Waiting",
    val multiBand: Boolean = false
)

// Archive each delivered Location's original platform parcel alongside its searchable fields.
// Parcel layout is tied to the Android build identified by the run.
@Entity(foreignKeys = [ForeignKey(entity = ProbeRun::class, parentColumns = ["id"],
    childColumns = ["runId"])], indices = [Index("runId")])
data class ProbeFix(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val runId: Long,
    @Embedded val original: OriginalFix
)

@Entity(foreignKeys = [ForeignKey(entity = ProbeRun::class, parentColumns = ["id"],
    childColumns = ["runId"])], indices = [Index("runId")])
data class SignalEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val runId: Long,
    val receiptNs: Long, val kind: String, val payload: ByteArray
)

@Dao
interface ProbeDao {
    @Insert fun start(run: ProbeRun): Long
    @Update fun update(run: ProbeRun)
    @Insert fun append(fix: ProbeFix)
    @Insert fun append(event: SignalEvent)
    @Query("SELECT * FROM ProbeRun ORDER BY id DESC LIMIT 1") fun latest(): Flow<ProbeRun?>
    @Query("SELECT count(*) FROM ProbeFix WHERE runId = :runId") fun count(runId: Long): Int
    @Query("SELECT * FROM ProbeFix WHERE runId = :runId ORDER BY id DESC LIMIT 2")
    fun latestFixes(runId: Long): Flow<List<ProbeFix>>
    @Query("SELECT * FROM SignalEvent WHERE runId = :runId AND kind = 'satellites-json-v1' ORDER BY id DESC LIMIT 1")
    fun latestSatellites(runId: Long): Flow<SignalEvent?>
    @Query("UPDATE ProbeRun SET state = 'Interrupted' WHERE state = 'Running' AND processId != :process")
    fun recover(process: String)
}

@Database(entities = [ProbeRun::class, ProbeFix::class, SignalEvent::class, Walk::class, TrackStream::class, WalkFix::class, WalkEvent::class, FieldMark::class, Place::class, PlaceFix::class, WalkingLeg::class, PathSection::class, ReviewFlag::class], version = 4, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)])
abstract class SurveyDatabase : RoomDatabase() {
    abstract fun walking(): WalkingDao
    abstract fun field(): FieldDao
    abstract fun recording(): RecordingDao
    abstract fun probes(): ProbeDao
    companion object {
        val processId = java.util.UUID.randomUUID().toString()
        fun get(context: Context): SurveyDatabase = (context.applicationContext as SurveyApplication).database
    }
}

