package com.railwake.core

data class Snapshot(
    val km: Double,
    val remainingKm: Double,
    val earliestRemainingKm: Double,
    val etaMinutes: Double?,
    val earliestMinutes: Double,
    val speedKmh: Double?,
    val secondsSinceFix: Long?,
    val accuracyM: Float?,
    val confidence: Confidence,
    val movement: Movement,
    val stage: Stage,
    val offRoute: Boolean,
    val passedDestination: Boolean,
    val mode: TrackingMode,
)

/**
 * One journey. Feed GPS readings with [onFix] and call [snapshot] periodically.
 * Where data is uncertain the alarm errs towards sounding early.
 */
class JourneyTracker(
    private val route: Route,
    boardingId: String,
    destinationId: String,
    private val setting: AlarmSetting,
    private val startMs: Long,
    private val thresholds: TrackingThresholds = TrackingThresholds(),
    restoredKm: Double? = null,
    restoredStage: Stage = Stage.NONE,
) {
    private val boardKm = requireNotNull(route.kmOf(boardingId)) { "Boarding station not on route" }
    private val destKm = requireNotNull(route.kmOf(destinationId)) { "Destination not on route" }
    init { require(destKm > boardKm) { "Destination must be after boarding station" } }

    private val matcher = RouteMatcher(route)
    private val filter = LocationFilter()
    private val speeds = SpeedEstimator()
    private val halts = HaltDetector(route)
    private var km = restoredKm ?: boardKm
    private var lastFix: Fix? = null
    private var crossTrack = 0.0
    private var offCount = 0
    var stage = restoredStage
        private set

    fun onFix(fix: Fix, nowMs: Long): Boolean {
        if (!filter.accept(fix, nowMs)) return false
        val prev = lastFix
        val dt = prev?.let { (fix.timeMs - it.timeMs) / 1000.0 } ?: 0.0
        // After a restart or before the first fix, search the whole route.
        val m = matcher.match(fix, if (prev == null) null else km, dt)
        crossTrack = m.crossTrackKm
        if (m.onRoute) {
            val derived = if (prev != null && dt >= 5) kotlin.math.abs(m.km - km) / dt * 3600 else null
            (fix.speedMps?.let { it * 3.6 } ?: derived)?.let { speeds.add(fix.timeMs, it) }
            km = m.km
            offCount = 0
        } else offCount++
        lastFix = fix
        return true
    }

    fun snapshot(nowMs: Long): Snapshot {
        val fix = lastFix
        val age = (nowMs - (fix?.timeMs ?: startMs)).coerceAtLeast(0) / 1000
        val offRoute = offCount >= 3
        // A reading is stale once two expected updates have been missed.
        val stale = fix == null || age > 420 || offRoute
        val cruise = speeds.cruisingKmh()
        val recent = if (stale) null else speeds.recentKmh(nowMs)

        // Fastest the train could plausibly be going, used for trigger decisions.
        val fast = maxOf(cruise ?: DEFAULT_FAST_KMH, recent ?: 0.0, FLOOR_KMH) * 1.15
        val unseenKm = if (stale) fast * age / 3600.0 else 0.0
        val marginKm = (fix?.accuracyM ?: 0f) / 1000.0
        val remaining = (destKm - km).coerceAtLeast(0.0)
        val earliestKm = (destKm - km - unseenKm - marginKm).coerceAtLeast(0.0)
        val earliestMin = earliestKm / fast * 60
        val eta = cruise?.let { (remaining / it.coerceAtLeast(FLOOR_KMH)) * 60 }

        val confidence = when {
            stale || cruise == null -> Confidence.LOW
            age <= 90 && fix!!.accuracyM <= 50 && route.hasGeometry && crossTrack <= 0.3 &&
                speeds.isStable(nowMs) -> Confidence.HIGH
            else -> Confidence.MEDIUM
        }
        val passed = !stale && km > destKm + 0.5
        val computed = if (passed) Stage.URGENT else AlarmPolicy.stageFor(setting, earliestMin, earliestKm)
        if (computed > stage) stage = computed // stages never go backwards or repeat

        val lead = if (setting.mode == AlarmMode.TIME) setting.value else setting.value / fast * 60
        return Snapshot(
            km, remaining, earliestKm, eta, earliestMin, recent, fix?.let { age }, fix?.accuracyM,
            confidence,
            if (stale) Movement.UNKNOWN else halts.classify(nowMs, km, recent, cruise),
            stage, offRoute, passed,
            thresholds.modeFor(remaining, earliestMin, lead),
        )
    }

    companion object {
        const val FLOOR_KMH = 40.0
        const val DEFAULT_FAST_KMH = 90.0
    }
}
