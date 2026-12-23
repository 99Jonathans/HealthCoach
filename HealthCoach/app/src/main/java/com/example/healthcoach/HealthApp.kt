package com.example.healthcoach

import android.app.Application
import com.example.healthcoach.data.Tokens
import com.example.healthcoach.data.WatchFolder
import com.example.healthcoach.notify.ProactiveNotify
import com.example.healthcoach.notify.Reminders
import com.example.healthcoach.sync.SyncManager
import com.example.healthcoach.widget.HealthWidget

class HealthApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SyncManager.schedule(this)   // hourly Health Connect sync
        HealthWidget.schedule(this)  // hourly widget refresh
        Reminders.reschedule(this)   // re-arm exact reminder alarms (BootReceiver restores them after reboot)
        ProactiveNotify.schedule(this) // hourly local co-pilot suggestions (when autopilot is on)
        if (!Tokens(this).str("watch_folder").isNullOrBlank()) WatchFolder.schedule(this)
    }
}
