package com.railwake.core

enum class Movement { UNKNOWN, CRUISING, SLOWING, STATION_HALT, OUTER_HALT, UNEXPLAINED_HALT }

class HaltDetector(private val route: Route) {
    private var stoppedSince: Long? = null

    /** A halt never raises an alarm by itself; it only informs the user. */
    fun classify(nowMs: Long, km: Double, recentKmh: Double?, cruiseKmh: Double?): Movement {
        val v = recentKmh ?: return Movement.UNKNOWN
        if (v >= 5) {
            stoppedSince = null
            return if (cruiseKmh != null && v < cruiseKmh * 0.6) Movement.SLOWING else Movement.CRUISING
        }
        val since = stoppedSince ?: nowMs.also { stoppedSince = it }
        if (nowMs - since < 60_000) return Movement.SLOWING
        if (route.stops.any { kotlin.math.abs(it.km - km) <= 0.8 }) return Movement.STATION_HALT
        if (route.stops.any { it.km - km in 0.8..5.0 }) return Movement.OUTER_HALT
        return Movement.UNEXPLAINED_HALT
    }
}
