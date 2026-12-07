package org.geosurvey.walkway

import android.content.Context
import org.json.JSONObject
import kotlin.math.*

data class GeoPoint(val lat: Double, val lon: Double) {
    val valid get() = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
}
data class XY(val x: Double, val y: Double) {
    operator fun minus(other: XY) = XY(x-other.x,y-other.y)
    val length get() = hypot(x,y)
}
data class Projection(val along: Double, val distance: Double)

data class PathInfo(val id: String, val name: String, val asset: String,
                    val attributes: String, val endpoints: String)
object PathCatalog {
    val covered=PathInfo("covered-walkway","Covered walkway","walkway-original.geojson",
        "Approx. 3 m wide · roofed · pedestrian walkway", "A: southwest end   •   B: northeast end")
    val shortcut=PathInfo("dirt-shortcut","Dirt shortcut","shortcut-original.geojson",
        "Approx. 2 m wide · no roof · dirt pedestrian shortcut", "A: west end   •   B: east end")
    val paths=listOf(covered,shortcut)
    fun get(id: String)=paths.firstOrNull { it.id==id } ?: error("Unknown path: $id")
}

/** Local metric calculations for this short, supplied path. Never changes source coordinates. */
class Route(val points: List<GeoPoint>,val info: PathInfo=PathCatalog.covered) {
    init { require(points.size >= 2 && points.all { it.valid }) }
    fun xy(p: GeoPoint) = XY(
        Math.toRadians(p.lon-points.first().lon)*6371008.8*cos(Math.toRadians(points.first().lat)),
        Math.toRadians(p.lat-points.first().lat)*6371008.8)
    val plane = points.map(::xy)
    val stations = plane.zipWithNext().runningFold(0.0) { sum, (a,b) -> sum+(b-a).length }
    val length = stations.last()
    init { require(length > 0 && length < 1000) { "This pilot supports one short walkway only" } }
    fun project(p: GeoPoint): Projection {
        val q=xy(p)
        return plane.zipWithNext().mapIndexed { i,(a,b) ->
            val v=b-a; val w=q-a
            val t=if(v.length==0.0) 0.0 else ((w.x*v.x+w.y*v.y)/(v.length*v.length)).coerceIn(0.0,1.0)
            Projection(stations[i]+t*v.length, (q-XY(a.x+t*v.x,a.y+t*v.y)).length)
        }.minBy { it.distance }
    }
    fun at(station: Double): XY {
        val s=station.coerceIn(0.0,length)
        val i=(stations.indexOfLast { it<=s }).coerceAtMost(plane.lastIndex-1)
        val span=stations[i+1]-stations[i]
        val t=if(span==0.0) 0.0 else (s-stations[i])/span
        return XY(plane[i].x+t*(plane[i+1].x-plane[i].x),plane[i].y+t*(plane[i+1].y-plane[i].y))
    }
    fun direction(along: Double, toB: Boolean): String {
        val a=at(along); val b=at(along+if(toB) 12.0 else -12.0)
        val degrees=(Math.toDegrees(atan2(b.x-a.x,b.y-a.y))+360)%360
        return listOf("north","northeast","east","southeast","south","southwest","west","northwest")[(round(degrees/45).toInt())%8]
    }
    companion object {
        fun load(context: Context,id: String=PathCatalog.covered.id): Route {
            val info=PathCatalog.get(id)
            val json=JSONObject(context.assets.open(info.asset).bufferedReader().use { it.readText() })
            val features=json.getJSONArray("features")
            require(features.length()==1)
            val g=features.getJSONObject(0).getJSONObject("geometry")
            require(g.getString("type")=="LineString")
            val coords=g.getJSONArray("coordinates")
            return Route((0 until coords.length()).map { i ->
                coords.getJSONArray(i).let { GeoPoint(it.getDouble(1),it.getDouble(0)) }
            },info)
        }
    }
}

data class NavFix(val point: GeoPoint, val ns: Long, val accuracy: Double?, val flags: String="",
    val source: String="GPS",val speed: Double?=null,val bearing: Double?=null,val observationId: Long=0)
fun currentPosition(fix: NavFix?,now: Long): Boolean = fix!=null && fix.point.valid &&
    fix.flags.isEmpty() && now>=fix.ns && now-fix.ns<=5_000_000_000L &&
    fix.accuracy?.let { it.isFinite() && it>0 }==true

/** Derived progress only. Never overwrites a phone fix or the imported geometry. */
class PathProgress {
    private var stable: Pair<NavFix,Projection>?=null
    private var candidate: Pair<NavFix,Projection>?=null
    private var since=0L
    private var count=0
    var reason="WAITING_FOR_READINGS"; private set
    fun reset() { stable=null;candidate=null;count=0;since=0;reason="RESET" }
    fun suspend() {candidate=null;count=0;since=0;reason="WAITING_FOR_FRESH_READINGS"}
    fun update(route: Route,fix: NavFix,now: Long): Double? {
        fun wait(why: String): Double? {reason=why;return null}
        if(!currentPosition(fix,now) || fix.accuracy!!>15) {suspend();return wait("POOR_OR_STALE_POSITION")}
        val q=route.xy(fix.point)
        val all=route.plane.zipWithNext().mapIndexed { i,(a,b) ->
            val v=b-a;val w=q-a
            val t=if(v.length==0.0) 0.0 else ((w.x*v.x+w.y*v.y)/(v.length*v.length)).coerceIn(0.0,1.0)
            Projection(route.stations[i]+t*v.length,(q-XY(a.x+t*v.x,a.y+t*v.y)).length)
        }
        val nearest=all.minBy {it.distance}
        if(nearest.distance>max(8.0,fix.accuracy)) {suspend();return wait("OUTSIDE_MATCHING_CORRIDOR")}
        val old=stable
        val displacement=old?.let {(q-route.xy(it.first.point)).length} ?: 0.0
        val allowance=max(10.0,2*displacement+fix.accuracy)
        val spatial=all.filter {it.distance<=min(max(8.0,fix.accuracy),nearest.distance+max(2.0,fix.accuracy*.5))}
        val local=if(old==null) spatial else spatial.filter {abs(it.along-old.second.along)<=allowance}
        val rejoining=old!=null && local.isEmpty()
        var options=if(rejoining) spatial else local
        // Direction is evidence only after movement exceeds uncertainty. Never use a stationary bearing.
        if(old!=null && displacement>max(4.0,2*fix.accuracy)) {
            val movement=q-route.xy(old.first.point)
            val aligned=options.filter { p ->
                val sign=if(p.along>=old.second.along) 1 else -1
                val tangent=route.at(p.along+sign*4)-route.at(p.along-sign*4)
                tangent.length>0 && (tangent.x*movement.x+tangent.y*movement.y)/(tangent.length*movement.length)>.5
            }
            if(aligned.isNotEmpty()) options=aligned
            else if(rejoining) {suspend();return wait("REJOIN_DIRECTION_UNCLEAR")}
        }
        if(options.isEmpty()) {suspend();return wait("NO_COMPATIBLE_SEGMENT")}
        // Prefer continuity among spatially equivalent projections, not an arbitrary nearest later lap.
        val p=if(old==null) options.minBy {it.distance} else options.minBy {it.distance+.1*abs(it.along-old.second.along)}
        if(options.any {abs(it.along-p.along)>25}) {suspend();return wait("AMBIGUOUS_PARALLEL_OR_LOOP")}
        val prior=candidate
        if(prior!=null && fix.ns<=prior.first.ns) return if(fix.ns==prior.first.ns && count>=3 && fix.ns-since>=2_000_000_000L) p.along else null
        if(prior==null || fix.ns-prior.first.ns>5_000_000_000L || fix.source!=prior.first.source ||
            abs(p.along-prior.second.along)>max(15.0,(q-route.xy(prior.first.point)).length*2+fix.accuracy) ||
            (q-route.xy(prior.first.point)).length>max(15.0,fix.accuracy+prior.first.accuracy!!+4*(fix.ns-prior.first.ns)/1e9)) {
            since=fix.ns;count=0
        }
        candidate=fix to p;count++
        if(count<3 || fix.ns-since<2_000_000_000L) return wait("CONFIRMING_PATH_PROGRESS")
        if(rejoining && displacement<=2*fix.accuracy) return wait("CONFIRMING_REJOIN_MOVEMENT")
        stable=fix to p;reason=if(rejoining) "REJOINED" else "MATCHED"
        return p.along
    }
}

enum class GuideKind { WAITING, UNCERTAIN, LOST, OUTSIDE, FOLLOW, NEAR_END }
data class Guidance(val kind: GuideKind, val title: String, val advice: String,
                    val remaining: Double?=null, val along: Double?=null)

/** Conservative pilot cues, not calibrated confidence or proof of physical path membership. */
fun guidance(route: Route, fix: NavFix?, nowNs: Long, toB: Boolean, matchedAlong: Double?=null): Guidance {
    if(fix==null) return Guidance(GuideKind.WAITING,"Finding your location",
        "Stand near the walkway with a view of the sky. Your position will appear when the phone finds it.")
    val age=(nowNs-fix.ns)/1e9
    if(age>5) return Guidance(GuideKind.LOST,"Location updates have stopped",
        "Directions are paused. Stay on the visible walkway and wait for your position to return.")
    if(age<0 || !fix.point.valid || fix.flags.isNotEmpty() || fix.accuracy==null ||
        !fix.accuracy.isFinite() || fix.accuracy<=0 || fix.accuracy>20) {
        return Guidance(GuideKind.UNCERTAIN,"Your position is uncertain",
            "The phone cannot place you closely enough for guidance. Wait in a more open spot if possible.")
    }
    val p=route.project(fix.point)
    if(p.distance>max(12.0,2*fix.accuracy)) return Guidance(GuideKind.OUTSIDE,"Outside the mapped walkway",
        "Only this walkway is mapped. No route from your position is known. Use a known entrance; do not walk straight across unmapped ground.")
    val along=matchedAlong ?: p.along
    val remaining=if(toB) route.length-along else along
    val end=if(toB) route.plane.last() else route.plane.first()
    val near=(route.xy(fix.point)-end).length<=8 && fix.accuracy<=10 && remaining<=8
    return if(near) Guidance(GuideKind.NEAR_END,"Near end ${if(toB) "B" else "A"}",
        "Check the real endpoint before tapping Finish. GPS cannot confirm the exact doorway or edge.",remaining,along)
    else Guidance(GuideKind.FOLLOW,"Follow the path toward ${if(toB) "B" else "A"}",
        "Follow the map arrows ${route.direction(along,toB)}. Keep to the visible walkway; the blue dot may wander.",remaining,along)
}

/** Wrong-way cue requires an observed reversal over time; nothing is inferred during an outage. */
class ProgressWatch {
    private val history=ArrayDeque<Pair<Long,Double>>()
    fun reset()=history.clear()
    fun away(ns: Long, remaining: Double): Boolean {
        if(history.lastOrNull()?.first?.let { ns<=it || ns-it>5_000_000_000L }==true) reset()
        history.addLast(ns to remaining)
        while(history.size>1 && ns-history.first().first>12_000_000_000L) history.removeFirst()
        return history.size>=4 && ns-history.first().first>=5_000_000_000L && remaining-history.first().second>12
    }
}
