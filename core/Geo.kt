package com.railwake.core

import kotlin.math.*

object Geo {
    private const val R = 6371.0088

    fun distanceKm(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).pow(2)
        return 2 * R * asin(min(1.0, sqrt(h)))
    }

    /** Returns (fraction along a->b in 0..1, cross-track km). Flat-earth, fine for short segments. */
    fun project(p: GeoPoint, a: GeoPoint, b: GeoPoint): Pair<Double, Double> {
        val k = cos(Math.toRadians(a.lat))
        val bx = (b.lon - a.lon) * k
        val by = b.lat - a.lat
        val px = (p.lon - a.lon) * k
        val py = p.lat - a.lat
        val len2 = bx * bx + by * by
        val t = if (len2 == 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
        val near = GeoPoint(a.lat + t * by, a.lon + t * (b.lon - a.lon))
        return t to distanceKm(p, near)
    }
}
