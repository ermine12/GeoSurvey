package org.geosurvey

enum class Access { Precise, Approximate, Denied }

fun permissionLevel(fine: Boolean, coarse: Boolean) = when {
    fine -> Access.Precise
    coarse -> Access.Approximate
    else -> Access.Denied
}

data class Inventory(
    val device: String, val fingerprint: String, val access: Access, val locationOn: Boolean,
    val gpsDeclared: Boolean, val providers: List<String>, val gpsEnabled: Boolean,
    val sensors: List<String>
) {
    val canProbe get() = access == Access.Precise && locationOn && "gps" in providers && gpsEnabled

    fun describe() = buildString {
        appendLine(device)
        appendLine("Location permission: ${access.name}")
        appendLine("System location: ${if (locationOn) "on" else "off"}")
        appendLine("GPS feature declared: $gpsDeclared")
        appendLine("GPS provider enabled: $gpsEnabled")
        appendLine("Providers: ${providers.joinToString().ifEmpty { "none listed" }}")
        appendLine()
        appendLine("Sensors listed by Android")
        sensors.forEach { appendLine(it) }
    }.trimEnd()
}

// Distinct, widely separated navigation bands on one SV in one status epoch.
// Grouping the L1/E1/G1 neighbourhood avoids counting GLONASS frequency channels twice.
fun carrierBand(hz: Float): String? = when (hz / 1_000_000f) {
    in 1164f..1190f -> "L5/E5a"
    in 1191f..1215f -> "E5/E5b"
    in 1216f..1255f -> "L2/G2"
    in 1260f..1300f -> "E6/B3"
    in 1559f..1610f -> "L1/E1/G1"
    else -> null
}

data class Signal(val constellation: Int, val svid: Int, val hz: Float)
fun hasMultipleBands(epoch: List<Signal>): Boolean =
    epoch.filter { it.constellation > 0 && it.svid > 0 }.groupBy { it.constellation to it.svid }
        .values.any { sv -> sv.mapNotNull { carrierBand(it.hz) }.distinct().size >= 2 }

