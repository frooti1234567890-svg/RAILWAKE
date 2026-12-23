package com.railwake.tracking

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.*
import com.railwake.alarm.*
import com.railwake.core.*
import com.railwake.data.RailRepository
import com.railwake.settings.ActiveJourney
import com.railwake.settings.JourneyStore
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

object TrackingState {
    val snapshot = MutableStateFlow<Snapshot?>(null)
    @Volatile var snoozedUntil = 0L
}

@AndroidEntryPoint
class TrackingService : LifecycleService() {
    @Inject lateinit var store: JourneyStore
    @Inject lateinit var repo: RailRepository

    private var tracker: JourneyTracker? = null
    private var mode: TrackingMode? = null
    private var loop: Job? = null
    private var ringing = Stage.NONE
    private var ringingSince = 0L
    private val lock = Mutex()

    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val manager by lazy { getSystemService(LocationManager::class.java) }
    private val useFused by lazy {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) == ConnectionResult.SUCCESS
    }
    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(r: LocationResult) { r.locations.forEach(::onLocation) }
    }
    private val platformListener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onLocation(location)
        @Deprecated("Needed on Android 10")
        override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {
            Notifications.problem(this@TrackingService, "GPS is switched off. Turn Location on.")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        try {
            startForeground(Notifications.TRACKING_ID,
                Notifications.tracking(this, "RailWake", "Starting journey tracking"),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } catch (e: Exception) {
            Notifications.problem(this, "Tracking could not start. Open RailWake and resume the journey.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop == null) loop = lifecycleScope.launch { run() }
        return START_STICKY
    }

    private suspend fun run() {
        val j = store.current() ?: return stopSelf()
        val route = repo.route(j.routeId)
        if (route == null) {
            Notifications.problem(this, "The route is missing from the database. Set up your journey again.")
            return stopSelf()
        }
        val start = SystemClock.elapsedRealtime() - (System.currentTimeMillis() - (j.seenAt ?: j.startedAt)).coerceAtLeast(0)
        tracker = JourneyTracker(route, j.fromId, j.toId, j.setting, start, restoredKm = j.km, restoredStage = j.stage)
        request(TrackingMode.ACTIVE)
        while (currentCoroutineContext().isActive) {
            tick()
            delay(15_000)
        }
    }

    private fun onLocation(l: Location) {
        val now = SystemClock.elapsedRealtime()
        val fix = Fix(GeoPoint(l.latitude, l.longitude), if (l.hasAccuracy()) l.accuracy else 1000f,
            l.elapsedRealtimeNanos / 1_000_000, if (l.hasSpeed()) l.speed else null)
        if (tracker?.onFix(fix, now) == true) lifecycleScope.launch { tick() }
    }

    private suspend fun tick() = lock.withLock {
        val t = tracker ?: return@withLock
        val j = store.current() ?: return@withLock stopSelf()
        val now = SystemClock.elapsedRealtime()
        val s = t.snapshot(now)
        TrackingState.snapshot.value = s
        if (j.paused) stopUpdates() else request(s.mode)

        val stage = maxOf(s.stage, j.stage)
        val backup = backupTime(j, s)
        if (backup != j.backupAt && j.acknowledged < Stage.WAKE && now >= TrackingState.snoozedUntil)
            BackupAlarm.schedule(this, backup)
        val seenAt = s.secondsSinceFix?.let { System.currentTimeMillis() - it * 1000 }
        store.update { it.copy(km = s.km, stage = maxOf(it.stage, stage), backupAt = backup, seenAt = seenAt ?: it.seenAt) }

        ring(j, stage, s, now)
        Notifications.post(this, Notifications.TRACKING_ID, Notifications.tracking(this,
            "${j.toName}  •  %.1f km".format(s.remainingKm),
            (s.etaMinutes?.let { "About ${it.toInt()} min" } ?: "ETA not yet known") +
                "  •  confidence ${s.confidence.name.lowercase()}" + if (j.paused) "  •  GPS paused" else ""))
    }

    private fun ring(j: ActiveJourney, stage: Stage, s: Snapshot, now: Long) {
        if (stage == Stage.NONE || stage <= j.acknowledged || now < TrackingState.snoozedUntil) {
            ringing = Stage.NONE // so the next stage, or the end of a snooze, rings again
            return
        }
        if (ringing == Stage.NONE) ringingSince = now
        val level = AlarmPolicy.escalateIfIgnored(maxOf(stage, ringing), now - ringingSince)
        if (level == ringing) return
        ringing = level
        ringingSince = now
        Notifications.post(this, Notifications.ALARM_ID, Notifications.alarm(this,
            if (s.passedDestination) "You may have passed ${j.toName}" else "Approaching ${j.toName}",
            "%.1f km remaining".format(s.remainingKm)))
        AlarmRinger.start(this, level)
    }

    /** Wall-clock time at which the trigger would be reached with no further GPS. */
    private fun backupTime(j: ActiveJourney, s: Snapshot): Long {
        // Once triggered, keep a watchdog a few minutes ahead in case this service is killed.
        if (s.stage != Stage.NONE) return System.currentTimeMillis() + 180_000
        val fast = maxOf(s.speedKmh ?: 0.0, JourneyTracker.DEFAULT_FAST_KMH) * 1.15
        val minutes = when (j.setting.mode) {
            AlarmMode.TIME -> s.earliestMinutes - j.setting.value
            AlarmMode.DISTANCE -> (s.earliestRemainingKm - j.setting.value) / fast * 60
        }
        val now = System.currentTimeMillis()
        return AlarmPolicy.backupTime(j.backupAt, now + (minutes.coerceAtLeast(0.0) * 60_000).toLong(), s.confidence, now)
    }

    @SuppressLint("MissingPermission")
    private fun request(next: TrackingMode) {
        if (next == mode) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Notifications.problem(this, "Precise location is off. Only the backup alarm is active.")
            return
        }
        stopUpdates()
        mode = next
        if (useFused) {
            val priority = if (next.highAccuracy) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
            fused.requestLocationUpdates(LocationRequest.Builder(priority, next.intervalMs).build(), fusedCallback, Looper.getMainLooper())
        }
        // GPS provider directly: always when Play services is absent, and in low-power mode too,
        // because network positioning does not work without coverage.
        if (!useFused || !next.highAccuracy) {
            if (LocationManager.GPS_PROVIDER in manager.allProviders)
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, next.intervalMs, 0f, platformListener, Looper.getMainLooper())
        }
    }

    private fun stopUpdates() {
        if (useFused) fused.removeLocationUpdates(fusedCallback)
        manager.removeUpdates(platformListener)
        mode = null
    }

    override fun onDestroy() {
        stopUpdates()
        AlarmRinger.stop(this)
        TrackingState.snapshot.value = null
        super.onDestroy()
    }

    companion object {
        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, TrackingService::class.java))
        fun stop(c: Context) = c.stopService(Intent(c, TrackingService::class.java))
    }
}
