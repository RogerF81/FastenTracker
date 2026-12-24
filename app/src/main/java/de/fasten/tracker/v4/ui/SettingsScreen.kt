package de.fasten.tracker.v4.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fasten.tracker.v4.BuildConfig
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.FastingEngine
import de.fasten.tracker.v4.ui.theme.FtColors
import java.time.Instant
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextAlign
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MAX
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MIN
import de.fasten.tracker.v4.domain.targetOn

@Composable
fun SettingsScreen(
    vm: AppViewModel,
    s: AppState,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onEnableHealth: () -> Unit,
    onPickBackupFolder: () -> Unit,
) {
    val backupFolder by vm.backupFolder.collectAsState()
    var showVacation by remember { mutableStateOf(false) }
    var showCorrection by remember { mutableStateOf(false) }
    var showJokerInfo by remember { mutableStateOf(false) }
    val engine = vm.engine

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr(R.string.settingsTitle), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
            Text("v${BuildConfig.VERSION_NAME}", color = FtColors.Muted, fontSize = 12.sp)
        }

        // --- Ziel
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.settingsGoal))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr(R.string.settingsHoursPerSession), color = FtColors.Text)
                    Text(tr(R.string.settingsCycle, "fast" to s.targetHours, "eat" to 24 - s.targetHours), color = FtColors.Muted, fontSize = 12.sp)
                }
                FilledTonalIconButton(onClick = { vm.setTarget(s.targetHours - 1) }) { Icon(Icons.Outlined.Remove, "-") }
                Text("${s.targetHours}h", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 12.dp), color = FtColors.Text)
                FilledTonalIconButton(onClick = { vm.setTarget(s.targetHours + 1) }) { Icon(Icons.Outlined.Add, "+") }
            }
            if (s.weekdayGoalsEnabled) Text(tr(R.string.weekdayGoalsDefaultHint), color = FtColors.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            SwitchRow(tr(R.string.weekdayGoalsTitle), s.weekdayGoalsEnabled, vm::setWeekdayGoalsEnabled)
            Text(tr(R.string.weekdayGoalsHint), color = FtColors.Muted, fontSize = 12.sp)
            AnimatedVisibility(s.weekdayGoalsEnabled) {
                Column(Modifier.padding(top = 8.dp)) {
                    val today = engine.today().dayOfWeek
                    java.time.DayOfWeek.entries.forEach { day ->
                        val h = s.targetOn(day)
                        val isToday = day == today
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                day.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()),
                                color = if (isToday) FtColors.Orange else FtColors.Text,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.weight(1f),
                            )
                            Text("$h:${24 - h}", color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
                            FilledTonalIconButton(onClick = { vm.setWeekdayTarget(day, h - 1) }, enabled = h > WEEKDAY_TARGET_MIN, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Remove, "-") }
                            Text("${h}h", fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.width(44.dp), color = FtColors.Text)
                            FilledTonalIconButton(onClick = { vm.setWeekdayTarget(day, h + 1) }, enabled = h < WEEKDAY_TARGET_MAX, modifier = Modifier.size(36.dp)) { Icon(Icons.Outlined.Add, "+") }
                        }
                    }
                }
            }
        }

        // --- Zeitplan
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.settingsSchedule))
            SwitchRow(tr(R.string.settingsUseFixed), s.useFixedWindow, { v -> vm.update { it.copy(useFixedWindow = v) } })
            TimeOfDayRow(tr(R.string.settingsStart), s.windowStartMin, { v -> vm.update { it.copy(windowStartMin = v) } }, s.useFixedWindow)
            TimeOfDayRow(tr(R.string.settingsEnd), s.windowEndMin, { v -> vm.update { it.copy(windowEndMin = v) } }, s.useFixedWindow)
        }

        // --- Erinnerungen
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.settingsReminders))
            SwitchRow(tr(R.string.settingsPre60), s.notifyPre60, { v -> vm.update { it.copy(notifyPre60 = v) } })
            SwitchRow(tr(R.string.settingsPre30), s.notifyPre30, { v -> vm.update { it.copy(notifyPre30 = v) } })
            SwitchRow(tr(R.string.settingsExact), s.notifyExact, { v -> vm.update { it.copy(notifyExact = v) } })
            SwitchRow(tr(R.string.settingsCountdown), s.countdownEnabled, { v -> vm.update { it.copy(countdownEnabled = v) } })
            Text(tr(R.string.settingsCountdownHint), color = FtColors.Muted, fontSize = 12.sp)
            // Wie in 3.x: zwei breite, getönte Knöpfe untereinander (kein abgeschnittener Text)
            TintedButton(tr(R.string.settingsTestNotif), Icons.Outlined.Bolt, FtColors.Orange, vm::sendTestNotification)
            TintedButton(tr(R.string.settingsDiag), Icons.Outlined.Info, Color(0xFF60A5FA), vm::diagnosis)
        }

        // --- Urlaub
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.settingsVacation))
            val vs = s.vacationStart
            val ve = s.vacationEnd
            if (s.vacationMode && vs != null) {
                Text(
                    if (engine.isVacationActive(s)) tr(R.string.settingsVacationActive, "date" to (ve?.let { Fmt.date(it) } ?: "–"))
                    else tr(R.string.settingsVacationPlanned, "start" to Fmt.date(vs), "end" to (ve?.let { Fmt.date(it) } ?: "–")),
                    color = FtColors.Cyan,
                )
            }
            Text(
                tr(R.string.settingsVacationLimit, "year" to engine.today().year, "used" to engine.vacationDaysThisYear(s)) +
                    " · ${engine.countedVacationsThisYear(s).size}/${FastingEngine.MAX_VACATIONS_PER_YEAR}",
                color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (s.vacationMode) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { showVacation = true }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(R.string.settingsVacationBtnEdit)) }
                    OutlinedButton(onClick = vm::endVacationPressed, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(R.string.settingsVacationBtnCancel)) }
                }
            } else {
                FilledTonalButton(onClick = { showVacation = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(tr(R.string.settingsVacationBtnPlan)) }
            }
        }

        // --- Health Connect
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.hcTitle))
            Text(tr(R.string.hcInfo), color = FtColors.SubText, fontSize = 13.sp)
            SwitchRow(tr(R.string.hcToggle), s.hcSyncEnabled, { v -> if (v) onEnableHealth() else vm.setHealthSync(false) })
        }

        // --- Datensicherung
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.settingsBackupTitle))
            Text(tr(R.string.backupShareInfo), color = FtColors.SubText, fontSize = 13.sp)
            Text(tr(R.string.backupRestoreHint), color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Button(onClick = onExport, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(tr(R.string.btnExportShareFull)) }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(tr(R.string.btnPickBackup)) }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = FtColors.Border)

            // Automatisch sichern: Ordner einmal wählen, danach schreibt die App selbst
            Text(tr(R.string.autoBackupTitle), color = FtColors.Text, fontWeight = FontWeight.Bold)
            Text(
                backupFolder?.let { tr(R.string.autoBackupFolder, "folder" to it) } ?: tr(R.string.autoBackupNoFolder),
                color = if (backupFolder != null) FtColors.Green else FtColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp),
            )
            vm.lastAutoBackup()?.let { Text(tr(R.string.autoBackupLast, "date" to Fmt.dateTime(it)), color = FtColors.Muted, fontSize = 12.sp) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onPickBackupFolder, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(tr(if (backupFolder == null) R.string.autoBackupPick else R.string.autoBackupChange))
                }
                if (backupFolder != null) TextButton(onClick = { vm.setBackupFolder(null) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(tr(R.string.autoBackupRemove), color = FtColors.Muted)
                }
            }
            Spacer(Modifier.height(8.dp))
            SwitchRow(tr(R.string.autoBackupSchedule), s.backupReminderEnabled, { v -> vm.update { it.copy(backupReminderEnabled = v) } })
            if (s.backupReminderEnabled) {
                val days = tr(R.string.weekdaysShort).split(",")
                // Anzeige Mo–So, gespeichert wie JS getDay() (0 = Sonntag)
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 2, 3, 4, 5, 6, 0).forEach { d ->
                        val sel = s.backupDay == d
                        if (sel) Button(onClick = {}, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(days.getOrElse(d) { "?" }, fontSize = 12.sp) }
                        else OutlinedButton(onClick = { vm.update { it.copy(backupDay = d) } }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) { Text(days.getOrElse(d) { "?" }, fontSize = 12.sp) }
                    }
                }
                TimeOfDayRow(tr(R.string.timeLabel), s.backupHour * 60 + s.backupMinute, { v -> vm.update { it.copy(backupHour = v / 60, backupMinute = v % 60) } })
                val day = tr(R.string.weekdaysLong).split(",").getOrElse(s.backupDay) { "?" }
                val time = Fmt.minutes(s.backupHour * 60 + s.backupMinute)
                Text(
                    backupFolder?.let { tr(R.string.autoBackupScheduleInfo, "day" to day, "time" to time, "folder" to it, "keep" to de.fasten.tracker.v4.platform.AutoBackup.KEEP) }
                        ?: tr(R.string.autoExportReminder, "day" to day, "time" to time),
                    color = FtColors.Muted, fontSize = 12.sp,
                )
            }
        }

        // --- Migration / Korrektur
        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth()) {
            CardTitle(tr(R.string.settingsMigration))
            if (!s.migrationDone) {
                MigrationForm(vm, s)
            }
            OutlinedButton(onClick = { showCorrection = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) { Text(tr(R.string.streakCorrectionBtn)) }
        }

        Spacer(Modifier.height(16.dp))
        FtCard(Modifier.fillMaxWidth(), onClick = { showJokerInfo = true }) {
            Text("🎟️ " + tr(R.string.jokerInfoTitle1) + " " + tr(R.string.jokerInfoTitle2), color = FtColors.Orange, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("FastenTracker ${BuildConfig.VERSION_NAME}", color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showVacation) VacationDialog(
        vm,
        currentStart = s.vacationStart.takeIf { s.vacationMode },
        currentEnd = s.vacationEnd.takeIf { s.vacationMode },
        running = engine.isVacationStarted(s),
    ) { showVacation = false }
    if (showCorrection) StreakCorrectionDialog(vm) { showCorrection = false }
    if (showJokerInfo) JokerInfoDialog(vm, s) { showJokerInfo = false }
}

@Composable
private fun MigrationForm(vm: AppViewModel, s: AppState) {
    var streak by remember { mutableStateOf(if (s.streak > 0) s.streak.toString() else "") }
    var jokers by remember { mutableStateOf("") }
    Text(tr(R.string.settingsMigrationInfo), color = FtColors.SubText, fontSize = 13.sp)
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(streak, { streak = it.filter(Char::isDigit) }, label = { Text(tr(R.string.settingsStreak)) }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedTextField(jokers, { jokers = it.filter(Char::isDigit) }, label = { Text(tr(R.string.settingsJokerTotal)) }, modifier = Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val st = streak.toIntOrNull(); val j = jokers.toIntOrNull() ?: 0
            if (st == null) vm.alert(vm.getApplication<android.app.Application>().getString(R.string.alertErrorTitle), vm.getApplication<android.app.Application>().getString(R.string.alertInvalidNumberMsg))
            else vm.applyMigration(st, j)
        }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(tr(R.string.btnSave)) }
        val ctx = vm.getApplication<android.app.Application>()
        OutlinedButton(onClick = {
            vm.alert(ctx.getString(R.string.alertLockTitle), ctx.getString(R.string.alertLockMsg), listOf(
                UiButton(ctx.getString(R.string.btnCancel), UiButton.Style.CANCEL),
                UiButton(ctx.getString(R.string.settingsLock), UiButton.Style.DESTRUCTIVE) { vm.lockMigration() },
            ))
        }, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr(R.string.settingsLock)) }
    }
}

@Composable
private fun VacationDialog(vm: AppViewModel, currentStart: Instant?, currentEnd: Instant?, running: Boolean, onClose: () -> Unit) {
    val today = LocalDate.now(Fmt.zone)
    var start by remember { mutableStateOf(currentStart ?: today.atTime(LocalTime.of(8, 0)).atZone(Fmt.zone).toInstant()) }
    var end by remember { mutableStateOf(currentEnd ?: today.plusDays(7).atTime(LocalTime.of(20, 0)).atZone(Fmt.zone).toInstant()) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(if (currentStart == null) R.string.vacationModalTitle else R.string.vacationEditTitle)) },
        text = {
            Column {
                Text(tr(R.string.vacationModalSub), color = FtColors.SubText, fontSize = 13.sp)
                if (running) Text("${tr(R.string.startTimeLabel)}: ${Fmt.date(start)} ${Fmt.time(start)}", color = FtColors.SubText, modifier = Modifier.padding(top = 8.dp))
                else DateTimeField(tr(R.string.startTimeLabel), start, { start = it })
                DateTimeField(tr(R.string.endTimeLabel), end, { end = it }, showNow = false)
                val days = Duration.between(start, end).toHours() / 24.0
                if (days > 0) Text("≈ ${Math.ceil(days).toInt()} ${tr(R.string.dayPlural)}", color = FtColors.Cyan, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = { if (vm.planVacation(start, end)) onClose() }) { Text(tr(if (currentStart == null) R.string.vacationModalStart else R.string.vacationEditSave)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(tr(R.string.btnCancel)) } },
    )
}

@Composable
private fun StreakCorrectionDialog(vm: AppViewModel, onClose: () -> Unit) {
    val (origin, suggested) = remember { vm.streakSuggestion() }
    var value by remember { mutableStateOf(suggested.toString()) }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(R.string.streakCorrectionTitle)) },
        text = {
            Column {
                if (origin != null) Text(tr(R.string.streakCorrectionCalc, "date" to Fmt.date(origin)) + " $suggested", color = FtColors.SubText)
                Text(tr(R.string.streakCorrectionHint), color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
                OutlinedTextField(value, { value = it.filter(Char::isDigit); error = false }, singleLine = true, isError = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (error) Text(tr(R.string.alertInvalidNumberMsg), color = FtColors.Red, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = value.toIntOrNull()
                if (v == null) error = true else { vm.correctStreak(v); onClose() }
            }) { Text(tr(R.string.btnSave)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr(R.string.btnCancel)) } },
    )
}


@Composable
private fun TintedButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 52.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = color.copy(alpha = 0.12f), contentColor = color),
    ) {
        Icon(icon, null, modifier = Modifier.padding(end = 8.dp))
        Text(label, fontWeight = FontWeight.Bold)
    }
}
