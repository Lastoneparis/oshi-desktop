package com.oshi.desktop.feed

import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * __FEED_V2_2026_12_08__ FEED_V2_SPEC §B.5 — "near you", computed on this computer only.
 *
 * Geohash (base32 `0123456789bcdefghjkmnpqrstuvwxyz`), haversine on R = 6 371 km, the 50 km
 * threshold, and the distance label. The user's point never leaves the device: the only thing ever
 * sent is [encode] at precision 3 (~156 km), and only when the "Nearby" chip is tapped.
 */
object FeedGeo {
    private const val BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz"
    const val EARTH_RADIUS_KM = 6371.0
    const val NEAR_KM = 50.0
    private const val KM_PER_MILE = 1.609344

    data class Point(val lat: Double, val lon: Double)

    fun isValid(hash: String?, length: Int? = null): Boolean =
        hash != null && hash.isNotEmpty() && hash.length <= 12 && (length == null || hash.length == length) &&
            hash.all { BASE32.indexOf(it) >= 0 }

    /** The centre of a geohash cell, or null for an invalid hash. Case-insensitive. */
    fun decode(hash: String?): Point? {
        val h = hash?.lowercase(Locale.ROOT) ?: return null
        if (!isValid(h)) return null
        var latLo = -90.0; var latHi = 90.0
        var lonLo = -180.0; var lonHi = 180.0
        var even = true
        for (c in h) {
            val v = BASE32.indexOf(c)
            for (bit in 4 downTo 0) {
                val on = (v shr bit) and 1 == 1
                if (even) { val mid = (lonLo + lonHi) / 2; if (on) lonLo = mid else lonHi = mid }
                else { val mid = (latLo + latHi) / 2; if (on) latLo = mid else latHi = mid }
                even = !even
            }
        }
        return Point((latLo + latHi) / 2, (lonLo + lonHi) / 2)
    }

    fun encode(lat: Double, lon: Double, precision: Int): String {
        require(precision in 1..12)
        var latLo = -90.0; var latHi = 90.0
        var lonLo = -180.0; var lonHi = 180.0
        val sb = StringBuilder(precision)
        var even = true
        var bit = 0; var ch = 0
        while (sb.length < precision) {
            if (even) {
                val mid = (lonLo + lonHi) / 2
                if (lon >= mid) { ch = (ch shl 1) or 1; lonLo = mid } else { ch = ch shl 1; lonHi = mid }
            } else {
                val mid = (latLo + latHi) / 2
                if (lat >= mid) { ch = (ch shl 1) or 1; latLo = mid } else { ch = ch shl 1; latHi = mid }
            }
            even = !even
            if (++bit == 5) { sb.append(BASE32[ch]); bit = 0; ch = 0 }
        }
        return sb.toString()
    }

    fun haversineKm(a: Point, b: Point): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_KM * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Distance from [user] to the centre of the channel's cell, when it is ≤ 50 km; else null. */
    fun nearKm(user: Point?, channelGeo: String?): Double? {
        val u = user ?: return null
        val c = decode(channelGeo) ?: return null
        val d = haversineKm(u, c)
        return if (d <= NEAR_KM) d else null
    }

    /** Countries that measure road distance in miles. */
    private val MILES = setOf("US", "GB", "LR", "MM")

    fun usesMiles(locale: Locale): Boolean = locale.country.uppercase(Locale.ROOT) in MILES

    /**
     * The pill text after "Near you · ": `12 km`, `< 1 km`, `7 mi`, `< 1 mi`. Whole units: the
     * channel's cell is ~20 km wide, a decimal would claim a precision that is not there.
     */
    fun distanceLabel(km: Double, miles: Boolean): String {
        val v = if (miles) km / KM_PER_MILE else km
        val unit = if (miles) "mi" else "km"
        return if (v < 1.0) "< 1 $unit" else "${v.roundToInt()} $unit"
    }

    /** The whole number read out by the screen reader ("Near you, 12 kilometres"); 0 = under one. */
    fun distanceWhole(km: Double, miles: Boolean): Int {
        val v = if (miles) km / KM_PER_MILE else km
        return if (v < 1.0) 0 else v.roundToInt()
    }
}
