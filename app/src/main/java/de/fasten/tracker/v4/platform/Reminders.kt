package de.fasten.tracker.v4.platform

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import de.fasten.tracker.v4.MainActivity
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.FastingEngine
import de.fasten.tracker.v4.domain.targetForStart
import de.fasten.tracker.v4.ui.tr
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters

/**
 * Alle Erinnerungen laufen über AlarmManager + [ReminderReceiver].
 * Bei jeder relevanten Zustandsänderung werden alle Alarme verworfen und neu geplant
 * (wie updateNotifications() in der RN-Version). Die Backup-Erinnerung plant sich selbst weiter.
 */
object Reminders {
    const val CHANNEL = "reminders"
    const val CHANNEL_COUNTDOWN = "countdown"
    const val TYPE_COUNTDOWN = "countdown"
    private const val COUNTDOWN_ID = 4711
    const val TYPE_REMINDER = "reminder"
    const val TYPE_REPORT = "weekly_report"
    const val TYPE_BACKUP = "backup"
    const val EXTRA_OPEN = "open"

    private const val PREFS = "alarms"
    private const val KEY_CODES = "codes"
    private const val BACKUP_CODE = 9000

    fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.notifChannelName), NotificationManager.IMPORTANCE_HIGH)
        )
        // Countdown: still, ohne Ton – die eigentlichen Erinnerungen kommen über den Kanal oben
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_COUNTDOWN, ctx.getString(R.string.countdownChannel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    fun canPostNotifications(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun canScheduleExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private data class Plan(val at: Instant, val title: String, val body: String, val type: String, val target: Long = 0L)

    /** Alles außer der Backup-Erinnerung neu planen. */
    @Synchronized
    fun rescheduleAll(ctx: Context, s: AppState, engine: FastingEngine = FastingEngine()) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.getStringSet(KEY_CODES, emptySet())!!.forEach { code ->
            pending(ctx, code.toInt(), null, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        }

        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val plans = mutableListOf<Plan>()
        fun oneOff(at: Instant, title: String, body: String) {
            if (at.isAfter(now) && !engine.isInVacationWindow(s, at)) plans += Plan(at, title, body, TYPE_REMINDER)
        }

        // Urlaubsende
        s.vacationEnd?.takeIf { s.vacationMode && it.isAfter(now) }?.let {
            plans += Plan(it, ctx.getString(R.string.notifVacationEndTitle), ctx.getString(R.string.notifVacationEndBody), TYPE_REMINDER)
        }

        // Wochenbericht: montags 10:00, nächste 4 Wochen; übersprungen, wenn die ganze Vorwoche Urlaub war
        var monday = LocalDate.now(zone).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atTime(10, 0).atZone(zone)
        if (!monday.toInstant().isAfter(now)) monday = monday.plusWeeks(1)
        for (i in 0 until 4) {
            val trigger = monday.plusWeeks(i.toLong())
            val reportedStart = trigger.minusWeeks(1).withHour(12)
            val allVacation = (0 until 7).all { d -> engine.isInVacationWindow(s, reportedStart.plusDays(d.toLong()).toInstant()) }
            if (allVacation) continue
            plans += Plan(
                trigger.toInstant(), ctx.getString(R.string.reportNotifTitle),
                ctx.tr(R.string.reportNotifBody, "week" to reportedStart.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)), TYPE_REPORT,
            )
        }

        // Festes Fenster: 14 Tage im Voraus
        if (s.useFixedWindow) {
            fun batch(minOfDay: Int, offsetMin: Int, title: String, body: String) {
                val today = LocalDate.now(zone)
                for (i in 0 until 14) {
                    val at = today.plusDays(i.toLong()).atTime(LocalTime.of(minOfDay / 60, minOfDay % 60)).atZone(zone).toInstant()
                        .minus(Duration.ofMinutes(offsetMin.toLong()))
                    oneOff(at, title, body)
                }
            }
            if (s.notifyPre60) {
                batch(s.windowStartMin, 60, ctx.getString(R.string.notifEatEndSoonTitle), ctx.getString(R.string.notifEatEnd60))
                batch(s.windowEndMin, 60, ctx.getString(R.string.notifFastEndSoonTitle), ctx.getString(R.string.notifFastEnd60))
            }
            if (s.notifyPre30) {
                batch(s.windowStartMin, 30, ctx.getString(R.string.notifEatEndSoonTitle), ctx.getString(R.string.notifEatEnd30))
                batch(s.windowEndMin, 30, ctx.getString(R.string.notifFastEndSoonTitle), ctx.getString(R.string.notifFastEnd30))
            }
            if (s.notifyExact) {
                batch(s.windowStartMin, 0, ctx.getString(R.string.notifFastStartTitle), ctx.getString(R.string.notifFastStartBody))
                batch(s.windowEndMin, 0, ctx.getString(R.string.notifEatStartTitle), ctx.getString(R.string.notifEatStartBody))
            }
        }

        // Laufendes Fasten
        val st = s.startTime
        val fastTarget = st?.let { s.targetForStart(it, zone) } ?: s.targetHours
        val es = s.eatingStartTime
        val eatHours = 24 - (es?.let { s.targetForStart(it, zone) } ?: s.targetHours)
        if (s.isFasting && st != null) {
            val end = st.plus(Duration.ofHours(fastTarget.toLong()))
            val h = "hours" to fastTarget
            if (s.notifyPre60) oneOff(end.minus(Duration.ofMinutes(60)), ctx.getString(R.string.notifSprintTitle), ctx.tr(R.string.notifSprint60, h))
            if (s.notifyPre30) oneOff(end.minus(Duration.ofMinutes(30)), ctx.getString(R.string.notifSprintTitle), ctx.tr(R.string.notifSprint30, h))
            if (s.notifyExact) oneOff(end, ctx.getString(R.string.notifGoalTitle), ctx.tr(R.string.notifGoalBody, h))
        }

        // Laufende Essenszeit
        if (s.isEating && es != null) {
            val end = es.plus(Duration.ofHours(eatHours.toLong()))
            if (s.notifyPre60) oneOff(end.minus(Duration.ofMinutes(60)), ctx.getString(R.string.notifEatEndSoonTitle), ctx.getString(R.string.notifEatEnd60))
            if (s.notifyPre30) oneOff(end.minus(Duration.ofMinutes(30)), ctx.getString(R.string.notifEatEndSoonTitle), ctx.getString(R.string.notifEatEnd30))
            if (s.notifyExact) oneOff(end, ctx.getString(R.string.notifFastTimeTitle), ctx.tr(R.string.notifFastTimeBody, "hours" to eatHours))
        }

        // Countdown in der letzten Stunde: Alarm 60 Min vorher – oder sofort, wenn wir schon in der letzten Stunde sind
        NotificationManagerCompat.from(ctx).cancel(COUNTDOWN_ID)
        if (s.countdownEnabled) {
            val targets = buildList {
                if (s.isFasting && st != null) add(st.plus(Duration.ofHours(fastTarget.toLong())) to ctx.getString(R.string.countdownFastTitle))
                if (s.isEating && es != null) add(es.plus(Duration.ofHours(eatHours.toLong())) to ctx.getString(R.string.countdownEatTitle))
            }
            for ((target, title) in targets) {
                val start = target.minus(Duration.ofMinutes(60))
                when {
                    !target.isAfter(now) || engine.isInVacationWindow(s, target) -> Unit
                    !start.isAfter(now) -> showCountdown(ctx, title, target.toEpochMilli())
                    else -> plans += Plan(start, title, "", TYPE_COUNTDOWN, target.toEpochMilli())
                }
            }
        }

        val codes = mutableSetOf<String>()
        plans.sortedBy { it.at }.take(400).forEachIndexed { i, p ->
            val code = 100 + i
            set(ctx, am, code, p)
            codes += code.toString()
        }
        prefs.edit().putStringSet(KEY_CODES, codes).apply()
        scheduleBackup(ctx, s)
    }

    /** Wöchentliche Backup-Erinnerung (nächster Termin). backupDay folgt JS getDay(): 0 = Sonntag. */
    fun scheduleBackup(ctx: Context, s: AppState) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        pending(ctx, BACKUP_CODE, null, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
        if (!s.backupReminderEnabled) return
        val zone = ZoneId.systemDefault()
        val dow = if (s.backupDay == 0) DayOfWeek.SUNDAY else DayOfWeek.of(s.backupDay)
        var next = LocalDate.now(zone).with(TemporalAdjusters.nextOrSame(dow)).atTime(s.backupHour, s.backupMinute).atZone(zone)
        if (!next.toInstant().isAfter(Instant.now())) next = next.plusWeeks(1)
        set(ctx, am, BACKUP_CODE, Plan(next.toInstant(), ctx.getString(R.string.backupNotifTitle), ctx.getString(R.string.backupNotifBody), TYPE_BACKUP))
    }

    private fun set(ctx: Context, am: AlarmManager, code: Int, p: Plan) {
        val pi = pending(ctx, code, p, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        val t = p.at.toEpochMilli()
        try {
            if (canScheduleExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
        }
    }

    private fun pending(ctx: Context, code: Int, p: Plan?, flag: Int): PendingIntent? {
        val i = Intent(ctx, ReminderReceiver::class.java).setAction("de.fasten.tracker.v4.REMINDER.$code")
        if (p != null) i.putExtra("title", p.title).putExtra("body", p.body).putExtra("type", p.type).putExtra("target", p.target)
        return PendingIntent.getBroadcast(ctx, code, i, flag or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Stille Benachrichtigung mit herunterzählender Uhr; verschwindet zum Zielzeitpunkt von selbst. */
    fun showCountdown(ctx: Context, title: String, targetMs: Long) {
        val remaining = targetMs - System.currentTimeMillis()
        if (remaining <= 0 || !canPostNotifications(ctx)) return
        val open = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(ctx, COUNTDOWN_ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val time = java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(targetMs).atZone(ZoneId.systemDefault()))
        val n = NotificationCompat.Builder(ctx, CHANNEL_COUNTDOWN)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFF6D00.toInt())
            .setContentTitle(title)
            .setContentText(ctx.tr(R.string.countdownBody, "time" to time))
            .setWhen(targetMs)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setTimeoutAfter(remaining)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(COUNTDOWN_ID, n)
        } catch (_: SecurityException) { }
    }

    fun show(ctx: Context, id: Int, title: String, body: String, type: String) {
        if (!canPostNotifications(ctx)) return
        val open = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN, type)
        val pi = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFFF6D00.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) { }
    }
}
