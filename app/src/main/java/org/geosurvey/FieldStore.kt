package org.geosurvey

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(foreignKeys = [ForeignKey(entity = Walk::class, parentColumns = ["id"], childColumns = ["walkId"])],
    indices = [Index("walkId"), Index("placeId")])
data class FieldMark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val walkId: Long, val segment: Int,
    val kind: String, val createdMs: Long, val createdNs: Long, val streamId: Long?,
    val fixId: Long?, val latitude: Double?, val longitude: Double?,
    val reportedRadiusM: Float?, val needsRevisit: Boolean, val placeId: Long? = null
)

@Entity
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String, val category: String,
    val notes: String, val createdMs: Long, val walkId: Long?, val markId: Long?,
    val latitude: Double?, val longitude: Double?, val provisional: Boolean,
    val needsRevisit: Boolean, val photoUri: String? = null,
    val occupationStartNs: Long? = null, val occupationEndNs: Long? = null
)

@Entity(primaryKeys = ["placeId", "fixId"], indices = [Index("fixId")])
data class PlaceFix(val placeId: Long, val fixId: Long)

@Dao
interface FieldDao {
    @Insert fun add(mark: FieldMark): Long
    @Insert fun add(place: Place): Long
    @Insert(onConflict=OnConflictStrategy.IGNORE) fun add(link: PlaceFix)
    @Update fun update(place: Place)
    @Query("SELECT * FROM Place WHERE id=:id") fun place(id: Long): Place?
    @Query("SELECT * FROM Place ORDER BY id DESC") fun places(): Flow<List<Place>>
    @Query("SELECT * FROM Place ORDER BY id") fun allPlaces(): List<Place>
    @Query("SELECT * FROM FieldMark WHERE walkId=:id ORDER BY id DESC") fun marks(id: Long): Flow<List<FieldMark>>
    @Query("SELECT * FROM Walk ORDER BY id DESC") fun surveys(): Flow<List<Walk>>
    @Query("SELECT * FROM WalkFix WHERE streamId IN (SELECT id FROM TrackStream WHERE walkId=:id) ORDER BY receiptNs,id")
    fun allFixes(id: Long): List<WalkFix>
    @Query("SELECT * FROM (SELECT * FROM WalkFix WHERE streamId IN (SELECT id FROM TrackStream WHERE walkId=:id) ORDER BY id DESC LIMIT 1500) ORDER BY id")
    fun fixes(id: Long): Flow<List<WalkFix>>
    @Query("SELECT * FROM TrackStream WHERE walkId=:id ORDER BY segment,source") fun segments(id: Long): List<TrackStream>
    @Query("SELECT * FROM FieldMark WHERE walkId=:id ORDER BY id") fun allMarks(id: Long): List<FieldMark>
    @Query("SELECT * FROM Place WHERE walkId=:id ORDER BY id") fun allPlaces(id: Long): List<Place>
    @Query("SELECT * FROM Walk WHERE id=:id") fun survey(id: Long): Walk?
    @Query("SELECT * FROM WalkFix WHERE id=:id") fun fix(id: Long): WalkFix?
    @Query("SELECT * FROM WalkFix WHERE streamId=:stream AND receiptNs>=:start AND receiptNs<=:end ORDER BY id")
    fun occupation(stream: Long, start: Long, end: Long): List<WalkFix>
    @Query("SELECT WalkFix.* FROM WalkFix JOIN TrackStream ON WalkFix.streamId=TrackStream.id WHERE TrackStream.walkId=:walk AND TrackStream.segment=:segment ORDER BY CASE WHEN TrackStream.source='GPS' THEN 0 ELSE 1 END, WalkFix.id DESC LIMIT 1")
    fun latestCandidate(walk: Long, segment: Int): WalkFix?
    @Query("SELECT * FROM WalkFix WHERE streamId=:stream AND receiptNs<=:time ORDER BY id DESC LIMIT 1")
    fun candidateAt(stream: Long, time: Long): WalkFix?
    @Query("SELECT * FROM PlaceFix WHERE placeId=:id ORDER BY fixId") fun placeFixes(id: Long): List<PlaceFix>
    @Query("UPDATE Place SET needsRevisit=1, occupationEndNs=0 WHERE occupationStartNs IS NOT NULL AND occupationEndNs IS NULL")
    fun interruptOccupations()
}
