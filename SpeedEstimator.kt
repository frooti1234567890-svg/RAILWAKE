package com.railwake.core

class SpeedEstimator(private val windowMs: Long = 15 * 60_000) {
    private val samples = ArrayDeque<Pair<Long, Double>>() // time, km/h
    private var lastMoving: Double? = null

    fun add(timeMs: Long, kmh: Double) {
        if (kmh.isNaN() || kmh < 0 || kmh > 200) return
        samples.addLast(timeMs to kmh)
        while (samples.first().first < timeMs - windowMs) samples.removeFirst()
        cruisingKmh()?.let { lastMoving = it }
    }

    /** Recency-weighted average of moving samples; stops are excluded. */
    fun cruisingKmh(): Double? {
        val moving = samples.filter { it.second >= MOVING_KMH }
        if (moving.isEmpty()) return lastMoving
        val start = moving.first().first
        var sum = 0.0; var weights = 0.0
        for ((t, v) in moving) {
            val w = 1.0 + (t - start).toDouble() / windowMs * 3
            sum += v * w; weights += w
        }
        return sum / weights
    }

    /** Median of the last two minutes, used to detect changes. */
    fun recentKmh(nowMs: Long): Double? {
        val r = samples.filter { it.first >= nowMs - 120_000 }.map { it.second }.sorted()
        return if (r.isEmpty()) null else r[r.size / 2]
    }

    fun isStable(nowMs: Long): Boolean {
        val c = cruisingKmh() ?: return false
        val r = recentKmh(nowMs) ?: return false
        return samples.size >= 5 && kotlin.math.abs(r - c) <= c * 0.25
    }

    companion object { const val MOVING_KMH = 15.0 }
}
