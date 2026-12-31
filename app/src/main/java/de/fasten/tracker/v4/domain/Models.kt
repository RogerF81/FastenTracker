package de.fasten.tracker.v4.domain

import java.time.Instant
import java.time.LocalDate

enum class EntryType { FAST, JOKER, VACATION }

data class FastEntry(
    val id: String,
    val start: Instant,
    val end: Instant,
    val durationMs: Long,
    val targetReached: Boolean,
    val type: EntryType,
    val usedGrace: Boolean = false,
)

/** Verdiente Joker. windowDays = null → kein Verfall (eingefroren beim Verdienen). */
data class JokerBatch(
    val id: String,
    val amount: Int,
    val earnedDate: LocalDate,
    val windowDays: Int?,
    val reason: String,
)

data class VacationUse(val start: Instant, val days: Int)

data class JokerLogEntry(val id: String, val date: Instant, val delta: Int, val reason: String)

/**
 * Gesamter App-Zustand. Feldnamen und Semantik entsprechen dem bisherigen
 * React-Native-Speicherformat (fastingState_apk_v1), damit Backups in beide Richtungen funktionieren.
 */
data class AppState(
    val isFasting: Boolean = false,
    val startTime: Instant? = null,
    val isEating: Boolean = false,
    val eatingStartTime: Instant? = null,
    val history: List<FastEntry> = emptyList(),
    val targetHours: Int = 16,
    /** Optional: eigenes Ziel je Wochentag (Mo–So). Maßgeblich ist der Tag, an dem das Fasten beginnt. */
    val weekdayGoalsEnabled: Boolean = false,
    val weekdayTargets: List<Int> = List(7) { 16 },

    val streak: Int = 0,
    val longestStreak: Int = 0,
    val longestFastMs: Long = 0,
    val pendingComeback: Boolean = false,
    val lastSuccessDate: LocalDate? = null,
    /** Zuletzt gerissene Serie: Länge, letzter Erfolgstag und weeksClean. Damit lässt sich ein nachgetragener Tag noch anrechnen. */
    val brokenStreak: Int = 0,
    val brokenDate: LocalDate? = null,
    val brokenWeeksClean: Int = 0,
    /** Gefastete Tage im aktuellen Lauf (Urlaub zählt nicht). Steuert Basis- und Durchhalte-Joker. */
    val weeksClean: Int = 0,

    val jokerBatches: List<JokerBatch> = emptyList(),
    val importedJokers: Int = 0,
    val importedJokersDate: Instant? = null,
    val importedJokersSpent: Int = 0,

    val vacationMode: Boolean = false,
    val vacationStart: Instant? = null,
    val vacationEnd: Instant? = null,
    val vacationsUsed: List<VacationUse> = emptyList(),

    /** Festes Fenster als Minuten des Tages. */
    val windowStartMin: Int = 20 * 60,
    val windowEndMin: Int = 12 * 60,
    val useFixedWindow: Boolean = true,
    val notifyPre60: Boolean = true,
    val notifyPre30: Boolean = true,
    val notifyExact: Boolean = true,

    val backupReminderEnabled: Boolean = false,
    val backupDay: Int = 0, // 0 = Sonntag (wie JS getDay)
    val backupHour: Int = 19,
    val backupMinute: Int = 0,

    val migrationDone: Boolean = false,
    val lastGraceDate: Instant? = null,
    val pendingJokerDate: LocalDate? = null,
    val lastBonusWeek: LocalDate? = null,
    /** null = noch nicht initialisiert, "" = noch kein Lauf belohnt, sonst YYYY-MM-DD */
    val cleanRunMarker: String? = null,
    val lastAnniversaryYear: Int? = null,
    val jokerLog: List<JokerLogEntry> = emptyList(),
    val fastingOriginDate: LocalDate? = null,
    val hcSyncEnabled: Boolean = false,
    /** Stille Countdown-Benachrichtigung in der letzten Stunde vor Ziel bzw. Ende der Essenszeit */
    val countdownEnabled: Boolean = true,
    val onboardingDone: Boolean = false,
)

/** Rückmeldungen der Engine an die Oberfläche (Dialoge/Toasts). */
sealed interface EngineEvent {
    data class GraceUsed(val durationMs: Long) : EngineEvent
    data class NearMissOfferJoker(val durationMs: Long, val end: Instant) : EngineEvent
    data class NearMissNoJoker(val durationMs: Long) : EngineEvent
    data class GoalMissedOfferJoker(val durationMs: Long, val end: Instant, val target: Int) : EngineEvent
    /** Ziel verfehlt, aber der Tag zählt schon: keine Folgen für Serie, Gnadenfrist und Joker. */
    data class ExtraFastMissed(val durationMs: Long) : EngineEvent
    data class GoalMissed(val durationMs: Long, val target: Int) : EngineEvent
    data class StreakEnded(val durationMs: Long, val target: Int) : EngineEvent
    data class JokerEarnedBase(val weeks: Int) : EngineEvent
    data class JokerPersistence(val days: Int) : EngineEvent
    data class Anniversary(val years: Int) : EngineEvent
    data class Bonus(val reasons: List<BonusReason>) : EngineEvent
    data class JokersExpired(val count: Int, val total: Int) : EngineEvent
    data class JokerUsed(val streak: Int) : EngineEvent
    data object VacationEnded : EngineEvent
    data class FastClosedByVacation(val counted: Boolean) : EngineEvent
}

sealed interface BonusReason {
    data class Record(val durationMs: Long) : BonusReason
    data object Overtime : BonusReason
    data class CleanRun(val count: Int) : BonusReason
}

data class EngineResult(val state: AppState, val events: List<EngineEvent> = emptyList())

enum class JokerCheck { NO_JOKERS, LIMIT_REACHED, ASK_TOMORROW, ASK_TODAY }

/** Erlaubter Bereich für Wochentagsziele (Untergrenze 12 h, damit „Ziel je Wochentag“ kein Schlupfloch für Joker wird). */
const val WEEKDAY_TARGET_MIN = 12
const val WEEKDAY_TARGET_MAX = 23

/** Fastenziel für ein Fasten, das an diesem Wochentag beginnt. Ohne Wochentagsziele gilt [AppState.targetHours]. */
fun AppState.targetOn(day: java.time.DayOfWeek): Int =
    if (weekdayGoalsEnabled && weekdayTargets.size == 7) weekdayTargets[day.value - 1].coerceIn(WEEKDAY_TARGET_MIN, WEEKDAY_TARGET_MAX) else targetHours

/** Ziel eines Fastens, das zu diesem Zeitpunkt beginnt (Wochentag des Starts). */
fun AppState.targetForStart(start: java.time.Instant, zone: java.time.ZoneId): Int = targetOn(start.atZone(zone).dayOfWeek)

/**
 * Das gerade maßgebliche Ziel: beim Fasten das des Starttags, beim Essen das des Fastens,
 * das am selben Tag beginnen wird, sonst das des heutigen Tags.
 */
fun AppState.currentTarget(now: java.time.Instant, zone: java.time.ZoneId): Int =
    targetForStart((if (isFasting) startTime else if (isEating) eatingStartTime else null) ?: now, zone)
