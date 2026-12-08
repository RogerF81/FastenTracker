package de.fasten.tracker.v4.ui

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

object Fmt {
    val zone: ZoneId get() = ZoneId.systemDefault()
    private val time = DateTimeFormatter.ofPattern("HH:mm")
    private fun dateFmt() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.getDefault())
    private fun shortDateFmt() = DateTimeFormatter.ofPattern(if (Locale.getDefault().language == "de") "dd.MM." else "MM/dd")

    /** 16:05:09 */
    fun hms(ms: Long): String {
        val t = abs(ms) / 1000
        return "%02d:%02d:%02d".format(t / 3600, (t % 3600) / 60, t % 60)
    }

    /** 16h 05m */
    fun hm(ms: Long): String {
        val m = abs(ms) / 60_000
        return "${m / 60}h ${"%02d".format(m % 60)}m"
    }

    fun time(i: Instant): String = time.format(i.atZone(zone))
    fun minutes(min: Int): String = "%02d:%02d".format(((min % 1440) + 1440) % 1440 / 60, ((min % 1440) + 1440) % 1440 % 60)
    fun date(i: Instant): String = dateFmt().format(i.atZone(zone))
    fun date(d: LocalDate): String = dateFmt().format(d)
    fun shortDate(d: LocalDate): String = shortDateFmt().format(d)
    fun dateTime(i: Instant): String = "${date(i)} ${time(i)}"
    /** „Mo., 07.12.“ */
    fun shortDay(i: Instant): String = DateTimeFormatter
        .ofPattern(if (Locale.getDefault().language == "de") "EE, dd.MM." else "EEE, MM/dd", Locale.getDefault())
        .format(i.atZone(zone))
    /** „Mo., 07.12. 18:34“ – ohne Jahr, für laufende Timer */
    fun shortDateTime(i: Instant): String = DateTimeFormatter
        .ofPattern(if (Locale.getDefault().language == "de") "EE, dd.MM. HH:mm" else "EEE, MM/dd HH:mm", Locale.getDefault())
        .format(i.atZone(zone))
    fun hours1(h: Double): String = String.format(Locale.getDefault(), "%.1f", h)
}
