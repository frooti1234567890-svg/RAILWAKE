package com.railwake.core

data class GeoPoint(val lat: Double, val lon: Double)

data class Station(
    val id: String, val name: String, val code: String,
    val location: GeoPoint, val city: String = "", val state: String = "",
)

data class Stop(val station: Station, val km: Double)

/** A surveyed track point with its distance along the route. */
data class TrackPoint(val location: GeoPoint, val km: Double)

data class Route(
    val id: String, val name: String,
    val stops: List<Stop>,
    val geometry: List<TrackPoint> = emptyList(),
) {
    val hasGeometry get() = geometry.size >= 2
    /** Surveyed track if present; otherwise station-to-station chords (lower confidence).
     *  Distances always come from the data pack, never from chord length. */
    val path: List<TrackPoint> =
        if (hasGeometry) geometry else stops.map { TrackPoint(it.station.location, it.km) }
    fun kmOf(stationId: String): Double? = stops.firstOrNull { it.station.id == stationId }?.km
}

/** timeMs must come from a monotonic clock, not wall time. */
data class Fix(val location: GeoPoint, val accuracyM: Float, val timeMs: Long, val speedMps: Float? = null)

enum class Confidence { LOW, MEDIUM, HIGH }
