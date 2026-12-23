package com.railwake.core

data class PackStop(val stationId: String, val km: Double)
data class PackRoute(val id: String, val name: String, val stops: List<PackStop>, val geometry: List<TrackPoint>)
data class DataPack(
    val id: String, val name: String, val version: String, val source: String,
    val stations: List<Station>, val routes: List<PackRoute>,
)

object PackValidator {
    const val MAX_PROBLEMS = 20

    fun validate(p: DataPack): List<String> {
        val out = mutableListOf<String>()
        fun bad(m: String) { if (out.size < MAX_PROBLEMS) out += m }
        if (p.id.isBlank() || p.version.isBlank() || p.source.isBlank()) bad("Pack id, version and source are required")
        if (p.stations.isEmpty() || p.routes.isEmpty()) bad("Pack has no stations or no routes")
        p.stations.groupBy { it.id }.filter { it.value.size > 1 }.keys.forEach { bad("Duplicate station id $it") }
        p.stations.groupBy { it.code }.filter { it.value.size > 1 }.keys.forEach { bad("Duplicate station code $it") }
        for (s in p.stations) {
            if (s.name.isBlank() || s.code.isBlank()) bad("Station ${s.id} lacks a name or code")
            if (!valid(s.location)) bad("Station ${s.code} has invalid coordinates")
        }
        val byId = p.stations.associateBy { it.id }
        p.routes.groupBy { it.id }.filter { it.value.size > 1 }.keys.forEach { bad("Duplicate route id $it") }
        for (r in p.routes) {
            if (r.stops.size < 2) bad("Route ${r.id} needs at least two stops")
            r.stops.filter { it.stationId !in byId }.forEach { bad("Route ${r.id} refers to missing station ${it.stationId}") }
            if (r.stops.map { it.stationId }.distinct().size != r.stops.size) bad("Route ${r.id} repeats a station")
            for ((a, b) in r.stops.zipWithNext()) {
                if (b.km <= a.km) { bad("Route ${r.id}: distances must increase"); continue }
                val from = byId[a.stationId] ?: continue
                val to = byId[b.stationId] ?: continue
                if (Geo.distanceKm(from.location, to.location) > (b.km - a.km) * 1.03 + 0.2)
                    bad("Route ${r.id}: rail distance ${a.stationId}-${b.stationId} is shorter than a straight line")
            }
            if (r.geometry.any { !valid(it.location) }) bad("Route ${r.id} has invalid track coordinates")
            if (r.geometry.zipWithNext().any { (a, b) -> b.km < a.km }) bad("Route ${r.id}: track distances go backwards")
            if (r.geometry.isNotEmpty() && r.stops.isNotEmpty() &&
                (r.geometry.first().km > r.stops.first().km + 0.5 || r.geometry.last().km < r.stops.last().km - 0.5))
                bad("Route ${r.id}: track geometry does not cover all stops")
        }
        return out
    }

    private fun valid(g: GeoPoint) =
        g.lat in -90.0..90.0 && g.lon in -180.0..180.0 && !(g.lat == 0.0 && g.lon == 0.0)
}
