package de.fasten.tracker.v4.domain

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.IsoFields
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Statistik und Wochenbericht (aus History/Joker-Log abgeleitet, nichts gespeichert). */
class Stats(private val engine: FastingEngine, private val zone: ZoneId) {

    /** Kennzahlen wie in der RN-Version (getStats): Erfolge = Fasten mit erreichtem Ziel. */
    data class Overview(
        val totalFasts: Int,
        val successCount: Int,
        /** Summe erfolgreicher Fasten, volle Stunden */
        val totalHours: Long,
        /** Erfolgsquote über alle Fasten */
        val successRate: Int?,
        /** Ø erfolgreicher Fasten der letzten 30 Tage */
        val avg30Ms: Long?,
        /** Median erfolgreicher Fasten */
        val medianMs: Long?,
        val jokersUsed: Int,
        val jokersPerMonth: Double,
        /** Ø Startzeit aller Fasten (ab 3 Einträgen) */
        val avgStartMin: Int?,
        /** Ø Ende erfolgreicher Fasten (ab 3 Einträgen) */
        val avgEndMin: Int?,
        val consistency: Int?,
        val quality: Quality?,
        val weekday: List<WeekdayStat>,
        val month: MonthOverview,
        val weekTrend: List<Int>,
        val monthlyTrend: List<MonthStat>,
        val prDate: LocalDate?,
        val longestRun: Run?,
        /** Eingelöste Joker je Starttag des verfehlten Fastens, Montag..Sonntag. */
        val jokerWeekday: List<Int> = List(7) { 0 },
    )

    data class WeekdayStat(val day: DayOfWeek, val successRate: Int?, val avgMs: Long?, val count: Int = 0)
    data class Quality(val score: Int, val trend: Double?)
    /** Alles in Tagen. [trackableDays] ohne Urlaubstage und ohne den heutigen Tag, solange er offen ist. */
    data class MonthOverview(val success: Int, val fail: Int, val notTracked: Int, val trackableDays: Int, val jokers: Int = 0, val vacation: Int = 0)
    data class MonthStat(val month: java.time.YearMonth, val rate: Int?, val count: Int)
    data class Run(val length: Int, val from: LocalDate, val to: LocalDate)

    /**
     * Joker je Wochentag, an dem das verfehlte Fasten begann (Mo..So).
     * Ein Joker trägt das Datum seines Fastentags (= Endtag, wie bei Streak und Gnadenfrist);
     * das Fasten begann am Vorabend. Diese Zuordnung passt zu „Ziel je Wochentag“, das ebenfalls
     * am Starttag hängt.
     */
    fun jokersByStartDay(jokers: List<FastEntry>): List<Int> {
        val counts = IntArray(7)
        jokers.forEach { counts[startDayOf(it).value - 1]++ }
        return counts.toList()
    }

    /** Starttag eines Eintrags: bei Fasten der echte Beginn, bei Jokern der Vorabend des Fastentags. */
    private fun startDayOf(e: FastEntry): DayOfWeek =
        if (e.type == EntryType.JOKER) e.end.atZone(zone).toLocalDate().minusDays(1).dayOfWeek
        else e.start.atZone(zone).dayOfWeek

    fun overview(s: AppState): Overview {
        val now = engine.now()
        val today = engine.today()
        val fasts = s.history.filter { it.type == EntryType.FAST }.sortedByDescending { it.end }
        val successful = fasts.filter { it.targetReached }
        val cutoff = now.minus(Duration.ofDays(30))
        val recentSuccess = successful.filter { !it.end.isBefore(cutoff) }
        val sorted = successful.map { it.durationMs }.sorted()
        val median = if (sorted.isEmpty()) null else if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2

        // Nach Starttag des Fastens (wie „Ziel je Wochentag“ und „Joker nach Wochentag“).
        // Ein eingelöster Joker zählt als verfehltes Ziel, nicht als Erfolg – sonst sähe gerade der
        // Tag, an dem es am häufigsten scheitert, besonders gut aus. Gnadenfrist zählt als Erfolg.
        val weekday = DayOfWeek.entries.map { d ->
            val onDay = s.history.filter { (it.type == EntryType.FAST || it.type == EntryType.JOKER) && startDayOf(it) == d }
            val f = onDay.filter { it.type == EntryType.FAST && (it.targetReached || it.usedGrace) }
            WeekdayStat(
                d,
                if (onDay.isEmpty()) null else (f.size * 100.0 / onDay.size).roundToInt(),
                if (f.isEmpty()) null else f.sumOf { it.durationMs } / f.size,
                onDay.size,
            )
        }

        val jokers = s.history.filter { it.type == EntryType.JOKER }
        val jokerWeekday = jokersByStartDay(jokers)
        val jokersPerMonth = if (jokers.isEmpty()) 0.0 else {
            val oldest = jokers.minOf { it.end }
            jokers.size / maxOf(1.0, Duration.between(oldest, now).toMillis() / (30.0 * 86_400_000))
        }

        return Overview(
            totalFasts = fasts.size,
            successCount = successful.size,
            totalHours = successful.sumOf { it.durationMs } / 3_600_000,
            successRate = if (fasts.isEmpty()) null else (successful.size * 100.0 / fasts.size).roundToInt(),
            avg30Ms = if (recentSuccess.isEmpty()) null else recentSuccess.sumOf { it.durationMs } / recentSuccess.size,
            medianMs = median,
            jokersUsed = jokers.size,
            jokersPerMonth = jokersPerMonth,
            avgStartMin = if (fasts.size >= 3) circularMean(fasts.map { minutesOfDay(it.start) }) else null,
            avgEndMin = if (successful.size >= 3) circularMean(successful.map { minutesOfDay(it.end) }) else null,
            consistency = consistencyScore(fasts),
            quality = qualityScore(s, fasts),
            weekday = weekday,
            jokerWeekday = jokerWeekday,
            month = monthOverview(s, today),
            weekTrend = (3 downTo 0).map { i ->
                val ws = engine.startOfWeek().minusWeeks(i.toLong())
                successful.count { val d = engine.dateOf(it.end); !d.isBefore(ws) && d.isBefore(ws.plusWeeks(1)) }
            },
            monthlyTrend = (5 downTo 0).map { i ->
                val ym = java.time.YearMonth.from(today).minusMonths(i.toLong())
                val mf = fasts.filter { java.time.YearMonth.from(engine.dateOf(it.end)) == ym }
                MonthStat(ym, if (mf.isEmpty()) null else (mf.count { it.targetReached } * 100.0 / mf.size).roundToInt(), mf.size)
            },
            prDate = if (s.longestFastMs > 0) successful.firstOrNull { it.durationMs == s.longestFastMs }?.let { engine.dateOf(it.end) } else null,
            longestRun = longestRun(successful),
        )
    }

    /**
     * Konsistenz 0–100: Streuung der Startzeiten. 0 Std. Abweichung = 100, ≥ 3 Std. = 0.
     * Anders als in RN wird die Abweichung zirkulär gemessen (23:30 und 00:30 liegen 1 Std. auseinander, nicht 23).
     */
    fun consistencyScore(fasts: List<FastEntry>): Int? {
        if (fasts.size < 3) return null
        val mins = fasts.map { minutesOfDay(it.start) }
        val mean = circularMean(mins) ?: return null
        val variance = mins.sumOf { val d = circularDiff(it, mean) / 60.0; d * d } / mins.size
        val std = kotlin.math.sqrt(variance)
        return maxOf(0, (100 - std / 3 * 100).roundToInt())
    }

    /** Fastenqualität 0–100 aus den letzten 14 Fasten (Erfolg 60, ohne Gnadenfrist 15, ohne Joker 15, ohne Abbruch 10). */
    fun qualityScore(s: AppState, fastsDesc: List<FastEntry>): Quality? {
        if (fastsDesc.size < 3) return null
        val recent = fastsDesc.take(14)
        val success = recent.count { it.targetReached }.toDouble() / recent.size
        val grace = recent.count { it.usedGrace }.toDouble() / recent.size
        val since = engine.now().minus(Duration.ofDays(14))
        val joker = s.history.count { it.type == EntryType.JOKER && !it.start.isBefore(since) }.toDouble() / maxOf(recent.size, 1)
        val abort = recent.count { !it.targetReached && !it.usedGrace }.toDouble() / recent.size
        val score = (success * 60 + (1 - grace) * 15 + (1 - joker) * 15 + (1 - abort) * 10).roundToInt()
        val trend = if (fastsDesc.size < 6) null else {
            val old = fastsDesc.subList(minOf(7, fastsDesc.size), minOf(14, fastsDesc.size))
            val rec = fastsDesc.take(7)
            if (old.size < 2) null else rec.count { it.targetReached }.toDouble() / rec.size - old.count { it.targetReached }.toDouble() / old.size
        }
        return Quality(score, trend)
    }

    fun monthOverview(s: AppState, today: LocalDate): MonthOverview {
        val start = today.withDayOfMonth(1)
        val byDay = s.history.groupBy { engine.dateOf(it.end) }.filterKeys { !it.isBefore(start) && !it.isAfter(today) }
        // Je Tag zählt das Beste: Fasten (auch mit Gnadenfrist), dann Joker, Urlaub, Abbruch
        var success = 0; var jokers = 0; var vacation = 0; var fail = 0
        for (entries in byDay.values) when {
            entries.any { it.type == EntryType.FAST && (it.targetReached || it.usedGrace) } -> success++
            entries.any { it.type == EntryType.JOKER } -> jokers++
            entries.any { it.type == EntryType.VACATION } -> vacation++
            else -> fail++
        }
        val trackedBefore = s.history.any { engine.dateOf(it.end).isBefore(start) }
        val first = if (trackedBefore) start else byDay.keys.minOrNull() ?: today
        val last = if (today in byDay) today else today.minusDays(1)
        val days = maxOf(0, java.time.temporal.ChronoUnit.DAYS.between(first, last).toInt() + 1)
        return MonthOverview(success, fail, maxOf(0, days - byDay.size), days - vacation, jokers, vacation)
    }

    /** Längste Folge aufeinanderfolgender Kalendertage mit erfolgreichem Fasten. */
    fun longestRun(successful: List<FastEntry>): Run? {
        val days = successful.map { engine.dateOf(it.end) }.toSortedSet().toList()
        if (days.isEmpty()) return null
        var best = Run(1, days[0], days[0]); var cur = best
        for (i in 1 until days.size) {
            cur = if (days[i - 1].plusDays(1) == days[i]) cur.copy(length = cur.length + 1, to = days[i]) else Run(1, days[i], days[i])
            if (cur.length > best.length) best = cur
        }
        return best
    }

    // ---------------------------------------------------------------- Zeitraum-Diagramm

    enum class Period { WEEK, MONTH, YEAR, ALL }

    fun periodEntries(s: AppState, p: Period): List<FastEntry> {
        val today = engine.today()
        val from = when (p) {
            Period.WEEK -> today.minusDays(6)
            Period.MONTH -> today.minusMonths(1)
            Period.YEAR -> today.minusYears(1)
            Period.ALL -> LocalDate.of(1970, 1, 1)
        }.atStartOfDay(zone).toInstant()
        return s.history.filter { !it.end.isBefore(from) }.sortedBy { it.end }
    }

    // ---------------------------------------------------------------- Joker-Bestand

    data class BalanceWeek(val weekStart: LocalDate, val earned: Int, val imported: Int, val isCurrent: Boolean, val isFuture: Boolean, val hasData: Boolean) {
        val total get() = earned + imported
    }

    /**
     * Wöchentlicher Joker-Bestand: Vergangenheit aus dem Joker-Log zurückgerechnet, aktuelle Woche = jetzt,
     * Zukunft = Prognose nur mit bekannten Verfallsdaten (keine neuen Verdienste).
     */
    /**
     * Wie viele Wochen das Joker-Diagramm zurückreicht: bis zur Woche der ältesten Daten
     * (erstes Fasten oder erster Joker-Protokolleintrag), mindestens [min].
     */
    fun balanceWeeksBack(s: AppState, min: Int = 3): Int {
        val first = listOfNotNull(engine.firstFastDate(s), s.jokerLog.minOfOrNull { it.date }?.let { engine.dateOf(it) }).minOrNull()
            ?: return min
        return java.time.temporal.ChronoUnit.WEEKS.between(engine.startOfWeek(first), engine.startOfWeek()).toInt().coerceAtLeast(min)
    }

    fun jokerBalanceSeries(s: AppState, weeksBack: Int = 12, weeksAhead: Int = 12): List<BalanceWeek> {
        val now = engine.now()
        val thisMonday = engine.startOfWeek()
        val log = s.jokerLog
        val logStart = log.minOfOrNull { it.date }
        val earnedNow = JokerRules.earnedActive(s.jokerBatches, now, s.streak, zone)
        fun importSpentAt(t: Instant) = if (!t.isBefore(now)) s.importedJokersSpent
            else maxOf(0, s.importedJokersSpent - log.count { it.reason == "spentImport" && it.date.isAfter(t) })
        return (-weeksBack..weeksAhead).map { i ->
            val ws = thisMonday.plusWeeks(i.toLong())
            val wEnd = ws.plusWeeks(1).atStartOfDay(zone).toInstant().minusMillis(1)
            val eval = if (i == 0) now else wEnd
            val earned = when {
                i == 0 -> earnedNow
                i > 0 -> JokerRules.earnedActive(s.jokerBatches, eval, s.streak, zone)
                else -> maxOf(0, earnedNow - log.filter { it.date.isAfter(eval) && it.reason != "spentImport" }.sumOf { it.delta })
            }
            val imported = JokerRules.importRemaining(s.importedJokers, s.importedJokersDate, importSpentAt(eval), eval)
            BalanceWeek(ws, earned, imported, i == 0, i > 0, i >= 0 || (logStart != null && !eval.isBefore(logStart)))
        }
    }

    data class DecayEvent(val date: Instant, val amount: Int)

    /** Wöchentlicher Zerfall des importierten Altbestands – berechnet, nicht gespeichert. */
    fun importDecayEvents(s: AppState): List<DecayEvent> {
        val imp = s.importedJokersDate ?: return emptyList()
        if (s.importedJokers <= 0) return emptyList()
        val now = engine.now()
        fun spentAt(t: Instant) = maxOf(0, s.importedJokersSpent - s.jokerLog.count { it.reason == "spentImport" && it.date.isAfter(t) })
        val out = mutableListOf<DecayEvent>()
        var ws = engine.startOfWeek(engine.dateOf(imp))
        while (ws.atStartOfDay(zone).toInstant().isBefore(now)) {
            val wsI = ws.atStartOfDay(zone).toInstant()
            val a = maxOf(wsI, imp)
            val b = minOf(ws.plusWeeks(1).atStartOfDay(zone).toInstant(), now)
            val spent = spentAt(b)
            val decay = JokerRules.importRemaining(s.importedJokers, imp, spent, a) - JokerRules.importRemaining(s.importedJokers, imp, spent, b)
            if (decay >= 1) out += DecayEvent(b, -decay)
            ws = ws.plusWeeks(1)
        }
        return out
    }

    // ---------------------------------------------------------------- Wochenbericht

    data class WeekBasics(
        val weekStart: LocalDate,
        val fastCount: Int,
        val avgMs: Long?,
        val successCount: Int,
        val totalDays: Int,
        val avgStartMin: Int?,
        val avgEndMin: Int?,
        val spreadMin: Int?,
        val avgEatMs: Long?,
        val graceCount: Int,
        val jokersUsed: Int,
        val jokersEarned: Int,
        val jokersExpired: Int,
        val overtimeReached: Boolean,
        val avgTarget: Double,
        val avgHrs: Double?,
        val best: FastEntry?,
        val worst: FastEntry?,
    )

    enum class Insight { PERFECT, BEST8, JOKER_HEAVY, START_LATER_WORSE, START_SHIFT, GOAL_UP, GOAL_DOWN, DUR_UP, DUR_DOWN, EAT_LONG, IRREGULAR, REGULAR, JOKER_NONE, NOTHING }
    data class InsightItem(val type: Insight, val a: Int = 0, val b: Int = 0, val text: String = "")

    data class Report(
        val offset: Int, val weekNo: Int, val cur: WeekBasics, val prev: WeekBasics, val insights: List<InsightItem>,
        val balanceCur: Int? = null, val balancePrev: Int? = null,
    )

    fun weekBasics(s: AppState, ws: LocalDate): WeekBasics {
        val from = ws.atStartOfDay(zone).toInstant()
        val to = ws.plusDays(7).atStartOfDay(zone).toInstant()
        fun inWeek(i: Instant) = !i.isBefore(from) && i.isBefore(to)
        val fasts = s.history.filter { it.type == EntryType.FAST && inWeek(it.end) }
        val successDays = fasts.filter { it.targetReached }.map { engine.dateOf(it.end) }.toSet()
        val vacDays = s.history.filter { it.type == EntryType.VACATION && inWeek(it.end) }.map { engine.dateOf(it.end) }.toSet()
        val lastDay = minOf(ws.plusDays(7), engine.today().plusDays(1))
        var totalDays = 0
        var d = ws
        while (d.isBefore(lastDay)) { if (d !in vacDays || d in successDays) totalDays++; d = d.plusDays(1) }

        val startMins = fasts.map { minutesOfDay(it.start) }
        val avgStart = circularMean(startMins)
        val spread = if (fasts.size >= 3 && avgStart != null) startMins.sumOf { abs(circularDiff(it, avgStart)) } / startMins.size else null
        val all = s.history.filter { it.type == EntryType.FAST }.sortedBy { it.start }
        val gaps = (1 until all.size).mapNotNull { i ->
            val prev = all[i - 1]
            if (!inWeek(prev.end)) null else Duration.between(prev.end, all[i].start).toMillis().takeIf { it in 1 until 20 * 3_600_000L }
        }
        val log = s.jokerLog.filter { inWeek(it.date) }
        val totalHrs = fasts.sumOf { it.durationMs } / 3_600_000.0
        val byDur = fasts.sortedByDescending { it.durationMs }
        return WeekBasics(
            weekStart = ws,
            fastCount = fasts.size,
            avgMs = if (fasts.isEmpty()) null else fasts.sumOf { it.durationMs } / fasts.size,
            successCount = successDays.size,
            totalDays = totalDays,
            avgStartMin = avgStart,
            avgEndMin = circularMean(fasts.map { minutesOfDay(it.end) }),
            spreadMin = spread,
            avgEatMs = if (gaps.isEmpty()) null else gaps.sum() / gaps.size,
            graceCount = fasts.count { it.usedGrace },
            jokersUsed = s.history.count { it.type == EntryType.JOKER && inWeek(it.end) },
            jokersEarned = log.filter { it.delta > 0 && it.reason != "refund" }.sumOf { it.delta },
            jokersExpired = log.filter { it.reason == "expired" }.sumOf { -it.delta } +
                importDecayEvents(s).filter { inWeek(it.date.minus(Duration.ofHours(3))) }.sumOf { -it.amount },
            overtimeReached = fasts.size >= 6 && totalHrs >= fasts.sumOf { engine.targetFor(s, it.start) + 1.0 },
            avgTarget = if (fasts.isEmpty()) s.targetHours.toDouble() else fasts.sumOf { engine.targetFor(s, it.start).toDouble() } / fasts.size,
            avgHrs = if (fasts.isEmpty()) null else totalHrs / fasts.size,
            best = byDur.firstOrNull(),
            worst = if (byDur.size > 1) byDur.last() else null,
        )
    }

    fun report(s: AppState, offset: Int): Report {
        val ws = engine.startOfWeek().minusWeeks(offset.toLong())
        val cur = weekBasics(s, ws)
        val prev = weekBasics(s, ws.minusWeeks(1))
        val ins = mutableListOf<Pair<Int, InsightItem>>()
        if (cur.fastCount > 0) {
            val hasPrev = prev.fastCount > 0
            val goalDiff = cur.successCount - prev.successCount
            if (cur.totalDays > 0 && cur.successCount == cur.totalDays && offset > 0) ins += 9 to InsightItem(Insight.PERFECT)
            if (cur.fastCount >= 4 && cur.avgMs != null && (1..7).none { i ->
                    val b = weekBasics(s, ws.minusWeeks(i.toLong())); b.fastCount >= 4 && (b.avgMs ?: 0) >= cur.avgMs
                }) ins += 8 to InsightItem(Insight.BEST8)
            if (cur.jokersUsed >= 2 && cur.jokersUsed > cur.jokersEarned) ins += 8 to InsightItem(Insight.JOKER_HEAVY, cur.jokersUsed, cur.jokersEarned)
            if (hasPrev && cur.avgStartMin != null && prev.avgStartMin != null) {
                val shift = circularDiff(cur.avgStartMin, prev.avgStartMin)
                if (shift >= 30 && goalDiff < 0) ins += 7 to InsightItem(Insight.START_LATER_WORSE, shift)
                else if (abs(shift) >= 30) ins += 4 to InsightItem(Insight.START_SHIFT, abs(shift), if (shift > 0) 1 else -1)
            }
            if (hasPrev && goalDiff >= 1) ins += 6 to InsightItem(Insight.GOAL_UP, goalDiff)
            if (hasPrev && goalDiff <= -1) ins += 6 to InsightItem(Insight.GOAL_DOWN, -goalDiff)
            if (hasPrev && cur.avgMs != null && prev.avgMs != null) {
                val dMin = ((cur.avgMs - prev.avgMs) / 60_000).toInt()
                if (dMin >= 20) ins += 5 to InsightItem(Insight.DUR_UP, dMin)
                if (dMin <= -20) ins += 5 to InsightItem(Insight.DUR_DOWN, -dMin)
            }
            val eatTarget = (24 - cur.avgTarget).roundToInt()
            if (cur.avgEatMs != null && cur.avgEatMs / 3_600_000.0 > eatTarget + 0.5)
                ins += 5 to InsightItem(Insight.EAT_LONG, (cur.avgEatMs / 360_000).toInt(), eatTarget) // a = Zehntelstunden
            if (cur.spreadMin != null && cur.spreadMin >= 45) ins += 4 to InsightItem(Insight.IRREGULAR, cur.spreadMin)
            if (cur.spreadMin != null && cur.spreadMin <= 15) ins += 3 to InsightItem(Insight.REGULAR, cur.spreadMin)
            if (cur.jokersUsed == 0 && cur.graceCount == 0 && cur.fastCount >= 5) ins += 2 to InsightItem(Insight.JOKER_NONE)
        }
        val top = ins.sortedByDescending { it.first }.take(3).map { it.second }.toMutableList()
        if (cur.fastCount > 0 && top.isEmpty()) top += InsightItem(Insight.NOTHING)
        val series = jokerBalanceSeries(s, offset + 1, 0)
        val balCur = series.getOrNull(1)?.takeIf { it.hasData }?.total
        val balPrev = series.getOrNull(0)?.takeIf { it.hasData }?.total
        return Report(offset, ws.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR), cur, prev, top, balCur, balPrev)
    }

    fun maxReportOffset(s: AppState): Int {
        val first = s.history.minByOrNull { it.end } ?: return 1
        val weeks = java.time.temporal.ChronoUnit.WEEKS.between(engine.startOfWeek(engine.dateOf(first.end)), engine.startOfWeek())
        return maxOf(1, weeks.toInt())
    }

    // ---------------------------------------------------------------- Hilfen

    fun minutesOfDay(i: Instant): Int = i.atZone(zone).let { it.hour * 60 + it.minute }

    companion object {
        fun circularMean(mins: List<Int>): Int? {
            if (mins.isEmpty()) return null
            var sn = 0.0; var cs = 0.0
            for (m in mins) { val a = m / 1440.0 * 2 * PI; sn += sin(a); cs += cos(a) }
            var a = atan2(sn / mins.size, cs / mins.size)
            if (a < 0) a += 2 * PI
            return (a / (2 * PI) * 1440).roundToInt() % 1440
        }

        fun circularDiff(a: Int, b: Int): Int { var d = a - b; if (d > 720) d -= 1440; if (d < -720) d += 1440; return d }
    }
}
