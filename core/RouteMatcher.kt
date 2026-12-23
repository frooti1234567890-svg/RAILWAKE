package com.railwake.core

data class Match(val km: Double, val crossTrackKm: Double, val onRoute: Boolean)

class RouteMatcher(private val route: Route) {
    /**
     * Prefers segments reachable from [previousKm] so that loops or parallel legs do not
     * cause jumps. Falls back to the whole route when nothing nearby fits.
     */
    fun match(fix: Fix, previousKm: Double?, secondsSincePrevious: Double = 0.0): Match {
        val limit = (if (route.hasGeometry) 1.0 else 8.0) + fix.accuracyM / 1000.0
        val all = route.path.zipWithNext().map { (a, b) ->
            val (t, cross) = Geo.project(fix.location, a.location, b.location)
            (a.km + t * (b.km - a.km)) to cross
        }
        require(all.isNotEmpty()) { "Route needs at least two points" }
        val window = previousKm?.let { prev ->
            val ahead = prev + 3.0 + secondsSincePrevious * MAX_KMH / 3600.0
            all.filter { it.first in (prev - 3.0)..ahead && it.second <= limit }
        }.orEmpty()
        val best = window.ifEmpty { all }.minByOrNull { it.second }!!
        return Match(best.first, best.second, best.second <= limit)
    }

    companion object { const val MAX_KMH = 180.0 }
}
