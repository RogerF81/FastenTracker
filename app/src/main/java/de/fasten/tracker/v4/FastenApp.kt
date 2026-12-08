package de.fasten.tracker.v4

import android.app.Application
import de.fasten.tracker.v4.platform.Reminders

class FastenApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Reminders.createChannel(this)
    }
}
