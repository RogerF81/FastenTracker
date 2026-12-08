package de.fasten.tracker.v4.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.fasten.tracker.v4.data.StateStore

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val type = intent.getStringExtra("type") ?: Reminders.TYPE_REMINDER
        val title = intent.getStringExtra("title") ?: return
        val body = intent.getStringExtra("body") ?: ""
        val id = (System.currentTimeMillis() % Int.MAX_VALUE).toInt()
        if (type == Reminders.TYPE_COUNTDOWN) {
            Reminders.showCountdown(ctx, title, intent.getLongExtra("target", 0L))
            return
        }
        if (type != Reminders.TYPE_BACKUP) {
            Reminders.show(ctx, id, title, body, type)
            return
        }
        // Backup: mit gewähltem Ordner still im Hintergrund schreiben, sonst (oder bei Fehler) wie bisher erinnern
        val pending = goAsync()
        Thread {
            try {
                val s = StateStore(ctx).load()
                val written = s != null && AutoBackup.write(ctx, s)
                if (!written) Reminders.show(ctx, id, title, body, type)
                s?.let { Reminders.scheduleBackup(ctx, it) }
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** Nach Neustart / App-Update / Zeitzonenwechsel sind alle Alarme weg → neu planen. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = StateStore(ctx).load() ?: return
        Reminders.createChannel(ctx)
        Reminders.rescheduleAll(ctx, s)
    }
}
