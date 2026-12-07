package org.geosurvey

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity
data class Walk(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val mode: String, val state: String,
    val segment: Int, val openedMs: Long, val inventory: String, val build: String,
    val controlLat: Double?, val controlLon: Double?, val controlNote: String?, val uncertainTail: Boolean = false
)

@Entity(foreignKeys = [ForeignKey(entity = Walk::class, parentColumns = ["id"], childColumns = ["walkId"])],
    indices = [Index(value = ["walkId","segment","source"], unique = true)])
data class TrackStream(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val walkId: Long, val segment: Int,
    val source: String, val startNs: Long, val status: String = "Requesting",
    val committed: Long = 0, val failed: Long = 0, val firstFreshReceiptNs: Long? = null,
    val lastFreshFixNs: Long? = null, val lastFreshReceiptNs: Long? = null,
    val maxFreshGapNs: Long = 0, val freshCount: Long = 0,
    val controlSamples: Long = 0, val sumSquaredError: Double = 0.0
)

@Entity(foreignKeys = [ForeignKey(entity = TrackStream::class, parentColumns = ["id"], childColumns = ["streamId"])],
    indices = [Index(value = ["streamId","fixNs"])])
data class WalkFix(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val streamId: Long, val flags: String, val fresh: Boolean,
    val network: String, val controlErrorM: Double?, @Embedded val original: OriginalFix
)

@Entity(foreignKeys = [ForeignKey(entity = Walk::class, parentColumns = ["id"], childColumns = ["walkId"])],
    indices = [Index("walkId")])
data class WalkEvent(@PrimaryKey(autoGenerate = true) val id: Long = 0, val walkId: Long,
    val segment: Int, val utcMs: Long, val elapsedNs: Long, val kind: String, val detail: String)

@Dao
interface RecordingDao {
    @Insert fun insert(row: Walk): Long
    @Insert fun insert(row: TrackStream): Long
    @Insert fun insert(row: WalkFix): Long
    @Insert fun insert(row: WalkEvent)
    @Update fun update(row: Walk)
    @Update fun update(row: TrackStream)
    @Query("SELECT * FROM Walk ORDER BY id DESC LIMIT 1") fun latest(): Flow<Walk?>
    @Query("SELECT * FROM Walk ORDER BY id DESC LIMIT 1") fun current(): Walk?
    @Query("SELECT * FROM TrackStream WHERE walkId = :id ORDER BY segment DESC, source")
    fun streams(id: Long): Flow<List<TrackStream>>
    @Query("SELECT EXISTS(SELECT 1 FROM WalkFix WHERE streamId=:stream AND fixNs=:time AND latitude=:lat AND longitude=:lon)")
    fun repeated(stream: Long, time: Long, lat: Double, lon: Double): Boolean
    @Query("SELECT * FROM WalkEvent WHERE walkId=:id ORDER BY id DESC LIMIT 5")
    fun recentEvents(id: Long): Flow<List<WalkEvent>>
    @Query("SELECT * FROM WalkEvent WHERE walkId=:id AND segment=:segment AND kind='Satellites' ORDER BY id DESC LIMIT 1")
    fun latestSatellites(id: Long, segment: Int): Flow<WalkEvent?>
    @Query("SELECT * FROM WalkEvent WHERE walkId=:id ORDER BY id") fun allEvents(id: Long): List<WalkEvent>
    @Query("SELECT * FROM WalkEvent WHERE walkId=:id AND kind='User note' ORDER BY id DESC LIMIT 20")
    fun notes(id: Long): Flow<List<WalkEvent>>
}

