package org.geosurvey

import androidx.room.*
import kotlinx.coroutines.flow.Flow

// Additive metadata: the original observation tables are never rewritten.
@Entity(primaryKeys = ["walkId", "segment"], foreignKeys = [ForeignKey(entity=Walk::class,
    parentColumns=["id"], childColumns=["walkId"])])
data class WalkingLeg(val walkId: Long, val segment: Int, val primarySource: String,
    val preparedNs: Long, val walkingStartNs: Long? = null, val walkingStartMs: Long? = null,
    val endNs: Long? = null, val endMs: Long? = null, val endReason: String? = null)

@Entity(foreignKeys = [ForeignKey(entity=Walk::class,parentColumns=["id"],childColumns=["walkId"])],
    indices=[Index("walkId")])
data class PathSection(@PrimaryKey val id: String = java.util.UUID.randomUUID().toString(),
    val walkId: Long, val segment: Int, val source: String, val kind: String,
    val startNs: Long, val startMs: Long, val startFixId: Long?,
    val endNs: Long? = null, val endMs: Long? = null, val endFixId: Long? = null,
    val state: String = "Open", val needsReview: Boolean = true)

@Entity(primaryKeys=["fixId","reason","policy"], foreignKeys=[ForeignKey(entity=WalkFix::class,
    parentColumns=["id"],childColumns=["fixId"])])
data class ReviewFlag(val fixId: Long, val reason: String, val policy: String = "pedestrian-review-v1")

data class WalkTotals(val total: Long, val walking: Long, val review: Long)

@Dao
interface WalkingDao {
    @Query("SELECT COUNT(*) FROM WalkEvent WHERE walkId=:walk AND kind='Fix gap'")
    fun observedGaps(walk: Long): Flow<Int>
    @Query("SELECT COUNT(*) AS total, COALESCE(SUM(CASE WHEN l.walkId IS NULL OR (l.walkingStartNs IS NOT NULL AND f.fixNs>=l.walkingStartNs AND f.receiptNs>=l.walkingStartNs AND (l.endNs IS NULL OR (f.fixNs<=l.endNs AND f.receiptNs<=l.endNs))) THEN 1 ELSE 0 END),0) AS walking, COALESCE(SUM(CASE WHEN f.flags!='' OR f.fresh=0 OR f.reportedRadiusM IS NULL OR f.reportedRadiusM>25 OR EXISTS(SELECT 1 FROM ReviewFlag r WHERE r.fixId=f.id) THEN 1 ELSE 0 END),0) AS review FROM WalkFix f JOIN TrackStream s ON f.streamId=s.id LEFT JOIN WalkingLeg l ON l.walkId=s.walkId AND l.segment=s.segment WHERE s.walkId=:walk")
    fun totals(walk: Long): Flow<WalkTotals>
    @Insert fun insert(row: WalkingLeg)
    @Update fun update(row: WalkingLeg)
    @Insert fun insert(row: PathSection)
    @Update fun update(row: PathSection)
    @Insert(onConflict=OnConflictStrategy.IGNORE) fun flag(rows: List<ReviewFlag>)
    @Query("SELECT * FROM WalkingLeg WHERE walkId=:walk AND segment=:segment") fun leg(walk: Long, segment: Int): WalkingLeg?
    @Query("SELECT * FROM WalkingLeg WHERE walkId=:walk ORDER BY segment") fun legs(walk: Long): List<WalkingLeg>
    @Query("SELECT * FROM WalkingLeg WHERE walkId=:walk ORDER BY segment") fun observeLegs(walk: Long): Flow<List<WalkingLeg>>
    @Query("SELECT * FROM PathSection WHERE walkId=:walk ORDER BY startNs") fun sections(walk: Long): Flow<List<PathSection>>
    @Query("SELECT * FROM PathSection WHERE walkId=:walk AND state='Open' LIMIT 1") fun openSection(walk: Long): PathSection?
    @Query("UPDATE PathSection SET state='Unfinished',needsReview=1 WHERE state='Open' AND walkId=:walk") fun interruptSections(walk: Long)
    @Query("SELECT * FROM ReviewFlag WHERE fixId IN (SELECT f.id FROM WalkFix f JOIN TrackStream s ON f.streamId=s.id WHERE s.walkId=:walk)")
    fun flags(walk: Long): Flow<List<ReviewFlag>>
    @Query("SELECT * FROM ReviewFlag WHERE fixId IN (SELECT f.id FROM WalkFix f JOIN TrackStream s ON f.streamId=s.id WHERE s.walkId=:walk)")
    fun allFlags(walk: Long): List<ReviewFlag>
    @Query("SELECT EXISTS(SELECT 1 FROM ReviewFlag WHERE fixId=:id)") fun flagged(id: Long): Boolean
    @Query("SELECT COUNT(*) FROM WalkFix WHERE streamId=:stream AND receiptNs BETWEEN :start AND :end AND (flags!='' OR fresh=0 OR reportedRadiusM IS NULL OR reportedRadiusM>25 OR id IN (SELECT fixId FROM ReviewFlag))")
    fun problems(stream: Long, start: Long, end: Long): Int
    @Query("SELECT COUNT(*) FROM WalkEvent WHERE walkId=:walk AND segment=:segment AND kind='Fix gap' AND elapsedNs BETWEEN :start AND :end AND detail LIKE :source")
    fun gaps(walk: Long, segment: Int, start: Long, end: Long, source: String): Int
}

fun WalkingLeg.includes(f: WalkFix): Boolean = walkingStartNs?.let {
    f.original.fixNs >= it && f.original.receiptNs >= it &&
        (endNs == null || (f.original.fixNs <= endNs && f.original.receiptNs <= endNs))
} == true
