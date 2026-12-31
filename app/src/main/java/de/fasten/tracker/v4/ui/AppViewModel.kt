package de.fasten.tracker.v4.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.data.BackupCodec
import de.fasten.tracker.v4.data.LegacyImport
import de.fasten.tracker.v4.data.StateStore
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MAX
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MIN
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.BonusReason
import de.fasten.tracker.v4.domain.EngineEvent
import de.fasten.tracker.v4.domain.EngineResult
import de.fasten.tracker.v4.domain.EntryType
import de.fasten.tracker.v4.domain.FastingEngine
import de.fasten.tracker.v4.domain.JokerCheck
import de.fasten.tracker.v4.domain.Stats
import de.fasten.tracker.v4.platform.AutoBackup
import de.fasten.tracker.v4.platform.HealthSync
import de.fasten.tracker.v4.platform.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class Tab { HOME, STATS, HISTORY, SETTINGS }

data class UiButton(val label: String, val style: Style = Style.NORMAL, val action: () -> Unit = {}) {
    enum class Style { NORMAL, CANCEL, DESTRUCTIVE }
}

data class UiDialog(val title: String, val message: String, val buttons: List<UiButton>, val haptic: Boolean = false)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val zone: ZoneId get() = ZoneId.systemDefault()
    val engine = FastingEngine()
    val stats get() = Stats(engine, zone)
    private val store = StateStore(app)
    val health = HealthSync(app)

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _dialogs = MutableStateFlow<List<UiDialog>>(emptyList())
    val dialogs: StateFlow<List<UiDialog>> = _dialogs.asStateFlow()

    private val _tab = MutableStateFlow(Tab.HOME)
    val tab: StateFlow<Tab> = _tab.asStateFlow()

    /** Wird nach einem Tipp auf die Backup-Erinnerung gesetzt; die Activity öffnet dann den Speichern-Dialog. */
    private val _exportRequest = MutableStateFlow(0)
    val exportRequest: StateFlow<Int> = _exportRequest.asStateFlow()

    private var reminderKey: Any? = null

    /** Überlebt das Schließen der App – sonst ginge die letzte Änderung verloren, wenn man direkt danach beendet. */
    private val saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ------------------------------------------------------------------ Automatisches Backup
    private val _backupFolder = MutableStateFlow<String?>(null)
    val backupFolder: StateFlow<String?> = _backupFolder.asStateFlow()

    fun lastAutoBackup(): Instant? = AutoBackup.lastSuccess(ctx)

    /** Ordner wählen (oder mit null entfernen). Nach der Wahl wird sofort eine erste Sicherung geschrieben – das prüft zugleich die Freigabe. */
    fun setBackupFolder(uri: Uri?) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { AutoBackup.setFolder(ctx, uri) }.isSuccess && (uri == null || AutoBackup.write(ctx, _state.value, zone))
            }
            _backupFolder.value = withContext(Dispatchers.IO) { AutoBackup.folderName(ctx) }
            if (uri != null) {
                if (ok) alert(s(R.string.restoreSuccessTitle), s(R.string.autoBackupFirstOk, "folder" to (_backupFolder.value ?: "")))
                else alert(s(R.string.alertErrorTitle), s(R.string.autoBackupFailed))
            }
        }
    }

    init {
        viewModelScope.launch {
            _backupFolder.value = withContext(Dispatchers.IO) { AutoBackup.folderName(ctx) }
            val loadedState = withContext(Dispatchers.IO) { store.load(zone) }
            // Erster Start nach dem Update von 3.x: alte Daten automatisch übernehmen
            val legacy = if (loadedState == null) withContext(Dispatchers.IO) { LegacyImport.read(ctx, zone) } else null
            _state.value = when {
                loadedState != null -> loadedState
                legacy != null -> legacy.copy(onboardingDone = true).also { st -> withContext(Dispatchers.IO) { store.save(zone) { st } } }
                else -> AppState()
            }
            _loaded.value = true
            if (legacy != null) {
                alert(s(R.string.legacyImportTitle), s(R.string.legacyImportMsg, "entries" to legacy.history.size, "streak" to legacy.streak))
            }
            onResume()
        }
    }

    // ------------------------------------------------------------------ Zustand

    private fun commit(s: AppState) {
        val old = _state.value
        _state.value = s
        // Immer den neuesten Stand schreiben: parallele Aufträge können sich überholen
        saveScope.launch { store.save(zone) { _state.value } }
        val key = listOf(
            s.useFixedWindow, s.windowStartMin, s.windowEndMin, s.notifyPre60, s.notifyPre30, s.notifyExact,
            s.isFasting, s.startTime, s.targetHours, s.weekdayGoalsEnabled, s.weekdayTargets, s.isEating, s.eatingStartTime, s.vacationMode, s.vacationStart, s.vacationEnd,
            s.backupReminderEnabled, s.backupDay, s.backupHour, s.backupMinute, s.countdownEnabled,
        )
        if (key != reminderKey) {
            reminderKey = key
            saveScope.launch { runCatching { Reminders.rescheduleAll(ctx, _state.value, engine) } }
        }
        if (s.hcSyncEnabled && (old.history != s.history || old.startTime != s.startTime || old.isFasting != s.isFasting || !old.hcSyncEnabled)) {
            health.request(s)
        }
    }

    private fun applyResult(r: EngineResult, jokerUsedMsg: Int = R.string.alertJokerUsedStreak) {
        commit(r.state)
        r.events.forEach { showEvent(it, jokerUsedMsg) }
    }

    fun onResume() {
        if (!_loaded.value) return
        reminderKey = null // Fenster-Erinnerungen jeden Tag neu auffüllen
        applyResult(engine.onAppOpen(_state.value), R.string.alertJokerUsedStreak)
    }

    fun select(t: Tab) { _tab.value = t }

    fun handleOpenExtra(type: String?) {
        when (type) {
            Reminders.TYPE_REPORT -> _tab.value = Tab.STATS
            Reminders.TYPE_BACKUP -> _exportRequest.update { it + 1 }
        }
    }

    // ------------------------------------------------------------------ Dialoge

    fun dismissTop(then: () -> Unit = {}) {
        _dialogs.update { it.drop(1) }
        then()
    }

    fun alert(title: String, message: String, buttons: List<UiButton> = listOf(UiButton(s(R.string.btnOk))), haptic: Boolean = false) {
        _dialogs.update { it + UiDialog(title, message, buttons, haptic) }
    }

    private fun s(id: Int, vararg args: Pair<String, Any?>) = ctx.tr(id, *args)

    private fun hm(ms: Long): Array<Pair<String, Any?>> = arrayOf("h" to ms / 3_600_000, "m" to (ms % 3_600_000) / 60_000)

    private fun showEvent(e: EngineEvent, jokerUsedMsg: Int) {
        when (e) {
            is EngineEvent.GraceUsed -> alert(s(R.string.alertGraceTitle), s(R.string.alertGraceMsg, *hm(e.durationMs)), haptic = true)
            is EngineEvent.NearMissOfferJoker -> alert(
                s(R.string.alertNearMissJokerTitle), s(R.string.alertNearMissJokerMsg, *hm(e.durationMs)),
                listOf(
                    UiButton(s(R.string.btnNoProblem), UiButton.Style.CANCEL),
                    UiButton(s(R.string.alertJokerRedeem)) { redeemJoker(e.end, e.durationMs) },
                ),
            )
            is EngineEvent.NearMissNoJoker -> alert(s(R.string.alertNearMissTitle), s(R.string.alertNearMissMsg, *hm(e.durationMs)))
            is EngineEvent.GoalMissedOfferJoker -> alert(
                s(R.string.alertGoalNotReachedTitle), s(R.string.alertGoalNotReachedMsg, *hm(e.durationMs), "target" to e.target),
                listOf(
                    UiButton(s(R.string.btnNo), UiButton.Style.CANCEL),
                    UiButton(s(R.string.alertJokerRedeem)) { redeemJoker(e.end, e.durationMs) },
                ),
            )
            is EngineEvent.ExtraFastMissed -> alert(s(R.string.alertExtraFastTitle), s(R.string.alertExtraFastMsg, *hm(e.durationMs)))
            is EngineEvent.GoalMissed -> alert(s(R.string.alertPityTitle), s(R.string.alertPityMsg, "h" to e.durationMs / 3_600_000, "target" to e.target))
            is EngineEvent.StreakEnded -> alert(s(R.string.alertStreakEndedTitle), s(R.string.alertStreakEndedMsg, "h" to e.durationMs / 3_600_000, "target" to e.target))
            is EngineEvent.JokerEarnedBase -> alert(s(R.string.jokerEarnedTitle), s(R.string.jokerEarnedBase, "weeks" to e.weeks), haptic = true)
            is EngineEvent.JokerPersistence -> alert(s(R.string.jokerEarnedTitle), s(R.string.jokerPersistence90, "days" to e.days), haptic = true)
            is EngineEvent.Anniversary -> alert(
                s(R.string.annualBonusTitle),
                s(R.string.annualBonusMsg, "years" to e.years, "yearWord" to s(if (e.years > 1) R.string.yearPlural else R.string.yearSingular)),
                haptic = true,
            )
            is EngineEvent.Bonus -> alert(s(R.string.bonusTitle), e.reasons.joinToString("\n") { r ->
                when (r) {
                    is BonusReason.Record -> s(R.string.bonusRecord, "duration" to Fmt.hm(r.durationMs))
                    BonusReason.Overtime -> s(R.string.bonusOvertime)
                    is BonusReason.CleanRun -> s(R.string.bonusCleanRun, "count" to r.count)
                }
            }, haptic = true)
            is EngineEvent.JokersExpired -> alert(s(R.string.alertJokerExpiredTitle), s(R.string.alertJokerExpiredMsg, "count" to e.count, "total" to e.total))
            is EngineEvent.JokerUsed -> alert(s(R.string.alertJokerUsedTitle), s(jokerUsedMsg, "streak" to e.streak), haptic = true)
            is EngineEvent.FastClosedByVacation -> alert(
                s(R.string.vacationActiveTitle), s(if (e.counted) R.string.alertVacationFastCounted else R.string.alertVacationFastDropped),
            )
            EngineEvent.VacationEnded -> alert(s(R.string.alertVacationEndedTitle), s(R.string.alertVacationEndedMsg))
        }
    }

    // ------------------------------------------------------------------ Timer

    fun startFastPressed() {
        val st = _state.value
        if (engine.isVacationActive(st)) {
            alert(
                s(R.string.alertVacationAbortTitle), s(R.string.alertVacationFasting),
                listOf(
                    UiButton(s(R.string.btnKeepVacation), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnEndVacationFast), UiButton.Style.DESTRUCTIVE) {
                        commit(engine.startFast(engine.endVacation(_state.value).first))
                    },
                ),
            )
        } else if (st.isEating) {
            alert(
                s(R.string.alertEndEatingTitle), s(R.string.alertEndEatingMsg),
                listOf(
                    UiButton(s(R.string.btnKeepEating), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnEndAndFast), UiButton.Style.DESTRUCTIVE) { commit(engine.startFast(engine.endEating(_state.value))) },
                ),
            )
        } else {
            commit(engine.startFast(st))
        }
    }

    fun stopFastPressed() {
        val st = _state.value
        val start = st.startTime ?: return
        // Urlaub hat während der geöffneten App begonnen: Fasten endet zur Urlaubs-Startzeit
        val takeover = engine.vacationTakeover(st)
        if (takeover.state != st) return applyResult(takeover)
        val end = Instant.now()
        val durationMs = Duration.between(start, end).toMillis()
        if (engine.wouldSucceed(st, end)) {
            alert(
                s(R.string.alertEndFastTitle), s(R.string.alertEndFastMsg),
                listOf(
                    UiButton(s(R.string.btnContinueFasting), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnEnd), UiButton.Style.DESTRUCTIVE) { applyResult(engine.endFast(_state.value, end)) },
                ),
            )
        } else if (engine.isDayCounted(st, engine.dateOf(end))) {
            alert(
                s(R.string.alertEndFastTitle), s(R.string.alertEndExtraFastMsg),
                listOf(
                    UiButton(s(R.string.btnContinueFasting), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnEnd), UiButton.Style.DESTRUCTIVE) { applyResult(engine.endFast(_state.value, end)) },
                ),
            )
        } else if (engine.canOfferJoker(st)) {
            alert(
                s(R.string.alertTooEarlyTitle), s(R.string.alertTooEarlyJokerMsg),
                listOf(
                    UiButton(s(R.string.btnContinueFasting), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnResetStreak), UiButton.Style.DESTRUCTIVE) { applyResult(engine.endFast(_state.value, end, skipJokerPrompt = true)) },
                    UiButton(s(R.string.alertJokerRedeemPrefix)) { redeemJoker(end, durationMs) },
                ),
            )
        } else {
            alert(
                s(R.string.alertTooEarlyTitle), s(R.string.alertTooEarlyNoJokerMsg),
                listOf(
                    UiButton(s(R.string.btnContinueFasting), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnCancelReset), UiButton.Style.DESTRUCTIVE) { applyResult(engine.endFast(_state.value, end, skipJokerPrompt = true)) },
                ),
            )
        }
    }

    private fun redeemJoker(end: Instant, durationMs: Long) {
        applyResult(engine.redeemJokerForEnd(_state.value, end, durationMs), R.string.alertJokerUsedStreak)
    }

    fun startEatingManually() = commit(_state.value.copy(isEating = true, eatingStartTime = Instant.now()))

    fun setTarget(h: Int) = commit(_state.value.copy(targetHours = h.coerceIn(1, 23)))

    /** Wochentagsziele an/aus. Beim ersten Einschalten starten alle Tage mit dem bisherigen Ziel. */
    fun setWeekdayGoalsEnabled(on: Boolean) {
        val s = _state.value
        // Noch nie individuell eingestellt (alle Tage gleich) → mit dem bisherigen Ziel vorbelegen
        val fresh = s.weekdayTargets.size != 7 || s.weekdayTargets.distinct().size == 1
        commit(s.copy(weekdayGoalsEnabled = on, weekdayTargets = if (on && fresh) List(7) { s.targetHours.coerceIn(WEEKDAY_TARGET_MIN, WEEKDAY_TARGET_MAX) } else s.weekdayTargets))
    }

    /** Ziel für einen Wochentag setzen (Montag = 1 … Sonntag = 7). */
    fun setWeekdayTarget(day: java.time.DayOfWeek, h: Int) {
        val s = _state.value
        val list = (if (s.weekdayTargets.size == 7) s.weekdayTargets else List(7) { s.targetHours.coerceIn(WEEKDAY_TARGET_MIN, WEEKDAY_TARGET_MAX) }).toMutableList()
        list[day.value - 1] = h.coerceIn(WEEKDAY_TARGET_MIN, WEEKDAY_TARGET_MAX)
        commit(s.copy(weekdayTargets = list))
    }

    /** Ziel-Stepper auf Home: bei aktiven Wochentagszielen wird das heutige Tagesziel geändert. */
    fun setTodayTarget(h: Int) {
        val s = _state.value
        if (s.weekdayGoalsEnabled) setWeekdayTarget(engine.today().dayOfWeek, h) else setTarget(h)
    }

    /** Startzeit des laufenden Fastens bzw. der Essenszeit korrigieren (nicht in der Zukunft). */
    fun adjustRunningStart(t: Instant) {
        val st = _state.value
        val v = minOf(t, Instant.now())
        when {
            st.isFasting -> commit(engine.setStartTime(st, v))
            st.isEating -> commit(st.copy(eatingStartTime = v))
        }
    }

    fun useJokerPressed() {
        val st = _state.value
        when (engine.checkUseJoker(st)) {
            JokerCheck.NO_JOKERS -> alert(s(R.string.alertNoJokersTitle), s(R.string.alertNoJokersMsg))
            JokerCheck.LIMIT_REACHED -> alert(s(R.string.alertLimitReachedTitle), s(R.string.alertLimitReachedMsg))
            JokerCheck.ASK_TOMORROW -> alert(
                s(R.string.jokerQueueTitle), s(R.string.jokerQueueTomorrowMsg),
                listOf(
                    UiButton(s(R.string.btnCancel), UiButton.Style.CANCEL),
                    UiButton(s(R.string.btnYes)) {
                        commit(engine.queueJokerTomorrow(_state.value))
                        alert(s(R.string.alertQueuedTitle), s(R.string.alertQueuedMsg), haptic = true)
                    },
                ),
            )
            JokerCheck.ASK_TODAY -> alert(
                s(R.string.alertUseJokerTitle), s(if (st.isFasting) R.string.alertUseJokerFasting else R.string.alertUseJokerIdle),
                listOf(
                    UiButton(s(R.string.btnCancel), UiButton.Style.CANCEL),
                    UiButton(s(R.string.alertJokerUse)) { applyResult(engine.applyJokerToday(_state.value), R.string.alertJokerUsedToday) },
                ),
            )
        }
    }

    fun discardPendingJokerPressed() = alert(
        s(R.string.alertDiscardJokerTitle), s(R.string.alertDiscardJokerMsg),
        listOf(
            UiButton(s(R.string.btnKeep), UiButton.Style.CANCEL),
            UiButton(s(R.string.btnDiscard), UiButton.Style.DESTRUCTIVE) { commit(engine.discardPendingJoker(_state.value)) },
        ),
    )

    // ------------------------------------------------------------------ Verlauf

    /** Grund, warum ein Eintrag nicht gespeichert wurde; [canConfirm] = nach Rückfrage trotzdem möglich. */
    data class SaveProblem(val message: String, val canConfirm: Boolean)

    /** @return null bei Erfolg */
    fun saveEntry(id: String?, start: Instant, end: Instant, confirmed: Boolean): SaveProblem? {
        val problem = engine.checkEntry(_state.value, id, start, end)
        val msg = when (problem) {
            FastingEngine.EntryProblem.ORDER -> s(R.string.alertVacationEndAfterStart)
            FastingEngine.EntryProblem.FUTURE -> s(R.string.entryInFuture)
            FastingEngine.EntryProblem.OVERLAP -> s(R.string.entryOverlap)
            FastingEngine.EntryProblem.LONG -> if (confirmed) null else s(R.string.entryLong, *hm(Duration.between(start, end).toMillis()))
            null -> null
        }
        if (msg != null) return SaveProblem(msg, problem == FastingEngine.EntryProblem.LONG)
        applyResult(engine.addEntry(_state.value, start, end, id))
        return null
    }

    /** Hinweis mit „Rückgängig“ nach dem Löschen eines Eintrags. */
    data class UndoInfo(val message: String, val token: Long)

    private val _undo = MutableStateFlow<UndoInfo?>(null)
    val undo: StateFlow<UndoInfo?> = _undo.asStateFlow()
    private var undoSnapshot: Pair<AppState, AppState>? = null // (vorher, direkt nach dem Löschen)

    /** Löscht sofort und bietet „Rückgängig“ an, statt vorher nachzufragen. */
    fun deleteEntryPressed(id: String) {
        val before = _state.value
        val e = before.history.firstOrNull { it.id == id } ?: return
        applyResult(engine.deleteEntry(before, id))
        undoSnapshot = before to _state.value
        _undo.value = UndoInfo(s(if (e.type == EntryType.JOKER) R.string.undoJokerDeleted else R.string.undoEntryDeleted), System.nanoTime())
    }

    /** Stellt den Stand vor dem Löschen wieder her – nur, wenn seitdem nichts anderes geändert wurde. */
    fun undoDelete() {
        val (before, after) = undoSnapshot ?: return
        undoSnapshot = null
        if (_state.value == after) commit(before)
    }

    fun undoShown() { _undo.value = null }

    // ------------------------------------------------------------------ Einstellungen

    fun update(f: (AppState) -> AppState) = commit(f(_state.value))

    fun finishOnboarding() = commit(_state.value.copy(onboardingDone = true))

    fun applyMigration(streak: Int, jokers: Int) = commit(engine.applyMigration(_state.value, streak, jokers).copy(onboardingDone = true))

    fun lockMigration() = commit(_state.value.copy(migrationDone = true))

    fun correctStreak(v: Int) {
        commit(engine.correctStreak(_state.value, v))
        alert(s(R.string.alertCorrectedTitle), s(R.string.alertCorrectedMsg, "days" to v))
    }

    /** Vorschlag für die Streak-Korrektur: Tage seit fastingOriginDate bzw. erstem Eintrag. */
    fun streakSuggestion(): Pair<LocalDate?, Int> {
        val st = _state.value
        val origin = st.fastingOriginDate ?: engine.firstFastDate(st) ?: return null to st.streak
        return origin to java.time.temporal.ChronoUnit.DAYS.between(origin, engine.today()).toInt()
    }

    fun planVacation(start: Instant, end: Instant): Boolean {
        val editing = _state.value.vacationMode
        val result = if (editing) engine.editVacation(_state.value, start, end) else engine.planVacation(_state.value, start, end)
        val msg = when (val r = result) {
            is FastingEngine.VacationResult.Ok -> {
                val ns = r.state
                applyResult(engine.vacationTakeover(ns))
                val from = ns.vacationStart ?: start
                if (editing) alert(s(R.string.vacationChangedTitle), s(R.string.vacationChangedMsg, "start" to Fmt.date(from), "end" to Fmt.date(end)))
                else if (r.startsNow) alert(s(R.string.vacationStartedTitle), s(R.string.vacationProtectedUntil, "date" to Fmt.date(end)))
                else alert(s(R.string.vacationPlannedTitle), s(R.string.vacationPlannedFromTo, "start" to Fmt.date(start), "end" to Fmt.date(end)))
                return true
            }
            FastingEngine.VacationResult.EndInPast -> s(R.string.alertVacationEndInPast)
            FastingEngine.VacationResult.EndBeforeStart -> s(R.string.alertVacationEndAfterStart)
            FastingEngine.VacationResult.TooShort -> s(R.string.alertVacationMinSingle)
            FastingEngine.VacationResult.TooLong -> s(R.string.alertVacationMaxSingle)
            FastingEngine.VacationResult.YearLimit -> s(R.string.alertVacationYearLimit)
            is FastingEngine.VacationResult.DaysLeft -> s(R.string.alertVacationDaysLeft, "days" to r.days)
        }
        alert(s(R.string.alertLimitTitle), msg)
        return false
    }

    fun endVacationPressed() {
        val (ns, res) = engine.endVacation(_state.value)
        commit(ns)
        when (res) {
            FastingEngine.VacationEnd.Canceled -> alert(s(R.string.alertCanceledTitle), s(R.string.alertCanceledMsg))
            FastingEngine.VacationEnd.SameDay -> alert(s(R.string.alertAbortTitle), s(R.string.alertAbortMsg))
            is FastingEngine.VacationEnd.Ended -> alert(
                s(R.string.alertWelcomeBackTitle),
                s(if (res.days < FastingEngine.MIN_VACATION_DAYS) R.string.alertWelcomeBackShortMsg else R.string.alertWelcomeBackMsg, "days" to res.days),
            )
        }
    }

    fun sendTestNotification() {
        Reminders.show(ctx, 1, s(R.string.notifTestTitle), s(R.string.notifTestBody), Reminders.TYPE_REMINDER)
        if (Reminders.canPostNotifications(ctx)) alert(s(R.string.alertSentTitle), s(R.string.alertSentMsg))
        else alert(s(R.string.alertErrorTitle), s(R.string.notifPermissionMissing))
    }

    fun diagnosis() {
        val st = _state.value
        val yes = s(R.string.diagYes); val no = s(R.string.diagNo)
        val lines = buildString {
            appendLine("${s(R.string.diagPermission)}: ${if (Reminders.canPostNotifications(ctx)) yes else no}")
            appendLine("${s(R.string.diagExact)}: ${if (Reminders.canScheduleExact(ctx)) yes else no}")
            appendLine("${s(R.string.settingsUseFixed)}: ${if (st.useFixedWindow) yes else no}")
            appendLine("Fasten: ${if (st.isFasting) yes else no} · Essen: ${if (st.isEating) yes else no}")
            appendLine("Health Connect: ${if (health.isAvailable()) yes else no}")
            append("${s(R.string.diagAutoExport)} ${if (st.backupReminderEnabled) yes else no}")
        }
        alert(s(R.string.alertDiagTitle), lines)
    }

    fun setHealthSync(enabled: Boolean) = commit(_state.value.copy(hcSyncEnabled = enabled))

    // ------------------------------------------------------------------ Backup

    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(BackupCodec.encodeBackup(_state.value, zone).toByteArray()) }
                }
            }
            r.onSuccess { alert(s(R.string.restoreSuccessTitle), s(R.string.backupSaved)) }
                .onFailure { alert(s(R.string.alertErrorTitle), s(R.string.backupExportFailed, "msg" to it.message)) }
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                    BackupCodec.decodeBackup(text, zone)
                }
            }
            parsed.onFailure {
                alert(s(R.string.alertErrorTitle), if (it is BackupCodec.InvalidBackup) s(R.string.restoreInvalidFile) else s(R.string.restoreFailed, "msg" to it.message))
            }.onSuccess { restored ->
                alert(
                    s(R.string.restoreConfirmTitle), s(R.string.restoreConfirmMsg),
                    listOf(
                        UiButton(s(R.string.btnCancel), UiButton.Style.CANCEL),
                        UiButton(s(R.string.restoreBtn), UiButton.Style.DESTRUCTIVE) {
                            // HC-Einstellung des Geräts beibehalten (Berechtigung hängt am Gerät, nicht am Backup)
                            val keepHc = _state.value.hcSyncEnabled
                            reminderKey = null
                            commit(restored.copy(onboardingDone = true, hcSyncEnabled = keepHc))
                            applyResult(engine.onAppOpen(_state.value))
                            alert(s(R.string.restoreSuccessTitle), s(R.string.restoreSuccessMsg))
                        },
                    ),
                )
            }
        }
    }

    fun backupFileName(): String = "fastentracker_backup_${LocalDate.now()}.json"
}
