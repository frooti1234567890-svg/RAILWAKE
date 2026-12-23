package com.railwake.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Build
import com.railwake.core.Stage

/** Plays on the alarm stream. Device volume, DND and vendor limits still apply. */
object AlarmRinger {
    private var player: MediaPlayer? = null

    @Synchronized
    fun start(c: Context, stage: Stage) {
        stop(c)
        val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(audio)
                setDataSource(c.applicationContext, uri)
                setWakeMode(c.applicationContext, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                isLooping = true
                val v = when (stage) { Stage.GENTLE -> 0.25f; Stage.WAKE -> 0.7f; else -> 1f }
                setVolume(v, v)
                prepare(); start()
            }
        }.getOrNull()
        val pattern = when (stage) {
            Stage.GENTLE -> longArrayOf(0, 300, 2000)
            Stage.WAKE -> longArrayOf(0, 700, 700)
            else -> longArrayOf(0, 1000, 250)
        }
        val effect = VibrationEffect.createWaveform(pattern, 0)
        val vib = c.getSystemService(Vibrator::class.java)
        if (Build.VERSION.SDK_INT >= 33) vib.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        else @Suppress("DEPRECATION") vib.vibrate(effect, audio)
    }

    @Synchronized
    fun stop(c: Context) {
        player?.run { runCatching { stop() }; release() }
        player = null
        c.getSystemService(Vibrator::class.java).cancel()
    }
}
