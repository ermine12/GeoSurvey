package org.geosurvey

data class OccupationEstimate(val point: Point?, val reason: String, val usedIds: List<Long>)

/** Conservative provisional collection gate. It detects some motion, never proves stillness
 * or geographical accuracy. Raw evidence and rejected observations remain separate. */
fun occupationEstimate(rows: List<WalkFix>, start: Long, end: Long, interrupted: Boolean,
    review: Set<Long>): OccupationEstimate {
    fun reject(reason: String)=OccupationEstimate(null,reason,emptyList())
    if(interrupted) return reject("Collection interrupted; revisit this place")
    val usable=rows.filter { it.suitable() && it.id !in review &&
        it.original.fixNs in start..end && it.original.receiptNs in start..end }.sortedBy { it.original.fixNs }
    if(usable.map { it.streamId }.distinct().size!=1) return reject("No single continuous source; revisit")
    if(usable.size<10 || usable.last().original.fixNs-usable.first().original.fixNs<30*SECOND)
        return reject("Too little observed time; stay for the full collection and retry")
    if(usable.first().original.fixNs-start>5*SECOND || end-usable.last().original.fixNs>5*SECOND ||
        usable.zipWithNext().any { !continuous(it.first,it.second) }) return reject("Location gaps during collection; revisit")
    fun median(values: List<Double>): Double { val s=values.sorted();return if(s.size%2==0) (s[s.size/2-1]+s[s.size/2])/2 else s[s.size/2] }
    val point=Point(median(usable.map { it.original.latitude!! }),median(usable.map { it.original.longitude!! }))
    val moving=usable.count { f -> val speed=f.original.speedMps;val uncertainty=f.original.speedAccuracyMps
        speed!=null && uncertainty!=null && speed.isFinite() && uncertainty.isFinite() && uncertainty>=0 && speed-uncertainty>0.5f }>=3
    if(moving || usable.any { point.distance(Point(it.original.latitude!!,it.original.longitude!!))>10 })
        return reject("Movement or scattered positions detected; stand still and retry")
    return OccupationEstimate(point,"Provisional estimate; stillness and real accuracy are not verified",usable.map { it.id })
}
