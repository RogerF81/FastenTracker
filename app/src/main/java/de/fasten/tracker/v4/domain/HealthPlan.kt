package de.fasten.tracker.v4.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Welche Einträge FastenTracker nach Health Connect schreibt – abgestimmt mit OmniHealth (Stand 2.12.2026).
 *
 * ACHTUNG: OmniHealth erkennt die Einträge ausschließlich an `name`. Namen oder Präfixe hier nicht ändern,
 * ohne die Erkennung in OmniHealth nachzuziehen.
 *
 * | Eintrag     | name        | Zeitpunkt (= endTime)            | clientRecordId               |
 * |-------------|-------------|----------------------------------|------------------------------|
 * | Fastenbeginn| Fastenstart | Beginn des Fastens               | fasten_meal_d_<YYYY-MM-DD>   |
 * | Fastenende  | Fastenende  | Ende des Fastens (erste Mahlzeit)| fasten_end_d_<YYYY-MM-DD>    |
 * | Joker       | Joker       | 12:00 Uhr des Joker-Tages        | fasten_joker_d_<YYYY-MM-DD>  |
 *
 * Datentyp Nutrition, startTime = endTime − 1 Minute (OmniHealth liest endTime).
 * Ein Eintrag pro Typ und Kalendertag: jeweils der späteste Wert, Upsert über die clientRecordId.
 * Urlaubstage werden bewusst nicht geschrieben. Abgeglichen werden nur die letzten [WINDOW_DAYS] Tage.
 */
object HealthPlan {
    const val PREFIX_START = "fasten_meal_d_"
    const val PREFIX_END = "fasten_end_d_"
    const val PREFIX_JOKER = "fasten_joker_d_"
    const val NAME_START = "Fastenstart"
    const val NAME_END = "Fastenende"
    const val NAME_JOKER = "Joker"
    const val WINDOW_DAYS = 35L

    data class Item(val endMs: Long, val name: String)

    /** Kalendertag aus einer clientRecordId, z. B. fasten_end_d_2026-12-07 → 2026-12-07. */
    fun dayOf(id: String): LocalDate? = runCatching { LocalDate.parse(id.substringAfterLast('_')) }.getOrNull()

    fun build(s: AppState, now: Instant, zone: ZoneId): Map<String, Item> {
        val cutoff = now.minusSeconds(WINDOW_DAYS * 86_400).toEpochMilli()
        val nowMs = now.toEpochMilli()
        val out = mutableMapOf<String, Item>()
        fun put(prefix: String, name: String, t: Instant) {
            val ms = t.toEpochMilli() / 60_000 * 60_000 // auf Minuten
            if (ms < cutoff || ms > nowMs) return
            val id = prefix + Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
            if ((out[id]?.endMs ?: Long.MIN_VALUE) < ms) out[id] = Item(ms, name)
        }
        for (e in s.history) when (e.type) {
            EntryType.FAST -> {
                put(PREFIX_START, NAME_START, e.start)
                put(PREFIX_END, NAME_END, e.end)
            }
            EntryType.JOKER -> {
                val day = e.end.atZone(zone).toLocalDate()
                put(PREFIX_JOKER, NAME_JOKER, day.atTime(LocalTime.NOON).atZone(zone).toInstant())
            }
            EntryType.VACATION -> Unit // bewusst nicht
        }
        // Laufendes Fasten: Beginn ist schon bekannt, Ende noch nicht
        val st = s.startTime
        if (s.isFasting && st != null) put(PREFIX_START, NAME_START, st)
        return out
    }
}