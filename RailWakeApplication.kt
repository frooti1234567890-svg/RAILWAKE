package com.railwake

import android.app.Application
import com.railwake.alarm.Notifications
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class RailWakeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
    }
}
