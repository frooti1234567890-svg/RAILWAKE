package com.railwake.alarm

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.railwake.MainActivity
import com.railwake.R

object Notifications {
    private const val TRACKING = "tracking"
    private const val ALARM = "alarm"
    const val TRACKING_ID = 1
    const val ALARM_ID = 2
    const val PROBLEM_ID = 3

    fun createChannels(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(TRACKING, "Journey tracking", NotificationManager.IMPORTANCE_LOW))
        // Sound and vibration are produced by AlarmRinger so they can loop on the alarm stream.
        m.createNotificationChannel(NotificationChannel(ALARM, "Station alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false)
        })
    }

    private fun open(c: Context) = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    fun tracking(c: Context, title: String, text: String): Notification =
        NotificationCompat.Builder(c, TRACKING).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text).setOngoing(true)
            .setOnlyAlertOnce(true).setContentIntent(open(c)).build()

    fun alarm(c: Context, title: String, text: String): Notification {
        val full = PendingIntent.getActivity(c, 1,
            Intent(c, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(c, ALARM).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title).setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true).setContentIntent(full).setFullScreenIntent(full, true)
            .addAction(0, "I'm awake", AlarmReceiver.pending(c, AlarmReceiver.ACK)).build()
    }

    fun post(c: Context, id: Int, n: Notification) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        c.getSystemService(NotificationManager::class.java).notify(id, n)
    }

    fun problem(c: Context, text: String) = post(c, PROBLEM_ID,
        NotificationCompat.Builder(c, ALARM).setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("RailWake needs attention").setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open(c)).setAutoCancel(true).build())

    fun cancel(c: Context, id: Int) = c.getSystemService(NotificationManager::class.java).cancel(id)
}
