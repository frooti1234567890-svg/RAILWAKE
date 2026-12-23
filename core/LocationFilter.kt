package com.railwake.core

/** Rejects stale, vague and impossible readings. */
class LocationFilter(private val maxAccuracyM: Float = 200f, private val maxAgeMs: Long = 60_000) {
    private var last: Fix? = null
    private var pending: Fix? = null
    private var jumps = 0

    fun accept(fix: Fix, nowMs: Long): Boolean {
        if (fix.accuracyM <= 0f || fix.accuracyM > maxAccuracyM) return false
        if (nowMs - fix.timeMs > maxAgeMs) return false
        val prev = last
        if (prev != null) {
            if (fix.timeMs <= prev.timeMs) return false
            if (!plausible(prev, fix)) {
                // Three mutually consistent "jumps" mean the old position was the wrong one.
                jumps = if (pending?.let { plausible(it, fix) } == true) jumps + 1 else 1
                pending = fix
                if (jumps < 3) return false
            }
        }
        last = fix; pending = null; jumps = 0
        return true
    }

    private fun plausible(a: Fix, b: Fix): Boolean {
        val hours = (b.timeMs - a.timeMs) / 3_600_000.0
        if (hours <= 0) return false
        val slackKm = (a.accuracyM + b.accuracyM) / 1000.0
        return Geo.distanceKm(a.location, b.location) - slackKm <= 220.0 * hours
    }
}
