package de.fasten.tracker.v4.domain

import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/**
 * Komplette Fachlogik von FastenTracker als reine Funktionen auf [AppState].
 * Portiert aus der React-Native-Version (index.tsx, Stand 3.1.0); Kommentare verweisen auf die Original-Regeln.
 */
class FastingEngine(private val clock: Clock = Clock.systemDefaultZone()) {

    private val zone: ZoneId get() = clock.zone
    fun now(): Instant = clock.instant()
    fun today(): LocalDate = LocalDate.now(clock)
    fun dateOf(i: Instant): LocalDate = i.atZone(zone).toLocalDate()
    fun startOfWeek(d: LocalDate = today()): LocalDate = d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    private fun startOfWeekInstant(): Instant = startOfWeek().atStartOfDay(zone).toInstant()

    fun totalJokers(s: AppState): Int = JokerRules.total(s, now(), zone)

    // ---------------------------------------------------------------- Ziel / Gnadenfrist

    data class Classification(val reached: Boolean, val nearMiss: Boolean)

    /** Bis 10 Min. unter Ziel = erreicht; bis 60 Min. unter Ziel = Gnadenfrist möglich. */
    fun classify(durationMs: Long, targetHours: Int): Classification {
        val shortMin = targetHours * 60.0 - durationMs / 60_000.0
        val reached = shortMin <= FULL_TOLERANCE_MIN
        return Classification(reached, !reached && shortMin <= GRACE_WINDOW_MIN)
    }

    fun jokersUsedThisWeek(s: AppState): Int {
        val sow = startOfWeekInstant()
        return s.history.count { it.type == EntryType.JOKER && !it.end.isBefore(sow) } + (if (s.pendingJokerDate != null) 1 else 0)
    }

    fun graceUsedThisWeek(s: AppState): Boolean = s.lastGraceDate?.let { !it.isBefore(startOfWeekInstant()) } ?: false

    // ---------------------------------------------------------------- Timer

    fun startFast(s: AppState): AppState =
        s.copy(isEating = false, eatingStartTime = null, isFasting = true, startTime = now())

    fun endFast(s: AppState, end: Instant = now(), skipJokerPrompt: Boolean = false): EngineResult {
        val start = s.startTime ?: return EngineResult(s)
        val base = s.copy(isFasting = false, startTime = null)
        val r = addEntry(base, start, end, existingId = null, skipJokerPrompt = skipJokerPrompt)
        // Essenszeit startet mit dem Fastenende
        return r.copy(state = r.state.copy(isEating = true, eatingStartTime = end))
    }

    /** Ziel für ein Fasten mit diesem Beginn (Wochentagsziel des Starttags, sonst das allgemeine Ziel). */
    fun targetFor(s: AppState, start: Instant): Int = s.targetForStart(start, zone)

    fun endEating(s: AppState): AppState = s.copy(isEating = false, eatingStartTime = null)

    fun setStartTime(s: AppState, start: Instant): AppState = s.copy(startTime = start)

    /** Vorab-Prüfung beim Beenden: ist das Ergebnis ein Erfolg (inkl. noch verfügbarer Gnadenfrist)? */
    fun wouldSucceed(s: AppState, end: Instant = now()): Boolean {
        val start = s.startTime ?: return false
        val c = classify(Duration.between(start, end).toMillis(), targetFor(s, start))
        return c.reached || (c.nearMiss && !graceUsedThisWeek(s))
    }

    fun canOfferJoker(s: AppState): Boolean = totalJokers(s) > 0 && jokersUsedThisWeek(s) < JokerRules.WEEKLY_JOKER_LIMIT

    // ---------------------------------------------------------------- Einträge

    enum class EntryProblem { ORDER, FUTURE, OVERLAP, LONG }

    /** Prüft einen von Hand erfassten Eintrag. [EntryProblem.LONG] ist nur eine Rückfrage, alles andere ein Fehler. */
    fun checkEntry(s: AppState, id: String?, start: Instant, end: Instant): EntryProblem? {
        fun overlaps(from: Instant, to: Instant) = start.plusSeconds(60).isBefore(to) && end.minusSeconds(60).isAfter(from) // Sekunden aus der Minutenauswahl zählen nicht
        val running = s.startTime.takeIf { s.isFasting && id == null } // beim Bearbeiten zieht syncRunningTimers den Beginn nach
        return when {
            !end.isAfter(start) -> EntryProblem.ORDER
            end.isAfter(now().plusSeconds(60)) -> EntryProblem.FUTURE
            s.history.any { it.type == EntryType.FAST && it.id != id && overlaps(it.start, it.end) } -> EntryProblem.OVERLAP
            running != null && end.minusSeconds(60).isAfter(running) -> EntryProblem.OVERLAP
            Duration.between(start, end).toHours() >= LONG_FAST_HOURS -> EntryProblem.LONG
            else -> null
        }
    }

    /** War der geänderte oder gelöschte Eintrag der Rekord, gilt wieder der längste verbliebene. */
    private fun refreshRecord(s: AppState, old: FastEntry?): AppState =
        if (old?.type != EntryType.FAST || old.durationMs != s.longestFastMs) s
        else s.copy(longestFastMs = s.history.filter { it.type == EntryType.FAST && (it.targetReached || it.usedGrace) }.maxOfOrNull { it.durationMs } ?: 0)

    fun addEntry(s0: AppState, start: Instant, end: Instant, existingId: String?, skipJokerPrompt: Boolean = false): EngineResult {
        val durationMs = Duration.between(start, end).toMillis()
        val target = targetFor(s0, start)
        val c = classify(durationMs, target)
        val existing = existingId?.let { id -> s0.history.firstOrNull { it.id == id } }
        val keepGrace = existing?.usedGrace == true && c.nearMiss
        var entry = FastEntry(existingId ?: newId(), start, end, durationMs, c.reached, EntryType.FAST, keepGrace)
        val events = mutableListOf<EngineEvent>()

        if (existingId != null) {
            val newHistory = sortDesc(s0.history.map { if (it.id == existingId) entry else it })
            val edited = refreshRecord(releaseGrace(s0.copy(history = newHistory), existing), existing)
            var s = restoreBrokenStreak(edited, dateOf(end), events) ?: recomputeStreak(edited, s0.history)
            if (durationMs > s.longestFastMs) s = s.copy(longestFastMs = durationMs)
            s = syncRunningTimers(s, entry)
            return applyCleanRun(s, events)
        }

        var successful = c.reached
        var lastGrace = s0.lastGraceDate
        if (!successful && isDayCounted(s0, dateOf(end))) {
            events += EngineEvent.ExtraFastMissed(durationMs)
        } else if (c.nearMiss) {
            if (!graceUsedThisWeek(s0)) {
                successful = true
                lastGrace = now()
                entry = entry.copy(usedGrace = true)
                events += EngineEvent.GraceUsed(durationMs)
            } else if (canOfferJoker(s0)) {
                events += EngineEvent.NearMissOfferJoker(durationMs, end)
            } else {
                events += EngineEvent.NearMissNoJoker(durationMs)
            }
        } else if (!successful) {
            events += when {
                skipJokerPrompt -> EngineEvent.StreakEnded(durationMs, target)
                canOfferJoker(s0) -> EngineEvent.GoalMissedOfferJoker(durationMs, end, target)
                else -> EngineEvent.GoalMissed(durationMs, target)
            }
        }

        val newHistory = sortDesc(listOf(entry) + s0.history)
        var s = s0.copy(history = newHistory, lastGraceDate = lastGrace)

        if (successful) {
            val extra = mutableListOf<JokerBatch>()
            val reasons = mutableListOf<BonusReason>()
            // Persönlicher Rekord (+1, nur wenn es schon einen Rekord gab)
            if (durationMs > s.longestFastMs) {
                if (s.longestFastMs > 0) {
                    extra += JokerBatch(newId(), 1, dateOf(end), JokerRules.windowForStreak(s.streak), "record")
                    reasons += BonusReason.Record(durationMs)
                }
                s = s.copy(longestFastMs = durationMs)
            }
            // Überstunden-Woche (Kalenderwoche)
            val week = calendarWeekBonus(s, newHistory)
            extra += week.first
            if (week.first.isNotEmpty()) reasons += BonusReason.Overtime
            if (week.second != null) s = s.copy(lastBonusWeek = week.second)

            s = countDay(s, dateOf(end), s0.history, events)

            if (extra.isNotEmpty()) {
                s = appendLog(s.copy(jokerBatches = s.jokerBatches + extra), extra.map { it.amount to it.reason })
                events += EngineEvent.Bonus(reasons)
            }
            if (dateOf(end) == today() && !s.isFasting) s = s.copy(isEating = true, eatingStartTime = end)
        }
        return applyCleanRun(s, events)
    }

    fun deleteEntry(s0: AppState, id: String): EngineResult {
        val entry = s0.history.firstOrNull { it.id == id } ?: return EngineResult(s0)
        val newHistory = s0.history.filter { it.id != id }
        var s = recomputeStreak(refreshRecord(releaseGrace(s0.copy(history = newHistory), entry), entry), s0.history)
        // Laufende Essenszeit nachziehen, falls sie durch den gelöschten Eintrag definiert war
        if (s.isEating && s.eatingStartTime != null && entry.type == EntryType.FAST &&
            abs(Duration.between(entry.end, s.eatingStartTime).toMillis()) < 60_000
        ) {
            val latest = newHistory.filter { it.type == EntryType.FAST }.maxByOrNull { it.end }
            s = if (latest != null) s.copy(eatingStartTime = latest.end) else s.copy(isEating = false, eatingStartTime = null)
        }
        if (entry.type == EntryType.JOKER) {
            s = appendLog(s.copy(jokerBatches = s.jokerBatches + JokerBatch(newId(), 1, today(), null, "refund")), listOf(1 to "refund"))
        }
        return applyCleanRun(s, mutableListOf())
    }

    /** Gibt die Gnadenfrist der Woche wieder frei, wenn der Eintrag, der sie verbraucht hat, gelöscht oder so korrigiert wurde, dass er sie nicht mehr braucht. */
    private fun releaseGrace(s: AppState, old: FastEntry?): AppState {
        val grace = s.lastGraceDate ?: return s
        if (old?.usedGrace != true || s.history.any { it.id == old.id && it.usedGrace }) return s
        val week = startOfWeek(dateOf(old.end))
        if (startOfWeek(dateOf(grace)) != week) return s
        return if (s.history.any { it.usedGrace && startOfWeek(dateOf(it.end)) == week }) s else s.copy(lastGraceDate = null)
    }

    private fun syncRunningTimers(s: AppState, edited: FastEntry): AppState {
        val now = now()
        if (s.isFasting && s.startTime != null && edited.end.isAfter(s.startTime) && !edited.end.isAfter(now)) {
            return s.copy(startTime = edited.end)
        }
        if (s.isEating && s.eatingStartTime != null) {
            val latest = s.history.filter { it.type == EntryType.FAST }.maxByOrNull { it.end }
            if (latest?.id == edited.id && !edited.end.isAfter(now)) return s.copy(eatingStartTime = edited.end)
        }
        return s
    }

    // ---------------------------------------------------------------- Streak

    /** Ist dieser Tag schon durch Fasten, Joker oder Urlaub abgedeckt? */
    fun isDayCounted(s: AppState, day: LocalDate = today()): Boolean = s.lastSuccessDate == day || day in coveredDays(s.history)

    private fun coveredDays(history: List<FastEntry>): Set<LocalDate> = history
        .filter { it.type != EntryType.FAST || it.targetReached || it.usedGrace }
        .map { dateOf(it.end) }.toSet()

    /** Serie auf 0 setzen und merken, damit ein Joker oder nachgetragenes Fasten den verpassten Tag noch retten kann. */
    private fun breakStreak(s: AppState): AppState =
        if (s.streak <= 0) s
        else s.copy(streak = 0, pendingComeback = true, brokenStreak = s.streak, brokenDate = s.lastSuccessDate, brokenWeeksClean = s.weeksClean)

    /**
     * Setzt eine gerissene Serie fort, wenn mit dem Eintrag für [date] alle Tage seit dem Riss belegt sind.
     * Nur bis [RESTORE_DAYS] Tage zurück. null = keine Lücke geschlossen. [s] enthält den neuen Eintrag schon.
     */
    private fun restoreBrokenStreak(s: AppState, date: LocalDate, events: MutableList<EngineEvent>): AppState? {
        val from = s.brokenDate ?: return null
        val lsd = s.lastSuccessDate ?: return null
        val until = maxOf(lsd, date)
        if (s.brokenStreak <= 0 || !date.isAfter(from) || ChronoUnit.DAYS.between(from, until) > RESTORE_DAYS) return null
        val covered = coveredDays(s.history)
        val days = generateSequence(from.plusDays(1)) { it.plusDays(1) }.takeWhile { !it.isAfter(until) }.toList()
        if (days.any { it !in covered }) return null
        val vacationOnly = days.filter { d -> s.history.none { it.type != EntryType.VACATION && dateOf(it.end) == d } }
        var out = s.copy(
            streak = s.brokenStreak, weeksClean = s.brokenWeeksClean, lastSuccessDate = from,
            brokenStreak = 0, brokenDate = null, brokenWeeksClean = 0,
        )
        for (d in days) out = increment(out, d, d in vacationOnly, events)
        return out
    }

    /** Einen neuen Erfolgstag anrechnen. [s] enthält den Eintrag schon, [oldHistory] noch nicht. */
    private fun countDay(s: AppState, date: LocalDate, oldHistory: List<FastEntry>, events: MutableList<EngineEvent>): AppState {
        restoreBrokenStreak(s, date, events)?.let { return it }
        val lsd = s.lastSuccessDate
        if (lsd != null && date.isBefore(lsd)) {
            // Nachtrag: verlängert die Serie nur, wenn er direkt vor ihrem ersten Tag liegt. Der letzte Erfolgstag bleibt.
            val extends = s.streak > 0 && date == lsd.minusDays(s.streak.toLong()) && date !in coveredDays(oldHistory)
            return if (extends) s.copy(streak = s.streak + 1, longestStreak = max(s.longestStreak, s.streak + 1)) else s
        }
        return streakUpdate(s, date, events) ?: s
    }

    /** Liegen alle Tage zwischen zwei Erfolgen im laufenden Urlaub? Ein nur geplanter oder abgesagter Urlaub schützt nicht. */
    private fun vacationCovers(s: AppState, after: LocalDate, before: LocalDate): Boolean {
        val vs = s.vacationStart ?: return false
        if (!isVacationActive(s) || after.plusDays(1).isBefore(dateOf(vs))) return false
        return s.vacationEnd?.let { !before.minusDays(1).isAfter(dateOf(it)) } ?: true
    }

    /** Entspricht checkStreakUpdate. null = keine Änderung (Tag bereits gezählt). */
    fun streakUpdate(s: AppState, date: LocalDate, events: MutableList<EngineEvent>): AppState? {
        val lsd = s.lastSuccessDate
        if (lsd == null) {
            return if (s.streak > 0) increment(s, date, false, events)
            else s.copy(streak = 1, weeksClean = 1, lastSuccessDate = date, longestStreak = max(s.longestStreak, 1))
        }
        if (date == lsd) return null
        val diff = abs(ChronoUnit.DAYS.between(lsd, date))
        val bridged = vacationCovers(s, lsd, date)
        if (diff == 1L) return increment(s, date, false, events)
        if (bridged) return increment(s, date, true, events)
        if (date.isAfter(lsd)) {
            return breakStreak(s).copy(streak = 1, weeksClean = 1, lastSuccessDate = date)
        }
        return null
    }

    private fun increment(s: AppState, date: LocalDate, fromVacation: Boolean, events: MutableList<EngineEvent>): AppState {
        val newStreak = s.streak + 1
        val fasted = if (fromVacation) s.weeksClean else s.weeksClean + 1
        val batches = s.jokerBatches.toMutableList()
        val log = mutableListOf<Pair<Int, String>>()
        val window = JokerRules.windowForStreak(newStreak)

        if (!fromVacation && fasted > 0 && fasted % 7 == 0) {
            batches += JokerBatch(newId(), 1, date, window, "base"); log += 1 to "base"
            events += EngineEvent.JokerEarnedBase(fasted / 7)
        }
        if (!fromVacation && fasted > 0 && fasted % 90 == 0) {
            batches += JokerBatch(newId(), 2, date, window, "persistence"); log += 2 to "persistence"
            events += EngineEvent.JokerPersistence(fasted)
        }
        var lastAnniv = s.lastAnniversaryYear
        firstFastDate(s)?.let { first ->
            val anniv = anniversaryIn(first, date.year)
            if (date == anniv && date.year > first.year && lastAnniv != date.year) {
                batches += JokerBatch(newId(), 10, date, window, "anniversary"); log += 10 to "anniversary"
                lastAnniv = date.year
                events += EngineEvent.Anniversary(date.year - first.year)
            }
        }
        val out = s.copy(
            streak = newStreak, weeksClean = fasted, lastSuccessDate = date, jokerBatches = batches,
            longestStreak = max(s.longestStreak, newStreak), lastAnniversaryYear = lastAnniv,
            pendingComeback = if (newStreak >= 7) false else s.pendingComeback,
        )
        return appendLog(out, log)
    }

    fun firstFastDate(s: AppState): LocalDate? =
        s.history.filter { it.type == EntryType.FAST }.minByOrNull { it.start }?.let { dateOf(it.start) }

    /** Jahrestag im Jahr [year]; 29.02. wird in Nicht-Schaltjahren am 01.03. gefeiert. */
    fun anniversaryIn(first: LocalDate, year: Int): LocalDate =
        if (first.monthValue == 2 && first.dayOfMonth == 29 && !java.time.Year.isLeap(year.toLong())) LocalDate.of(year, 3, 1)
        else first.withYear(year)

    data class HistoryRun(val lastDay: LocalDate, val count: Int)

    /** Lauf rückwärts ab dem letzten Erfolgstag; 1-Tages-Lücken werden toleriert (Fastentag-Verschiebung). */
    fun historyRun(history: List<FastEntry>): HistoryRun? {
        val days = history.filter {
            it.type == EntryType.JOKER || it.type == EntryType.VACATION || (it.type == EntryType.FAST && (it.targetReached || it.usedGrace))
        }.map { dateOf(it.end) }.toSortedSet().toList()
        if (days.isEmpty()) return null
        var count = 1
        var cursor = days.last()
        for (i in days.size - 2 downTo 0) {
            val gap = ChronoUnit.DAYS.between(days[i], cursor)
            if (gap == 1L) { count++; cursor = days[i] } else if (gap == 2L) { count += 2; cursor = days[i] } else break
        }
        return HistoryRun(days.last(), count)
    }

    /** Nach Edit/Delete nur die Differenz alter/neuer Lauf anwenden (importierter Streak steckt nicht in der History). */
    fun recomputeStreak(s: AppState, oldHistory: List<FastEntry>): AppState {
        val run = historyRun(s.history) ?: return s
        var out = s.copy(lastSuccessDate = run.lastDay)
        val today = today()
        if (ChronoUnit.DAYS.between(run.lastDay, today) > 2) return out
        val old = historyRun(oldHistory)
        out = if (old != null && ChronoUnit.DAYS.between(old.lastDay, today) <= 2) {
            val delta = run.count - old.count
            val ns = max(0, out.streak + delta)
            out.copy(streak = ns, longestStreak = if (delta > 0) max(out.longestStreak, ns) else out.longestStreak)
        } else {
            out.copy(streak = max(out.streak, run.count), longestStreak = max(out.longestStreak, run.count))
        }
        return out
    }

    // ---------------------------------------------------------------- Boni

    /** Überstunden-Bonus für die abgeschlossene Vorwoche. Liefert (Batches, weekKey oder null). */
    private fun calendarWeekBonus(s: AppState, history: List<FastEntry>): Pair<List<JokerBatch>, LocalDate?> {
        val thisMonday = startOfWeek()
        val prevMonday = thisMonday.minusDays(7)
        if (s.lastBonusWeek == prevMonday) return emptyList<JokerBatch>() to null
        val from = prevMonday.atStartOfDay(zone).toInstant()
        val to = thisMonday.atStartOfDay(zone).toInstant()
        val fasts = history.filter { it.type == EntryType.FAST && !it.end.isBefore(from) && it.end.isBefore(to) }
        if (fasts.isEmpty()) return emptyList<JokerBatch>() to prevMonday
        val totalHrs = fasts.sumOf { it.durationMs } / 3_600_000.0
        val batches = if (fasts.size >= 6 && totalHrs >= fasts.sumOf { targetFor(s, it.start) + 1.0 })
            listOf(JokerBatch(newId(), 3, prevMonday, JokerRules.windowForStreak(s.streak), "overtime")) else emptyList()
        return batches to prevMonday
    }

    /** Saubere Fastentage (Ziel erreicht, ohne Gnadenfrist) rückwärts ab heute bis zum ersten Bruch, nur nach dem Marker. */
    fun cleanRunDays(history: List<FastEntry>, marker: String?): List<LocalDate> {
        data class Day(var joker: Boolean = false, var grace: Boolean = false, var success: Boolean = false, var vacation: Boolean = false)
        val byDay = HashMap<LocalDate, Day>()
        for (e in history) {
            val d = byDay.getOrPut(dateOf(e.end)) { Day() }
            when (e.type) {
                EntryType.JOKER -> d.joker = true
                EntryType.VACATION -> d.vacation = true
                EntryType.FAST -> if (e.usedGrace) d.grace = true else if (e.targetReached) d.success = true
            }
        }
        val markerDate = marker?.takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
        val today = today()
        var cursor = today
        val days = ArrayDeque<LocalDate>()
        repeat(400) {
            if (markerDate != null && !cursor.isAfter(markerDate)) return days.toList()
            val d = byDay[cursor]
            if (d == null) {
                if (cursor == today) { cursor = cursor.minusDays(1); return@repeat }
                return days.toList()
            }
            if (d.joker || d.grace) return days.toList()
            if (d.success) days.addFirst(cursor) else if (!d.vacation) return days.toList()
            cursor = cursor.minusDays(1)
        }
        return days.toList()
    }

    fun cleanRunProgress(s: AppState): Int =
        if (s.cleanRunMarker == null) 0 else cleanRunDays(s.history, s.cleanRunMarker).size % 7

    /** +1 Joker je 7 saubere Tage am Stück (ersetzt die Perfekte Woche). */
    fun applyCleanRun(s: AppState, events: MutableList<EngineEvent>): EngineResult {
        if (s.cleanRunMarker == null) {
            val days = cleanRunDays(s.history, null)
            val full = days.size / 7 * 7
            return EngineResult(s.copy(cleanRunMarker = if (full > 0) days[full - 1].toString() else ""), events)
        }
        val days = cleanRunDays(s.history, s.cleanRunMarker)
        if (days.size < 7) return EngineResult(s, events)
        val blocks = days.size / 7
        val marker = days[blocks * 7 - 1]
        val window = JokerRules.windowForStreak(s.streak)
        val nb = List(blocks) { JokerBatch(newId(), 1, marker, window, "cleanRun") }
        val out = appendLog(s.copy(cleanRunMarker = marker.toString(), jokerBatches = s.jokerBatches + nb), nb.map { 1 to "cleanRun" })
        events += EngineEvent.Bonus(listOf(BonusReason.CleanRun(blocks)))
        return EngineResult(out, events)
    }

    // ---------------------------------------------------------------- Joker einsetzen

    fun checkUseJoker(s: AppState): JokerCheck = when {
        totalJokers(s) <= 0 -> JokerCheck.NO_JOKERS
        jokersUsedThisWeek(s) >= JokerRules.WEEKLY_JOKER_LIMIT -> JokerCheck.LIMIT_REACHED
        s.lastSuccessDate == today() -> JokerCheck.ASK_TOMORROW
        else -> JokerCheck.ASK_TODAY
    }

    /** Joker-Eintrag auf gestern 23:59 legen, wenn weder heute noch gestern ein Erfolg existiert (gestern war der verpasste Tag). */
    fun jokerTimestamp(s: AppState): Instant {
        val today = today(); val yesterday = today.minusDays(1)
        fun hasSuccess(d: LocalDate) = s.lastSuccessDate == d || s.history.any { (it.type == EntryType.FAST || it.type == EntryType.JOKER) && it.targetReached && dateOf(it.end) == d }
        return if (!hasSuccess(today) && !hasSuccess(yesterday)) yesterday.atTime(LocalTime.of(23, 59)).atZone(zone).toInstant() else now()
    }

    private fun spendJoker(s: AppState): AppState {
        val d = JokerRules.deductOne(s, now(), zone)
        return appendLog(s.copy(jokerBatches = d.batches, importedJokersSpent = d.importSpent),
            listOf(-1 to if (d.from == JokerRules.From.IMPORT) "spentImport" else "spent"))
    }

    private fun jokerEntry(ts: Instant) = FastEntry(newId(), ts, ts, 0, true, EntryType.JOKER)

    fun applyJokerToday(s0: AppState): EngineResult {
        val events = mutableListOf<EngineEvent>()
        val ts = jokerTimestamp(s0)
        var s = spendJoker(s0.copy(isFasting = false, startTime = null, isEating = false, eatingStartTime = null))
        s = s.copy(history = sortDesc(listOf(jokerEntry(ts)) + s.history))
        s = countDay(s, dateOf(ts), s0.history, events)
        events += EngineEvent.JokerUsed(s.streak)
        return applyCleanRun(s, events)
    }

    /** Joker für ein gerade beendetes, verfehltes Fasten einlösen. */
    fun redeemJokerForEnd(s0: AppState, end: Instant, durationMs: Long): EngineResult {
        val events = mutableListOf<EngineEvent>()
        // Nachgetragenes Fasten eines früheren Tages: Joker auf diesen Tag legen, laufende Timer nicht anfassen
        val past = dateOf(end).isBefore(today())
        val ts = if (past) end else jokerTimestamp(s0)
        var s = spendJoker(if (past) s0 else s0.copy(isFasting = false, startTime = null, isEating = true, eatingStartTime = now()))
        s = s.copy(history = sortDesc(listOf(jokerEntry(ts)) + s.history))
        s = countDay(s, dateOf(ts), s0.history, events)
        if (durationMs > s.longestFastMs) s = s.copy(longestFastMs = durationMs)
        events += EngineEvent.JokerUsed(s.streak)
        return applyCleanRun(s, events)
    }

    fun queueJokerTomorrow(s: AppState): AppState =
        s.copy(isFasting = false, startTime = null, isEating = false, eatingStartTime = null, pendingJokerDate = today().plusDays(1))

    fun discardPendingJoker(s: AppState): AppState = s.copy(pendingJokerDate = null)

    // ---------------------------------------------------------------- App-Start

    /** Alles, was die RN-Version in loadData/Effekten beim Öffnen erledigt hat. */
    fun onAppOpen(s0: AppState): EngineResult {
        val events = mutableListOf<EngineEvent>()
        val takeover = vacationTakeover(s0)
        events += takeover.events
        var s = vacationSync(takeover.state)

        // Vorgemerkten Joker auflösen – auch nachträglich, wenn die App an dem Tag nicht geöffnet wurde
        val today = today()
        s.pendingJokerDate?.takeIf { !it.isAfter(today) }?.let { day ->
            val last = s.lastSuccessDate
            val needed = last == null || last.isBefore(day)
            val reachable = day == today || last == day.minusDays(1)
            s = s.copy(pendingJokerDate = null)
            if (needed && reachable && totalJokers(s) > 0) {
                val before = s.history
                val ts = if (day == today) now() else day.atTime(12, 0).atZone(zone).toInstant()
                s = spendJoker(if (day == today) s.copy(isFasting = false, startTime = null) else s)
                s = s.copy(history = sortDesc(listOf(jokerEntry(ts)) + s.history))
                s = countDay(s, day, before, events)
                events += EngineEvent.JokerUsed(s.streak)
            }
        }

        // Streak-Bruch erkennen. Urlaubstage hat vacationSync oben schon eingetragen.
        s.lastSuccessDate?.let { if (ChronoUnit.DAYS.between(it, today) > 1) s = breakStreak(s) }

        // Urlaub automatisch beenden
        if (s.vacationMode && s.vacationEnd != null && now().isAfter(s.vacationEnd)) {
            s = s.copy(vacationMode = false); events += EngineEvent.VacationEnded
        }

        // Verfall verdienter Joker
        val active = JokerRules.expire(s.jokerBatches, now(), s.streak, zone)
        val expired = s.jokerBatches.sumOf { it.amount } - active.sumOf { it.amount }
        if (expired > 0) {
            s = appendLog(s.copy(jokerBatches = active), listOf(-expired to "expired"))
            events += EngineEvent.JokersExpired(expired, totalJokers(s))
        }

        // Verpassten Jahrestag nachtragen
        firstFastDate(s)?.let { first ->
            val anniv = anniversaryIn(first, today.year)
            if (!today.isBefore(anniv) && today.year > first.year && s.lastAnniversaryYear != today.year) {
                s = appendLog(
                    s.copy(jokerBatches = s.jokerBatches + JokerBatch(newId(), 10, today, JokerRules.windowForStreak(s.streak), "anniversary"),
                        lastAnniversaryYear = today.year),
                    listOf(10 to "anniversary"),
                )
                events += EngineEvent.Anniversary(today.year - first.year)
            }
        }
        return applyCleanRun(s, events)
    }

    /**
     * Schließt Timer ab, die beim Urlaubsbeginn noch liefen. War das Ziel bis zur Startzeit erreicht,
     * zählt das Fasten mit Ende = Startzeit. Sonst wird es verworfen (ohne Joker und Gnadenfrist).
     */
    fun vacationTakeover(s: AppState): EngineResult {
        val vStart = s.vacationStart
        if (vStart == null || !isVacationActive(s)) return EngineResult(s)
        var state = s
        val events = mutableListOf<EngineEvent>()
        val start = s.startTime
        if (s.isFasting && start != null && start.isBefore(vStart)) {
            val reached = classify(Duration.between(start, vStart).toMillis(), targetFor(s, start)).reached
            if (reached) {
                // ohne Urlaub rechnen, damit er keine Lücke vor diesem Fasten überbrückt
                val r = addEntry(s.copy(vacationMode = false, vacationEnd = null, isFasting = false, startTime = null), start, vStart, null)
                state = r.state.copy(vacationMode = true, vacationEnd = s.vacationEnd)
                events += r.events
            }
            state = state.copy(isFasting = false, startTime = null)
            events += EngineEvent.FastClosedByVacation(reached)
        }
        val eating = s.eatingStartTime
        if (eating == null || eating.isBefore(vStart) || events.isNotEmpty()) state = state.copy(isEating = false, eatingStartTime = null)
        return EngineResult(state, events)
    }

    /** Urlaubstage seit dem letzten Erfolg als Urlaubs-Einträge nachtragen (Streak wächst weiter). */
    fun vacationSync(s: AppState): AppState {
        if (s.vacationStart == null || !isVacationActive(s)) return s
        val lsd = s.lastSuccessDate ?: return s
        val vStart = dateOf(s.vacationStart)
        val vEnd = s.vacationEnd?.let { dateOf(it) } ?: LocalDate.of(2099, 1, 1)
        val target = minOf(today(), vEnd)
        var cursor = maxOf(lsd.plusDays(1), vStart)
        // Lücke schon vor dem Urlaub: die rettet er nicht
        val base = if (vStart.isAfter(lsd.plusDays(1))) breakStreak(s).copy(weeksClean = 0) else s
        var streak = base.streak; var last = lsd
        val add = mutableListOf<FastEntry>()
        while (!cursor.isAfter(target)) {
            val has = s.history.any { dateOf(it.end) == cursor && (it.type == EntryType.VACATION || it.targetReached || it.type == EntryType.JOKER) }
            if (!has) {
                val ts = cursor.atTime(12, 0).atZone(zone).toInstant()
                add += FastEntry("vac-$cursor-${newId()}", ts, ts, 0, true, EntryType.VACATION)
                streak++
            }
            last = cursor
            cursor = cursor.plusDays(1)
        }
        if (last == lsd) return s
        return base.copy(history = sortDesc(add + s.history), streak = streak, lastSuccessDate = last, longestStreak = max(s.longestStreak, streak))
    }

    // ---------------------------------------------------------------- Urlaub

    fun isVacationActive(s: AppState, ref: Instant = now()): Boolean =
        s.vacationMode && s.vacationStart != null && !ref.isBefore(s.vacationStart)

    fun isInVacationWindow(s: AppState, t: Instant): Boolean {
        if (!s.vacationMode || s.vacationStart == null) return false
        if (t.isBefore(s.vacationStart)) return false
        s.vacationEnd?.let { if (dateOf(t).isAfter(dateOf(it))) return false }
        return true
    }

    /** Das Kontingent gehört zum Jahr, in dem der Urlaub beginnt – nicht zum Jahr, in dem er geplant wird. */
    fun vacationsThisYear(s: AppState, year: Int = today().year): List<VacationUse> = s.vacationsUsed.filter { dateOf(it.start).year == year }
    fun vacationDaysThisYear(s: AppState, year: Int = today().year): Int = vacationsThisYear(s, year).sumOf { it.days }

    sealed interface VacationResult {
        data class Ok(val state: AppState, val startsNow: Boolean) : VacationResult
        data object EndBeforeStart : VacationResult
        data object TooShort : VacationResult
        data object TooLong : VacationResult
        data object YearLimit : VacationResult
        data object EndInPast : VacationResult
        data class DaysLeft(val days: Int) : VacationResult
    }

    /** Urlaube, die aufs Jahreskontingent zählen: vorzeitig beendete unter 3 Tagen nicht (ihre Tage zählen trotzdem). */
    fun countedVacationsThisYear(s: AppState, year: Int = today().year): List<VacationUse> = vacationsThisYear(s, year).filter { it.days >= MIN_VACATION_DAYS }

    fun canPlanVacation(s: AppState, year: Int = today().year): Boolean = countedVacationsThisYear(s, year).size < MAX_VACATIONS_PER_YEAR

    fun planVacation(s: AppState, start: Instant, end: Instant): VacationResult {
        if (!end.isAfter(start)) return VacationResult.EndBeforeStart
        val year = dateOf(start).year
        if (!canPlanVacation(s, year)) return VacationResult.YearLimit
        val days = ceil(Duration.between(start, end).toMillis() / 86_400_000.0).toInt()
        if (days < MIN_VACATION_DAYS) return VacationResult.TooShort
        if (days > 21) return VacationResult.TooLong
        val used = vacationDaysThisYear(s, year)
        if (used + days > MAX_VACATION_DAYS) return VacationResult.DaysLeft(MAX_VACATION_DAYS - used)
        val ns = s.copy(vacationMode = true, vacationStart = start, vacationEnd = end, vacationsUsed = s.vacationsUsed + VacationUse(start, days))
        return VacationResult.Ok(ns, !start.isAfter(now()))
    }

    /**
     * Ändert den geplanten oder laufenden Urlaub, ohne ihn abzubrechen. Der alte Eintrag wird ersetzt,
     * Tage und Kontingent werden also nicht doppelt belastet. Läuft der Urlaub schon, bleibt der Start fest.
     */
    fun editVacation(s: AppState, start: Instant, end: Instant): VacationResult {
        val oldStart = s.vacationStart
        if (!s.vacationMode || oldStart == null) return planVacation(s, start, end)
        val running = isVacationActive(s)
        if (running && !end.isAfter(now())) return VacationResult.EndInPast
        val without = s.copy(vacationsUsed = s.vacationsUsed.filter { it.start != oldStart })
        return planVacation(without, if (running) oldStart else start, end)
    }

    sealed interface VacationEnd { data object Canceled : VacationEnd; data object SameDay : VacationEnd; data class Ended(val days: Int) : VacationEnd }

    fun endVacation(s0: AppState): Pair<AppState, VacationEnd> {
        val s = vacationSync(s0) // Tage bis heute noch eintragen, danach schützt der Urlaub nicht mehr
        val vs = s.vacationStart ?: return s.copy(vacationMode = false) to VacationEnd.Canceled
        val off = s.copy(vacationMode = false)
        val now = now()
        if (now.isBefore(vs)) return off.copy(vacationsUsed = s.vacationsUsed.filter { it.start != vs }) to VacationEnd.Canceled
        val until = s.vacationEnd?.let { minOf(it, now) } ?: now
        val days = ceil(Duration.between(vs, until).toMillis() / 86_400_000.0).toInt()
        if (days <= 0) return off.copy(vacationsUsed = s.vacationsUsed.filter { it.start != vs }) to VacationEnd.SameDay
        return off.copy(vacationsUsed = s.vacationsUsed.map { if (it.start == vs) it.copy(days = days) else it }) to VacationEnd.Ended(days)
    }

    // ---------------------------------------------------------------- Migration / Korrektur

    fun applyMigration(s: AppState, streak: Int, jokers: Int): AppState = s.copy(
        streak = streak, longestStreak = max(s.longestStreak, streak),
        importedJokers = jokers, importedJokersDate = now(), importedJokersSpent = 0,
        lastSuccessDate = if (streak > 0) correctedSuccessDate(s) else null, brokenStreak = 0, brokenDate = null,
        fastingOriginDate = today().minusDays(streak.toLong()), migrationDone = true,
    )

    fun correctStreak(s: AppState, value: Int): AppState =
        s.copy(streak = value, longestStreak = max(s.longestStreak, value), lastSuccessDate = correctedSuccessDate(s), brokenStreak = 0, brokenDate = null)

    /** Heute schon erfolgreich → heute, sonst gestern. Sonst würde die korrigierte Serie am nächsten Morgen reißen. */
    private fun correctedSuccessDate(s: AppState): LocalDate =
        today().let { if (isDayCounted(s, it)) it else it.minusDays(1) }

    // ---------------------------------------------------------------- Hilfen

    fun appendLog(s: AppState, entries: List<Pair<Int, String>>): AppState {
        if (entries.isEmpty()) return s
        val now = now()
        val stamped = entries.map { (delta, reason) -> JokerLogEntry(newId(), now, delta, reason) }
        return s.copy(jokerLog = (stamped + s.jokerLog).take(500))
    }

    private fun sortDesc(list: List<FastEntry>) = list.sortedByDescending { it.end }

    companion object {
        const val FULL_TOLERANCE_MIN = 10
        const val GRACE_WINDOW_MIN = 60
        const val RESTORE_DAYS = 7
        const val LONG_FAST_HOURS = 30
        const val MAX_VACATIONS_PER_YEAR = 5
        const val MIN_VACATION_DAYS = 3
        const val MAX_VACATION_DAYS = 42
        private val counter = AtomicLong(0)
        fun newId(): String = "${System.currentTimeMillis().toString(36)}-${counter.getAndIncrement().toString(36)}"
    }
}
