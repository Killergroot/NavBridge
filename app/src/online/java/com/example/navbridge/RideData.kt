package com.example.navbridge

import java.util.Locale
import kotlin.math.*

internal data class GeoPoint(val lat: Double, val lon: Double) {
    fun metresTo(other: GeoPoint): Double {
        val y = Math.toRadians(other.lat - lat)
        val x = Math.toRadians(other.lon - lon)
        val a = sin(y / 2).pow(2) + cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) * sin(x / 2).pow(2)
        return 12_742_000 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    fun bearingTo(other: GeoPoint): Double {
        val a = Math.toRadians(lat)
        val b = Math.toRadians(other.lat)
        val d = Math.toRadians(other.lon - lon)
        return Math.toDegrees(atan2(sin(d) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(d)))
    }
}

internal fun relativeDirection(target: Double, heading: Double?, speedKmh: Double?): String? {
    if (heading == null || !heading.isFinite() || speedKmh == null || !speedKmh.isFinite() || speedKmh <= 5) return null
    val angle = ((target - heading) % 360 + 360) % 360
    return when {
        angle < 45 || angle >= 315 -> "ahead"
        angle < 135 -> "right"
        angle < 225 -> "behind"
        else -> "left"
    }
}

internal data class RequestContext(val settings: InfoSettings, val ride: Ride?, val elapsed: Long, val epoch: Long)
internal fun Ride.stats() = RideStats(started, metres, milestoneSent, fix?.speedKmh)

internal data class RideFix(val point: GeoPoint, val elapsed: Long, val speedKmh: Double?, val bearing: Double?)
internal data class Ride(val started: Long, val fix: RideFix? = null, val metres: Double = 0.0, val milestoneSent: Int = 0)

// Skip gaps and impossible GPS jumps when acquiring a fix or switching providers.
internal fun riddenSegment(previous: RideFix?, next: RideFix): Double {
    if (previous == null || (next.speedKmh ?: Double.MAX_VALUE) < 1) return 0.0
    val seconds = (next.elapsed - previous.elapsed) / 1000.0
    if (seconds <= 0 || seconds > 30) return 0.0
    val metres = previous.point.metresTo(next.point)
    return if (metres <= 30 + 40 * seconds) metres else 0.0
}

// Written by the service and read by cue delivery on the main thread.
internal object RideState {
    var current: Ride? = null
    var navigationUpdate: (() -> Unit)? = null
    var stop: (() -> Unit)? = null
}

internal fun nearbyLine(label: String, destination: GeoPoint, fix: RideFix): String {
    val metres = fix.point.metresTo(destination)
    val distance = if (metres < 1000) "${metres.roundToInt()} m" else String.format(Locale.ROOT, "%.1f km", metres / 1000)
    val direction = relativeDirection(fix.point.bearingTo(destination), fix.bearing, fix.speedKmh)
    return listOfNotNull(label, distance, direction).joinToString(" ")
}
