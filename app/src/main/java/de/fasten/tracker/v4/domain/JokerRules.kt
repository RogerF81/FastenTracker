package de.fasten.tracker.v4.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

/** Reine Joker-Regeln, 1:1 aus der React-Native-Version übernommen. */
object JokerRules {

    const val WEEKLY_JOKER_LIMIT = 3

    /** Import-Restbestand zum Zeitpunkt [at]: Kosinus-Zerfall über 365 Tage auf den noch nicht ausgegebenen Teil. */
    fun importRemaining(orig: Int, importDate: Instant?, spent: Int, at: Instant): Int {
        if (orig <= 0 || importDate == null) return 0
        val days = Duration.between(importDate, at).toMillis() / 86_400_000.0
        val remainingBeforeDecay = max(0, orig - spent)
        if (days < 0) return remainingBeforeDecay
        if (days >= 365) return 0
        val factor = 0.5 * (1 + cos(PI * days / 365))
        return max(0, (remainingBeforeDecay * factor).roundToInt())
    }

    /** Verfallsfenster in Tagen abhängig vom Streak; null = kein Verfall. */
    fun windowForStreak(streak: Int): Int? = when {
        streak < 60 -> null
        streak < 120 -> 30
        streak < 184 -> 90
        streak < 365 -> 180
        else -> 274
    }

    /** Variante B: effektives Fenster = max(eingefrorenes Fenster, Fenster aus aktuellem Streak); null = unendlich. */
    fun effectiveWindow(batch: JokerBatch, streak: Int): Int? {
        val fromCurrent = windowForStreak(streak)
        if (batch.windowDays == null || fromCurrent == null) return null
        return max(batch.windowDays, fromCurrent)
    }

    fun isActive(batch: JokerBatch, now: Instant, streak: Int, zone: ZoneId): Boolean {
        if (batch.amount <= 0) return false
        val win = effectiveWindow(batch, streak) ?: return true
        val earned = batch.earnedDate.atStartOfDay(zone).toInstant()
        val ageDays = Duration.between(earned, now).toMillis() / 86_400_000.0
        return ageDays < win
    }

    fun earnedActive(batches: List<JokerBatch>, now: Instant, streak: Int, zone: ZoneId): Int =
        batches.filter { isActive(it, now, streak, zone) }.sumOf { it.amount }

    fun total(s: AppState, now: Instant, zone: ZoneId, streak: Int = s.streak): Int =
        earnedActive(s.jokerBatches, now, streak, zone) +
            importRemaining(s.importedJokers, s.importedJokersDate, s.importedJokersSpent, now)

    enum class From { IMPORT, EARNED, NONE }
    data class Deduction(val batches: List<JokerBatch>, val importSpent: Int, val from: From)

    /** Zuerst den zerfallenden Import-Pool belasten, danach den ältesten aktiven verdienten Batch. */
    fun deductOne(s: AppState, now: Instant, zone: ZoneId): Deduction {
        if (importRemaining(s.importedJokers, s.importedJokersDate, s.importedJokersSpent, now) > 0) {
            return Deduction(s.jokerBatches, s.importedJokersSpent + 1, From.IMPORT)
        }
        val target = s.jokerBatches
            .filter { isActive(it, now, s.streak, zone) }
            .minByOrNull { it.earnedDate }
            ?: return Deduction(s.jokerBatches, s.importedJokersSpent, From.NONE)
        val newBatches = s.jokerBatches
            .map { if (it.id == target.id) it.copy(amount = it.amount - 1) else it }
            .filter { it.amount > 0 }
        return Deduction(newBatches, s.importedJokersSpent, From.EARNED)
    }

    fun expire(batches: List<JokerBatch>, now: Instant, streak: Int, zone: ZoneId): List<JokerBatch> =
        batches.filter { isActive(it, now, streak, zone) }

    /** Reste-Datum, an dem der Import vollständig verfallen ist. */
    fun importExpiry(importDate: Instant?): Instant? = importDate?.plus(Duration.ofDays(365))

    fun earnedDateOf(instant: Instant, zone: ZoneId): LocalDate = instant.atZone(zone).toLocalDate()
}
