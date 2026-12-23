package com.railwake.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.railwake.core.Stage
import com.railwake.settings.JourneyStore
import com.railwake.tracking.TrackingService
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import javax.inject.Inject

/** The safety net: fires even if the tracking service has been killed (not after force-stop). */
object BackupAlarm {
    fun canBeExact(c: Context) =
        Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun schedule(c: Context, at: Long) {
        val m = c.getSystemService(AlarmManager::class.java)
        val pi = AlarmReceiver.pending(c, AlarmReceiver.BACKUP)
        if (canBeExact(c)) m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancel(c: Context) = c.getSystemService(AlarmManager::class.java)
        .cancel(AlarmReceiver.pending(c, AlarmReceiver.BACKUP))
}

@AndroidEntryPoint
class AlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var store: JourneyStore

    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val j = store.current() ?: return@launch
                when (intent.action) {
                    ACK -> {
                        store.update { it.copy(acknowledged = it.stage) }
                        AlarmRinger.stop(context)
                        Notifications.cancel(context, Notifications.ALARM_ID)
                    }
                    BACKUP -> if (j.acknowledged < Stage.WAKE) {
                        store.update { it.copy(stage = maxOf(it.stage, Stage.WAKE)) }
                        Notifications.post(context, Notifications.ALARM_ID, Notifications.alarm(
                            context, "Check your position: ${j.toName}",
                            "Backup alarm. Your station may be approaching."))
                        AlarmRinger.start(context, Stage.WAKE)
                        BackupAlarm.schedule(context, System.currentTimeMillis() + 120_000)
                        // Keep the process alive and escalating if Android allows it.
                        runCatching { TrackingService.start(context) }
                    }
                }
            } finally { result.finish() }
        }
    }

    companion object {
        const val ACK = "com.railwake.ACK"
        const val BACKUP = "com.railwake.BACKUP"
        fun pending(c: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
            c, action.hashCode(), Intent(c, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}

@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject lateinit var store: JourneyStore

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val result = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val j = store.current() ?: return@launch
                j.backupAt?.let { BackupAlarm.schedule(context, maxOf(it, System.currentTimeMillis() + 10_000)) }
                // Android does not let location tracking restart reliably from boot, so ask the user.
                Notifications.problem(context, "Your phone restarted. The backup alarm is restored, but GPS tracking is off. Tap to resume.")
            } finally { result.finish() }
        }
    }
}
