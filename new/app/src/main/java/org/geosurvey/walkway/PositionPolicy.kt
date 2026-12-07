package org.geosurvey.walkway

import kotlin.math.*

/** No network traffic. Android validation is evidence of internet reachability, not GNSS accuracy. */
class InternetGate {
    private var identity: String?=null
    private var valid=false
    private var since=0L
    private val changes=ArrayDeque<Long>()
    private var quietUntil=0L
    fun observe(network: String?,validated: Boolean,now: Long) {
        if(identity==network && valid==validated) return
        identity=network;valid=validated;since=now
        changes.addLast(now)
        while(changes.isNotEmpty() && now-changes.first()>30_000_000_000L) changes.removeFirst()
        if(changes.size>=3) quietUntil=now+15_000_000_000L
    }
    fun usable(now: Long)=valid && identity!=null && now-since>=3_000_000_000L && now>=quietUntil
}

data class Selection(val selected: NavFix?,val accepted: Boolean,val reason: String)

/** Selects original observations; never averages, edits, or fabricates a coordinate. */
class PositionSelector {
    var selected: NavFix?=null; private set
    private val candidates=mutableMapOf<String,NavFix>()
    private var anchor: NavFix?=null
    private var pending: NavFix?=null
    private var pendingSince=0L
    private var confirmations=0
    fun removeAssisted(now: Long): Selection {
        candidates.remove("ASSISTED")
        if(selected?.source=="ASSISTED") {anchor=selected;selected=null}
        pending=null;confirmations=0
        return candidates["GPS"]?.let { consider(it,now) } ?: Selection(selected,false,"OFFLINE_WAITING_FOR_GPS")
    }
    fun consider(fix: NavFix,now: Long): Selection {
        fun reject(reason: String)=Selection(selected,false,reason)
        if(!currentPosition(fix,now)) return reject("STALE_INVALID_OR_FLAGGED")
        if(fix.accuracy!!>50) return reject("REPORTED_RADIUS_OVER_50M")
        val prior=candidates[fix.source]
        if(prior==null || fix.ns>prior.ns) candidates[fix.source]=fix
        val old=selected ?: anchor
        if(selected!=null && fix.ns<=selected!!.ns) return reject("NOT_NEWER_THAN_SELECTED")
        val delta=old?.let {max(0.0,(fix.ns-it.ns)/1e9)} ?: 0.0
        val displacement=old?.let {distanceMeters(it.point,fix.point)} ?: 0.0
        val switch=old!=null && old.source!=fix.source
        val jump=old!=null && displacement>max(12.0,old.accuracy!!+fix.accuracy+3.0*delta.coerceAtMost(5.0))
        val gap=old!=null && delta>5
        if(old!=null && (jump || gap || (switch && displacement>max(8.0,old.accuracy!!+fix.accuracy)))) {
            val p=pending
            if(p!=null && fix.ns==p.ns && fix.source==p.source) return reject("AWAITING_DISTINCT_CONFIRMATIONS")
            if(p==null || p.source!=fix.source || fix.ns<=p.ns || fix.ns-p.ns>5_000_000_000L ||
                distanceMeters(p.point,fix.point)>max(10.0,p.accuracy!!+fix.accuracy+3*(fix.ns-p.ns)/1e9)) {
                pendingSince=fix.ns;confirmations=0
            }
            pending=fix;confirmations++
            if(confirmations<3 || fix.ns-pendingSince<2_000_000_000L) return reject("CONFIRMING_REACQUISITION_OR_JUMP")
        } else if(old!=null && selected!=null && currentPosition(old,now)) {
            // A recent, materially better reading is not displaced merely by a newer timestamp.
            val allowance=old.accuracy!!+2.0*delta
            if(fix.accuracy>allowance) return reject("WORSE_THAN_RECENT_SELECTED")
            if(switch && delta<3 && fix.accuracy>old.accuracy*.8) return reject("KEEPING_CURRENT_SOURCE")
        }
        selected=fix;anchor=null;pending=null;confirmations=0
        return Selection(fix,true,if(switch) "SOURCE_CHANGE_CONFIRMED" else if(jump || gap) "REACQUIRED" else "SELECTED")
    }
}

fun distanceMeters(a: GeoPoint,b: GeoPoint): Double {
    val lat1=Math.toRadians(a.lat);val lat2=Math.toRadians(b.lat)
    val h=sin((lat2-lat1)/2).pow(2)+cos(lat1)*cos(lat2)*sin(Math.toRadians(b.lon-a.lon)/2).pow(2)
    return 2*6371008.8*asin(sqrt(h.coerceIn(0.0,1.0)))
}
