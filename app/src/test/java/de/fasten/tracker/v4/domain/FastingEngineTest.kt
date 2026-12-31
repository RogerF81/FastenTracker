package de.fasten.tracker.v4.domain

import de.fasten.tracker.v4.data.BackupCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class MutableClock(var instant: Instant, private val zone: ZoneId) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(instant, zone)
    override fun instant(): Instant = instant
}

class FastingEngineTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Instant = LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant()
    private fun newEngine(start: Instant): Pair<MutableClock, FastingEngine> { val c = MutableClock(start, zone); return c to FastingEngine(c) }

    /** Fasten von [day] 18:00 bis Folgetag 18:00 + [hours]-24 → Ende am Folgetag. */
    private fun fastDay(c: MutableClock, e: FastingEngine, s: AppState, endDay: LocalDate, hours: Double): EngineResult {
        val end = endDay.atTime(10, 0).atZone(zone).toInstant()
        val start = end.minus(Duration.ofMinutes((hours * 60).toLong()))
        c.instant = end.plusSeconds(60)
        return e.addEntry(s, start, end, null)
    }

    @Test fun classifyThresholds() {
        val e = FastingEngine()
        val h = 3_600_000L; val m = 60_000L
        assertTrue(e.classify(16 * h, 16).reached)
        assertTrue(e.classify(16 * h - 10 * m, 16).reached)
        assertTrue(e.classify(16 * h - 11 * m, 16).nearMiss)
        assertTrue(e.classify(15 * h, 16).nearMiss)
        val miss = e.classify(15 * h - m, 16)
        assertFalse(miss.reached); assertFalse(miss.nearMiss)
    }

    @Test fun importDecay() {
        val d0 = at(2026, 1, 1, 12)
        assertEquals(80, JokerRules.importRemaining(100, d0, 20, d0))
        assertEquals(0, JokerRules.importRemaining(100, d0, 0, d0.plus(Duration.ofDays(365))))
        val half = JokerRules.importRemaining(100, d0, 0, d0.plus(Duration.ofHours(365 * 12L)))
        assertEquals(50, half)
    }

    @Test fun deductImportFirstThenOldestEarned() {
        val (_, e) = newEngine(at(2026, 6, 1, 12))
        var s = AppState(
            importedJokers = 1, importedJokersDate = at(2026, 5, 31, 12),
            jokerBatches = listOf(
                JokerBatch("new", 1, LocalDate.of(2026, 5, 20), null, "base"),
                JokerBatch("old", 2, LocalDate.of(2026, 5, 1), null, "base"),
            ),
        )
        var d = JokerRules.deductOne(s, e.now(), zone)
        assertEquals(JokerRules.From.IMPORT, d.from)
        s = s.copy(jokerBatches = d.batches, importedJokersSpent = d.importSpent)
        d = JokerRules.deductOne(s, e.now(), zone)
        assertEquals(JokerRules.From.EARNED, d.from)
        assertEquals(1, d.batches.first { it.id == "old" }.amount)
    }

    @Test fun sevenFastedDaysEarnBaseJokerAndCleanRun() {
        val (c, e) = newEngine(at(2026, 6, 1, 8))
        var s = e.onAppOpen(AppState(targetHours = 16)).state
        var events = mutableListOf<EngineEvent>()
        for (i in 1..7) {
            val r = fastDay(c, e, s, LocalDate.of(2026, 6, i), 16.5)
            s = r.state; events += r.events
        }
        assertEquals(7, s.streak)
        assertEquals(7, s.weeksClean)
        assertTrue(s.jokerBatches.any { it.reason == "base" })
        assertTrue(events.any { it is EngineEvent.JokerEarnedBase })
        assertTrue("7-Tage-Lauf ohne Joker", s.jokerBatches.any { it.reason == "cleanRun" })
        assertEquals(2, e.totalJokers(s))
    }

    @Test fun graceOncePerWeek() {
        val (c, e) = newEngine(at(2026, 6, 1, 8)) // Montag
        var s = AppState(targetHours = 16)
        var r = fastDay(c, e, s, LocalDate.of(2026, 6, 2), 15.5)
        assertTrue(r.events.any { it is EngineEvent.GraceUsed })
        s = r.state
        assertEquals(1, s.streak)
        r = fastDay(c, e, s, LocalDate.of(2026, 6, 3), 15.5)
        assertTrue(r.events.any { it is EngineEvent.NearMissNoJoker })
        assertEquals(1, r.state.streak)
    }

    @Test fun streakBreaksOnOpenAfterGap() {
        val (c, e) = newEngine(at(2026, 6, 10, 9))
        val s = AppState(streak = 20, lastSuccessDate = LocalDate.of(2026, 6, 7))
        assertEquals(0, e.onAppOpen(s).state.streak)
        c.instant = at(2026, 6, 8, 9)
        assertEquals(20, e.onAppOpen(s).state.streak)
    }

    @Test fun vacationBridgesStreak() {
        val (_, e) = newEngine(at(2026, 6, 10, 9))
        val s = AppState(
            streak = 5, lastSuccessDate = LocalDate.of(2026, 6, 6), vacationMode = true,
            vacationStart = at(2026, 6, 7, 8), vacationEnd = at(2026, 6, 14, 20),
        )
        val out = e.onAppOpen(s).state
        assertEquals(9, out.streak)
        assertEquals(4, out.history.count { it.type == EntryType.VACATION })
        assertEquals(LocalDate.of(2026, 6, 10), out.lastSuccessDate)
    }

    @Test fun vacationLimits() {
        val (_, e) = newEngine(at(2026, 6, 10, 9))
        val s = AppState()
        assertTrue(e.planVacation(s, at(2026, 6, 11, 0), at(2026, 6, 12, 0)) is FastingEngine.VacationResult.TooShort)
        assertTrue(e.planVacation(s, at(2026, 6, 11, 0), at(2026, 7, 11, 0)) is FastingEngine.VacationResult.TooLong)
        val full = s.copy(vacationsUsed = listOf(VacationUse(at(2026, 1, 5, 0), 40)))
        assertTrue(e.planVacation(full, at(2026, 6, 11, 0), at(2026, 6, 15, 0)) is FastingEngine.VacationResult.DaysLeft)
    }

    @Test fun shortAbortedVacationDoesNotUseSlot() {
        val (c, e) = newEngine(at(2026, 6, 10, 8))
        val four = List(4) { VacationUse(at(2026, 1 + it, 5, 0), 5) }
        fun abortAfter(hours: Long): AppState {
            c.instant = at(2026, 6, 10, 8)
            val planned = e.planVacation(AppState(vacationsUsed = four), c.instant, at(2026, 6, 17, 20)) as FastingEngine.VacationResult.Ok
            c.instant = c.instant.plus(Duration.ofHours(hours))
            return e.endVacation(planned.state).first
        }
        val short = abortAfter(48)
        assertEquals(4, e.countedVacationsThisYear(short).size)
        assertEquals(22, e.vacationDaysThisYear(short))
        assertTrue(e.canPlanVacation(short))
        val long = abortAfter(49)
        assertEquals(5, e.countedVacationsThisYear(long).size)
        assertFalse(e.canPlanVacation(long))
    }

    @Test fun editVacationReplacesEntry() {
        val (c, e) = newEngine(at(2026, 6, 10, 8))
        val others = List(4) { VacationUse(at(2026, 1 + it, 5, 0), 8) }
        val s = (e.planVacation(AppState(vacationsUsed = others), c.instant, at(2026, 6, 17, 8)) as FastingEngine.VacationResult.Ok).state
        c.instant = at(2026, 6, 13, 8)
        // 5. Platz und Tage sind belegt, die Änderung darf trotzdem nicht am Limit scheitern
        val edited = (e.editVacation(s, at(2026, 6, 12, 8), at(2026, 6, 20, 8)) as FastingEngine.VacationResult.Ok).state
        assertEquals(at(2026, 6, 10, 8), edited.vacationStart) // laufender Urlaub: Start bleibt
        assertEquals(5, edited.vacationsUsed.size)
        assertEquals(42, e.vacationDaysThisYear(edited))
        assertTrue(e.editVacation(s, at(2026, 6, 10, 8), at(2026, 6, 21, 8)) is FastingEngine.VacationResult.DaysLeft)
        assertTrue(e.editVacation(s, at(2026, 6, 10, 8), at(2026, 6, 13, 7)) is FastingEngine.VacationResult.EndInPast)
    }

    @Test fun fastRunsUntilVacationStartTime() {
        val (c, e) = newEngine(at(2026, 6, 21, 7))
        val base = AppState(
            streak = 5, weeksClean = 5, lastSuccessDate = LocalDate.of(2026, 6, 20), targetHours = 16, isFasting = true,
            startTime = at(2026, 6, 20, 16), vacationMode = true, vacationStart = at(2026, 6, 21, 10), vacationEnd = at(2026, 6, 28, 20),
        )
        val before = e.onAppOpen(base).state
        assertTrue(before.isFasting)
        assertTrue(before.history.isEmpty())
        assertEquals(5, before.streak)
        // erst Tage später geöffnet: Fasten zählt mit Ende = Urlaubsstart
        c.instant = at(2026, 6, 23, 9)
        val counted = e.onAppOpen(base).state
        assertFalse(counted.isFasting)
        assertEquals(at(2026, 6, 21, 10), counted.history.single { it.type == EntryType.FAST }.end)
        assertEquals(6, counted.weeksClean)
        assertEquals(8, counted.streak)
        assertTrue(counted.vacationMode)
        // Ziel nicht erreicht: verworfen, ohne Eintrag und Joker
        val dropped = e.vacationTakeover(base.copy(startTime = at(2026, 6, 20, 22)))
        assertFalse(dropped.state.isFasting)
        assertTrue(dropped.state.history.isEmpty())
        assertEquals(listOf<EngineEvent>(EngineEvent.FastClosedByVacation(false)), dropped.events)
    }

    @Test fun jokerTodayKeepsStreak() {
        val (c, e) = newEngine(at(2026, 6, 10, 9))
        var s = AppState(streak = 10, lastSuccessDate = LocalDate.of(2026, 6, 9), importedJokers = 5, importedJokersDate = at(2026, 6, 1, 9))
        assertEquals(JokerCheck.ASK_TODAY, e.checkUseJoker(s))
        val r = e.applyJokerToday(s)
        s = r.state
        assertEquals(11, s.streak)
        assertEquals(1, s.importedJokersSpent)
        assertEquals(1, s.history.count { it.type == EntryType.JOKER })
        assertEquals(JokerCheck.ASK_TOMORROW, e.checkUseJoker(s))
        c.instant = c.instant // unverändert
    }

    @Test fun deleteJokerRefunds() {
        val (_, e) = newEngine(at(2026, 6, 10, 9))
        val s = e.applyJokerToday(AppState(streak = 3, lastSuccessDate = LocalDate.of(2026, 6, 9), importedJokers = 2, importedJokersDate = at(2026, 6, 9, 9))).state
        val before = e.totalJokers(s)
        val after = e.deleteEntry(s, s.history.first { it.type == EntryType.JOKER }.id).state
        assertEquals(before + 1, e.totalJokers(after))
    }

    @Test fun backupRoundTripAndRnFormat() {
        val (_, e) = newEngine(at(2026, 6, 10, 9))
        val s = e.applyJokerToday(AppState(streak = 3, lastSuccessDate = LocalDate.of(2026, 6, 9), importedJokers = 2,
            importedJokersDate = at(2026, 6, 9, 9), windowStartMin = 19 * 60 + 30, cleanRunMarker = "")).state
        val text = BackupCodec.encodeBackup(s, zone)
        val back = BackupCodec.decodeBackup(text, zone)
        assertEquals(s.copy(onboardingDone = true), back)

        val rnState = """{"history":[{"id":1717000000000,"start":"2026-06-08T16:00:00.000Z","end":"2026-06-09T08:30:00.000Z","duration":59400000,"targetReached":true,"type":"fast"}],
            "streak":120,"lastSuccessDate":"2026-06-09","jokerBatches":[{"id":"a","amount":1,"earnedDate":"2026-06-01","windowDays":null,"reason":"base"}],
            "importedJokers":40,"importedJokersDate":"2026-03-09T10:00:00.000Z","importedJokersSpent":5,"windowStart":1781028000000,
            "vacationsUsedThisYear":["2026-02-01T00:00:00.000Z",{"start":"2026-04-01T00:00:00.000Z","days":10}],"targetHours":16}"""
        val dump = """{"fastingState_apk_v1": ${kotlinx.serialization.json.JsonPrimitive(rnState)}, "collapsedSections": "{}"}"""
        val rn = BackupCodec.decodeBackup(dump, zone)
        assertEquals(120, rn.streak)
        assertEquals(1, rn.history.size)
        assertEquals("1717000000000", rn.history[0].id)
        assertEquals(2, rn.vacationsUsed.size)
        assertEquals(7, rn.vacationsUsed[0].days)
        assertNotNull(rn.importedJokersDate)
    }

    @Test fun reportCircularMeanAcrossMidnight() {
        assertEquals(0, Stats.circularMean(listOf(23 * 60 + 30, 30)))
        assertEquals(-60, Stats.circularDiff(23 * 60, 0))
    }

    @Test fun extendedStats() {
        val (c, e) = newEngine(at(2026, 6, 1, 8))
        var s = AppState(targetHours = 16)
        // 10 Tage: 8 erfolgreich (Start 20:00 ± wenig), Tag 5 und 9 verfehlt
        for (i in 1..10) {
            val end = LocalDate.of(2026, 6, i).atTime(12, 0).atZone(zone).toInstant()
            val hours = if (i == 5 || i == 9) 12.0 else 16.5
            c.instant = end.plusSeconds(60)
            s = e.addEntry(s, end.minus(Duration.ofMinutes((hours * 60).toLong())), end, null, skipJokerPrompt = true).state
        }
        val st = Stats(e, zone)
        val ov = st.overview(s)
        assertEquals(10, ov.totalFasts)
        assertEquals(8, ov.successCount)
        assertEquals(80, ov.successRate)
        assertNotNull(ov.consistency)
        assertTrue("Konsistenz bei 19:30/00:00-Starts", ov.consistency!! in 0..100)
        assertNotNull(ov.quality)
        assertEquals(4, ov.weekTrend.size)
        assertEquals(6, ov.monthlyTrend.size)
        assertEquals(80, ov.monthlyTrend.last().rate)
        assertEquals(4, ov.longestRun!!.length) // 1.–4.6.
        assertEquals(LocalDate.of(2026, 6, 10), ov.prDate)
        val series = st.jokerBalanceSeries(s, 2, 2)
        assertEquals(5, series.size)
        assertTrue(series[2].isCurrent)
        assertEquals(e.totalJokers(s), series[2].total)
    }

    @Test fun consistencyIsCircular() {
        val (c, e) = newEngine(at(2026, 6, 20, 12))
        val st = Stats(e, zone)
        fun f(d: Int, h: Int, m: Int): FastEntry {
            val start = LocalDateTime.of(2026, 6, d, h, m).atZone(zone).toInstant()
            return FastEntry("x$d", start, start.plus(Duration.ofHours(16)), 16 * 3_600_000L, true, EntryType.FAST)
        }
        // 23:30, 00:30, 00:00 → praktisch gleiche Uhrzeit, muss hoch bewertet werden
        val score = st.consistencyScore(listOf(f(1, 23, 30), f(3, 0, 30), f(4, 0, 0)))!!
        assertTrue("score=$score", score >= 80)
        c.instant = c.instant
    }

    @Test fun importDecayEventsSumToDecay() {
        val (_, e) = newEngine(at(2026, 7, 1, 12))
        val s = AppState(importedJokers = 52, importedJokersDate = at(2026, 1, 1, 12))
        val ev = Stats(e, zone).importDecayEvents(s)
        val decayed = 52 - JokerRules.importRemaining(52, s.importedJokersDate, 0, e.now())
        assertTrue(ev.isNotEmpty())
        assertTrue("sum=${ev.sumOf { -it.amount }} decayed=$decayed", kotlin.math.abs(ev.sumOf { -it.amount } - decayed) <= ev.size)
    }

    @Test fun healthPlanMatchesOmniHealthContract() {
        val now = at(2026, 12, 7, 20)
        fun inst(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, d, h, m).atZone(zone).toInstant()
        val s = AppState(
            history = listOf(
                FastEntry("f2", inst(5, 17, 30), inst(6, 9, 46), 0, true, EntryType.FAST),
                FastEntry("f1", inst(4, 16, 57), inst(5, 9, 11), 0, true, EntryType.FAST),
                FastEntry("j1", inst(3, 23, 59), inst(3, 23, 59), 0, true, EntryType.JOKER),
                FastEntry("v1", inst(2, 12, 0), inst(2, 12, 0), 0, true, EntryType.VACATION),
            ),
            isFasting = true, startTime = inst(7, 18, 34),
        )
        val plan = HealthPlan.build(s, now, zone)
        assertEquals("Fastenstart", plan["fasten_meal_d_2026-12-05"]?.name)
        assertEquals(inst(5, 17, 30).toEpochMilli(), plan["fasten_meal_d_2026-12-05"]?.endMs)
        assertEquals("Fastenende", plan["fasten_end_d_2026-12-06"]?.name)
        assertEquals(inst(6, 9, 46).toEpochMilli(), plan["fasten_end_d_2026-12-06"]?.endMs)
        assertEquals("Joker", plan["fasten_joker_d_2026-12-03"]?.name)
        assertEquals(inst(3, 12, 0).toEpochMilli(), plan["fasten_joker_d_2026-12-03"]?.endMs)
        assertEquals(inst(7, 18, 34).toEpochMilli(), plan["fasten_meal_d_2026-12-07"]?.endMs) // laufendes Fasten
        assertTrue(plan.keys.none { it.contains("2026-12-02") }) // Urlaub nicht
        assertEquals(LocalDate.of(2026, 12, 6), HealthPlan.dayOf("fasten_end_d_2026-12-06"))
    }

    @Test fun weekdayGoalsFollowStartDay() {
        val (c, e) = newEngine(at(2026, 6, 1, 8)) // Montag
        val tue = List(7) { if (it == 1) 14 else 16 } // Dienstag 14 h, sonst 16 h
        var s = AppState(targetHours = 16, weekdayGoalsEnabled = true, weekdayTargets = tue)
        // Start Di 19:30 → Ende Mi 10:00 = 14,5 h ≥ Dienstagsziel 14 h
        var r = fastDay(c, e, s, LocalDate.of(2026, 6, 3), 14.5)
        assertTrue(r.state.history.first().targetReached)
        assertEquals(1, r.state.streak)
        s = r.state
        // Start Mi 19:30 → 14,5 h < Mittwochsziel 16 h (1,5 h zu kurz) → verfehlt, Event trägt das Tagesziel
        r = fastDay(c, e, s, LocalDate.of(2026, 6, 4), 14.5)
        assertFalse(r.state.history.first().targetReached)
        val ev = r.events.firstOrNull { it is EngineEvent.GoalMissed || it is EngineEvent.GoalMissedOfferJoker || it is EngineEvent.StreakEnded }
        val tgt = when (ev) { is EngineEvent.GoalMissed -> ev.target; is EngineEvent.GoalMissedOfferJoker -> ev.target; is EngineEvent.StreakEnded -> ev.target; else -> -1 }
        assertEquals(16, tgt)
        // Ausgeschaltet → allgemeines Ziel gilt wieder
        assertEquals(16, s.copy(weekdayGoalsEnabled = false).targetOn(java.time.DayOfWeek.TUESDAY))
        assertEquals(14, s.targetOn(java.time.DayOfWeek.TUESDAY))
        // Codec-Rundreise
        val back = de.fasten.tracker.v4.data.BackupCodec.decodeStateString(de.fasten.tracker.v4.data.BackupCodec.encodeStateString(s, zone), zone)
        assertTrue(back.weekdayGoalsEnabled); assertEquals(tue, back.weekdayTargets)
    }

    @Test fun weekdayGoalsHaveTwelveHourMinimum() {
        // Auch manipulierte oder alte Werte unter 12 h greifen nie
        val s = AppState(targetHours = 16, weekdayGoalsEnabled = true, weekdayTargets = List(7) { 8 })
        assertEquals(WEEKDAY_TARGET_MIN, s.targetOn(java.time.DayOfWeek.MONDAY))
        // Backup mit zu kleinen Werten wird beim Laden angehoben
        val json = de.fasten.tracker.v4.data.BackupCodec.encodeStateString(s, zone)
        val back = de.fasten.tracker.v4.data.BackupCodec.decodeStateString(json, zone)
        assertEquals(List(7) { WEEKDAY_TARGET_MIN }, back.weekdayTargets)
        // Allgemeines Ziel bleibt davon unberührt
        assertEquals(10, s.copy(targetHours = 10, weekdayGoalsEnabled = false).targetOn(java.time.DayOfWeek.MONDAY))
    }

    @Test fun jokerChartReachesBackToFirstData() {
        val (c, e) = newEngine(at(2026, 6, 1, 8)) // Montag
        val stats = Stats(e, zone)
        // Ohne Daten: Mindestumfang
        assertEquals(3, stats.balanceWeeksBack(AppState()))
        // Erstes Fasten 20 Wochen zurück → 20 Wochen
        val start = at(2026, 6, 1, 8).minus(java.time.Duration.ofDays(20 * 7L))
        val s = AppState(history = listOf(FastEntry(id = "x", start = start, end = start.plus(java.time.Duration.ofHours(16)),
            durationMs = 16 * 3_600_000L, targetReached = true, type = EntryType.FAST)))
        assertEquals(20, stats.balanceWeeksBack(s))
        assertEquals(21, stats.jokerBalanceSeries(s, weeksBack = 20, weeksAhead = 0).size)
    }

    @Test fun jokersCountedByStartDay() {
        val (_, e) = newEngine(at(2026, 6, 1, 8))
        val st = Stats(e, zone)
        fun joker(y: Int, m: Int, d: Int, h: Int) = at(y, m, d, h).let { FastEntry("j$d$h", it, it, 0, true, EntryType.JOKER) }
        // Mi 3.6. morgens eingelöst → Fasten begann Di; Do 4.6. 23:59 (Lücke nachgetragen) → Mi; Mo 1.6. → So
        val counts = st.jokersByStartDay(listOf(joker(2026, 6, 3, 9), joker(2026, 6, 10, 9), joker(2026, 6, 4, 23), joker(2026, 6, 1, 9)))
        assertEquals(listOf(0, 2, 1, 0, 0, 0, 1), counts)
    }

    @Test fun weekdaySuccessCountsJokersAsMissed() {
        val (_, e) = newEngine(at(2026, 6, 1, 8))
        val st = Stats(e, zone)
        fun fast(d: Int, ok: Boolean, grace: Boolean = false): FastEntry {
            val start = at(2026, 6, d, 19) // Abendstart
            return FastEntry("f$d", start, start.plus(java.time.Duration.ofHours(15)), 15 * 3_600_000L, ok, EntryType.FAST, usedGrace = grace)
        }
        val joker = at(2026, 6, 10, 9).let { FastEntry("j", it, it, 0, true, EntryType.JOKER) } // Fastentag Mi → Start Di
        // Dienstage (2., 9.): ein Erfolg, ein Gnadenfrist-Erfolg, plus ein Joker → 2 von 3
        val s = AppState(history = listOf(fast(2, true), fast(9, false, grace = true), joker, fast(3, false)))
        val tue = st.overview(s).weekday.first { it.day == java.time.DayOfWeek.TUESDAY }
        assertEquals(67, tue.successRate); assertEquals(3, tue.count)
        // Mittwoch 3.: verfehlt → 0 %
        assertEquals(0, st.overview(s).weekday.first { it.day == java.time.DayOfWeek.WEDNESDAY }.successRate)
    }

    // ---------------------------------------------------------------- Serie: Lücken, Nachträge, Urlaub

    private fun day(d: Int): LocalDate = LocalDate.of(2026, 6, d)
    private fun ok(d: Int): FastEntry = FastEntry("ok$d", at(2026, 6, d, 10).minus(Duration.ofHours(16)), at(2026, 6, d, 10), 16 * 3_600_000L, true, EntryType.FAST)

    /** Serie 100, letzter Erfolg am 10.6. */
    private fun run100() = AppState(
        streak = 100, weeksClean = 100, longestStreak = 100, lastSuccessDate = day(10), history = listOf(ok(10), ok(9), ok(8)),
        jokerBatches = listOf(JokerBatch("j", 5, day(1), null, "base")), cleanRunMarker = "", lastAnniversaryYear = 2026,
    )

    @Test fun plannedOrCanceledVacationDoesNotProtectStreak() {
        val (_, e) = newEngine(at(2026, 6, 12, 9))
        val planned = run100().copy(vacationMode = true, vacationStart = at(2026, 8, 1, 8), vacationEnd = at(2026, 8, 10, 8))
        assertEquals(0, e.onAppOpen(planned).state.streak)
        assertEquals(0, e.onAppOpen(e.endVacation(planned).first).state.streak)
    }

    @Test fun missedDaysAfterVacationBreakStreakOnFirstOpen() {
        val (c, e) = newEngine(at(2026, 6, 16, 9))
        val s = run100().copy(vacationMode = true, vacationStart = at(2026, 6, 11, 8), vacationEnd = at(2026, 6, 15, 20))
        assertEquals(105, e.onAppOpen(s).state.streak) // Tag nach dem Urlaub: noch alles gut
        c.instant = at(2026, 6, 20, 9)
        assertEquals(0, e.onAppOpen(s).state.streak)
    }

    @Test fun jokerOrLateEntryRescuesMissedDay() {
        val (c, e) = newEngine(at(2026, 6, 12, 9))
        val broken = e.onAppOpen(run100()).state
        assertEquals(0, broken.streak)
        val joker = e.applyJokerToday(broken).state
        assertEquals(101, joker.streak); assertEquals(day(11), joker.lastSuccessDate)
        assertEquals(101, e.addEntry(broken, ok(11).start, ok(11).end, null).state.streak)
        // auch wenn der heutige Erfolg schon eingetragen ist
        c.instant = at(2026, 6, 12, 11)
        val today = e.addEntry(broken, ok(12).start, ok(12).end, null).state
        assertEquals(1, today.streak)
        val rescued = e.addEntry(today, ok(11).start, ok(11).end, null).state
        assertEquals(102, rescued.streak); assertEquals(day(12), rescued.lastSuccessDate)
        // läuft die neue Serie schon länger, wird die alte nicht mehr angehängt
        c.instant = at(2026, 6, 20, 11)
        val later = broken.copy(streak = 9, lastSuccessDate = day(20), history = (12..20).map { ok(it) }.reversed() + broken.history)
        assertEquals(10, e.addEntry(later, ok(11).start, ok(11).end, null).state.streak)
    }

    @Test fun lateEntryForCountedDayChangesNothing() {
        val (_, e) = newEngine(at(2026, 6, 10, 20))
        val s = e.addEntry(run100(), at(2026, 6, 8, 17), at(2026, 6, 9, 11), null).state
        assertEquals(100, s.streak); assertEquals(day(10), s.lastSuccessDate)
    }

    @Test fun queuedJokerCountsWithoutOpeningTheApp() {
        val (c, e) = newEngine(at(2026, 6, 10, 12))
        val queued = e.queueJokerTomorrow(run100())
        c.instant = at(2026, 6, 12, 9)
        val s = e.onAppOpen(queued).state
        assertEquals(101, s.streak); assertEquals(4, e.totalJokers(s)); assertEquals(null, s.pendingJokerDate)
    }

    @Test fun correctedStreakSurvivesNextMorning() {
        val (c, e) = newEngine(at(2026, 6, 10, 20))
        val s = e.correctStreak(run100(), 120)
        c.instant = at(2026, 6, 11, 8)
        assertEquals(120, e.onAppOpen(s).state.streak)
    }

    @Test fun jokerForPastFastKeepsRunningFast() {
        val (_, e) = newEngine(at(2026, 6, 10, 20))
        val s = e.redeemJokerForEnd(run100().copy(isFasting = true, startTime = at(2026, 6, 10, 18)), at(2026, 6, 5, 10), 12 * 3_600_000L).state
        assertTrue(s.isFasting)
        assertEquals(day(5), e.dateOf(s.history.single { it.type == EntryType.JOKER }.end))
    }

    @Test fun vacationQuotaBelongsToStartYear() {
        val (_, e) = newEngine(at(2026, 12, 31, 19))
        val s = AppState(vacationsUsed = List(5) { VacationUse(at(2026, 1 + it, 5, 0), 8) })
        assertTrue(e.planVacation(s, at(2026, 12, 31, 20), at(2027, 1, 7, 8)) is FastingEngine.VacationResult.YearLimit)
        assertTrue(e.planVacation(s, at(2027, 2, 1, 8), at(2027, 2, 8, 8)) is FastingEngine.VacationResult.Ok)
    }

    @Test fun deletingGraceEntryReleasesGrace() {
        val (_, e) = newEngine(at(2026, 6, 10, 20))
        val s = e.addEntry(run100().copy(streak = 99, lastSuccessDate = day(9), history = listOf(ok(9))), at(2026, 6, 9, 18), at(2026, 6, 10, 9, 20), null).state
        assertTrue(e.graceUsedThisWeek(s))
        assertFalse(e.graceUsedThisWeek(e.deleteEntry(s, s.history.first { it.usedGrace }.id).state))
    }

    @Test fun extraFastOnCountedDayHasNoConsequences() {
        val (_, e) = newEngine(at(2026, 6, 10, 20))
        for (start in listOf(at(2026, 6, 10, 15), at(2026, 6, 10, 4, 30))) { // klar verfehlt / knapp verfehlt
            val r = e.endFast(run100().copy(isFasting = true, startTime = start))
            assertEquals(1, r.events.size); assertTrue(r.events[0] is EngineEvent.ExtraFastMissed)
            assertEquals(100, r.state.streak); assertFalse(e.graceUsedThisWeek(r.state))
        }
    }

    @Test fun manualEntriesAreChecked() {
        val (_, e) = newEngine(at(2026, 6, 10, 20))
        val s = run100().copy(isFasting = true, startTime = at(2026, 6, 10, 18))
        assertEquals(FastingEngine.EntryProblem.ORDER, e.checkEntry(s, null, at(2026, 6, 5, 10), at(2026, 6, 5, 9)))
        assertEquals(FastingEngine.EntryProblem.FUTURE, e.checkEntry(s, null, at(2026, 6, 10, 19), at(2026, 6, 10, 21)))
        assertEquals(FastingEngine.EntryProblem.OVERLAP, e.checkEntry(s, null, at(2026, 6, 9, 9), at(2026, 6, 9, 12)))
        assertEquals(FastingEngine.EntryProblem.OVERLAP, e.checkEntry(s, null, at(2026, 6, 10, 12), at(2026, 6, 10, 19)))
        assertEquals(FastingEngine.EntryProblem.LONG, e.checkEntry(s, null, at(2026, 6, 4, 10), at(2026, 6, 5, 18)))
        assertEquals(null, e.checkEntry(s, null, at(2026, 6, 9, 10), at(2026, 6, 9, 18))) // grenzt genau an
        assertEquals(null, e.checkEntry(s, "ok9", at(2026, 6, 8, 19), at(2026, 6, 9, 10))) // sich selbst bearbeiten
    }

    @Test fun correctingRecordEntryCorrectsRecord() {
        val (_, e) = newEngine(at(2026, 6, 10, 20))
        val wrong = e.addEntry(run100().copy(longestFastMs = 16 * 3_600_000L), at(2026, 6, 3, 10), at(2026, 6, 5, 10), null).state
        assertEquals(48 * 3_600_000L, wrong.longestFastMs)
        val id = wrong.history.first { it.durationMs == 48 * 3_600_000L }.id
        assertEquals(17 * 3_600_000L, e.addEntry(wrong, at(2026, 6, 4, 17), at(2026, 6, 5, 10), id).state.longestFastMs)
        assertEquals(16 * 3_600_000L, e.deleteEntry(wrong, id).state.longestFastMs)
    }

    @Test fun monthOverviewSeparatesJokerAndVacation() {
        val (_, e) = newEngine(at(2026, 6, 8, 7))
        fun mark(d: Int, type: EntryType) = at(2026, 6, d, 12).let { FastEntry("$type$d", it, it, 0, true, type) }
        val may = ok(1).copy(id = "may", start = at(2026, 5, 30, 18), end = at(2026, 5, 31, 10))
        val grace = ok(2).copy(targetReached = false, usedGrace = true)
        val fail = ok(5).copy(targetReached = false)
        val m = Stats(e, zone).monthOverview(AppState(history = listOf(may, ok(1), grace, mark(3, EntryType.JOKER), mark(4, EntryType.VACATION), fail)), day(8))
        // 1.–7.: 2 Erfolge, Joker, Urlaub, Abbruch, 2 Tage ohne Eintrag; der 8. ist noch offen
        assertEquals(Stats.MonthOverview(success = 2, fail = 1, notTracked = 2, trackableDays = 6, jokers = 1, vacation = 1), m)
    }
}
