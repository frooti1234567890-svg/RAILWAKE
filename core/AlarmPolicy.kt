package com.railwake.core

enum class AlarmMode { TIME, DISTANCE }
/** value is minutes for TIME and kilometres for DISTANCE. */
data class AlarmSetting(val mode: AlarmMode, val value: Double) {
    init { require(value > 0 && value <= 500) { "Alarm value out of range" } }
}
enum class Stage { NONE, GENTLE, WAKE, URGENT }

object AlarmPolicy {
    /** [earliestMinutes] and [earliestKm] are the soonest plausible arrival, not the average. */
    fun stageFor(setting: AlarmSetting, earliestMinutes: Double, earliestKm: Double): Stage {
        val (x, urgent) = when (setting.mode) {
            AlarmMode.TIME -> earliestMinutes to minOf(8.0, setting.value / 3)
            AlarmMode.DISTANCE -> earliestKm to minOf(2.0, setting.value / 3)
        }
        return when {
            x <= urgent -> Stage.URGENT
            x <= setting.value * 0.6 -> Stage.WAKE
            x <= setting.value -> Stage.GENTLE
            else -> Stage.NONE
        }
    }

    /** A gentle reminder nobody acknowledges must not stay gentle. */
    fun escalateIfIgnored(stage: Stage, millisUnacknowledged: Long): Stage = when {
        stage == Stage.GENTLE && millisUnacknowledged >= 120_000 -> Stage.WAKE
        stage == Stage.WAKE && millisUnacknowledged >= 180_000 -> Stage.URGENT
        else -> stage
    }

    val snoozeMinutes = listOf(1, 3, 5)
    fun canSnooze(stage: Stage, earliestMinutes: Double, snooze: Int) =
        stage != Stage.URGENT && earliestMinutes > snooze + 5

    /**
     * Wall-clock time for the AlarmManager safety net. It may always move earlier.
     * It moves later only with a fresh, on-route fix
     * (confidence above LOW), never on a stale or uncertain position.
     */
    fun backupTime(current: Long?, proposed: Long, confidence: Confidence, now: Long): Long {
        val p = maxOf(proposed, now + 5_000)
        return when {
            current == null || p < current -> p
            confidence != Confidence.LOW -> p
            else -> current
        }
    }
}

enum class TrackingMode(val intervalMs: Long, val highAccuracy: Boolean) {
    LOW_POWER(180_000, false), BALANCED(60_000, true), ACTIVE(10_000, true)
}

data class TrackingThresholds(val balancedKm: Double = 80.0, val activeKm: Double = 30.0) {
    fun modeFor(remainingKm: Double, earliestMinutes: Double, leadMinutes: Double) = when {
        remainingKm <= activeKm || earliestMinutes <= leadMinutes + 15 -> TrackingMode.ACTIVE
        remainingKm <= balancedKm || earliestMinutes <= leadMinutes + 45 -> TrackingMode.BALANCED
        else -> TrackingMode.LOW_POWER
    }
}
