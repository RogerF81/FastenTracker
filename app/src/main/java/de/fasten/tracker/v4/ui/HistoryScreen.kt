package de.fasten.tracker.v4.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.EntryType
import de.fasten.tracker.v4.domain.FastEntry
import de.fasten.tracker.v4.domain.JokerRules
import de.fasten.tracker.v4.ui.theme.FtColors
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HistoryScreen(vm: AppViewModel, s: AppState) {
    var editing by remember { mutableStateOf<FastEntry?>(null) }
    var adding by remember { mutableStateOf(false) }
    var showBonus by remember { mutableStateOf(false) }
    var logOpen by rememberPersistentFlag("history.log", false)
    var entriesOpen by rememberPersistentFlag("history.entries", true)
    val engine = vm.engine

    var weekOpen by rememberPersistentFlag("history.week", true)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text(tr(R.string.historyTitle), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
                OutlinedButton(
                    onClick = { adding = true }, shape = RoundedCornerShape(14.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, FtColors.Border),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = FtColors.Card, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 52.dp),
                ) { Icon(Icons.Outlined.Add, null); Spacer(Modifier.width(6.dp)); Text(tr(R.string.historyBtnNew), fontWeight = FontWeight.Bold) }
            }
            Spacer(Modifier.height(8.dp))

            // Wochen-Fortschritt (wie 3.x: ein Balken, zwei Zeilen, Hinweis auf die Boni)
            FtSectionHeader(tr(R.string.historyWeekProgress), Icons.Outlined.LocalFireDepartment, FtColors.Amber, weekOpen) { weekOpen = !weekOpen }
            if (weekOpen) {
                val base = s.weeksClean % 7
                val left = 7 - base
                FtCard(Modifier.fillMaxWidth(), onClick = { showBonus = true }) {
                    FtBar(base / 7f, FtColors.Joker, height = 8.dp)
                    Text(tr(R.string.jokerProgressLabel, "count" to base), color = Color(0xFFCBD5E1), fontSize = 15.sp, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        when {
                            s.streak == 0 -> tr(R.string.historyStartToEarn)
                            left == 1 -> tr(R.string.historyDaysToJokerSingle)
                            else -> tr(R.string.historyDaysToJoker, "days" to left)
                        },
                        color = FtColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Info, null, tint = FtColors.Joker, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
                        Text(tr(R.string.bonusInfoHint), color = FtColors.Joker, fontSize = 14.sp)
                    }
                }
            }

            FtSectionHeader(tr(R.string.jokerLogTitle), Icons.Outlined.ConfirmationNumber, FtColors.Joker, logOpen) { logOpen = !logOpen }
        }

        if (logOpen) {
            item { JokerLog(vm, s) }
        }

        item { FtSectionHeader(tr(R.string.historyEntries, "count" to s.history.size), Icons.Outlined.History, FtColors.SubText, entriesOpen) { entriesOpen = !entriesOpen } }

        if (entriesOpen) {
            items(s.history) { e -> EntryRow(e, s.longestFastMs, onEdit = { editing = e }, onDelete = { vm.deleteEntryPressed(e.id) }) }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (adding || editing != null) {
        EntryDialog(vm, editing) { adding = false; editing = null }
    }
    if (showBonus) BonusDialog(vm, s) { showBonus = false }
}

@Composable
private fun SectionHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = FtColors.SubText, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(title, color = FtColors.SubText, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = FtColors.Muted)
    }
}

@Composable
private fun EntryRow(e: FastEntry, longest: Long, onEdit: () -> Unit, onDelete: () -> Unit) {
    val bg = when (e.type) { EntryType.JOKER -> FtColors.Joker.copy(alpha = 0.08f); EntryType.VACATION -> FtColors.Cyan.copy(alpha = 0.06f); else -> FtColors.Card }
    val border = when (e.type) { EntryType.JOKER -> FtColors.Joker.copy(alpha = 0.3f); EntryType.VACATION -> FtColors.Cyan.copy(alpha = 0.3f); else -> FtColors.Border }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .background(bg, RoundedCornerShape(20.dp)).border(1.dp, border, RoundedCornerShape(20.dp))
            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            when (e.type) {
                EntryType.VACATION -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Flight, null, tint = FtColors.Cyan, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.historyEntryVacation), color = FtColors.Cyan, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                EntryType.JOKER -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.ConfirmationNumber, null, tint = FtColors.Joker, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.historyEntryJoker), color = FtColors.Joker, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                EntryType.FAST -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Fmt.hm(e.durationMs), color = if (e.targetReached || e.usedGrace) Color.White else FtColors.Red, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    if (e.targetReached) Icon(Icons.Outlined.Check, null, tint = FtColors.Green, modifier = Modifier.padding(start = 6.dp).size(16.dp))
                    if (e.usedGrace) Icon(Icons.Outlined.Shield, null, tint = FtColors.Cyan, modifier = Modifier.padding(start = 4.dp).size(16.dp))
                    if (e.durationMs == longest && longest > 0) Text(" 🏅", fontSize = 14.sp)
                }
            }
            Text(
                if (e.type == EntryType.FAST) "${Fmt.shortDay(e.start)} ${Fmt.time(e.start)} → ${Fmt.time(e.end)}" else Fmt.shortDay(e.end),
                color = FtColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (e.type == EntryType.FAST) IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, tr(R.string.modalEditEntry), tint = FtColors.Muted) }
        IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, tr(R.string.btnDelete), tint = Color(0xFF475569)) }
    }
}

@Composable
private fun EntryDialog(vm: AppViewModel, entry: FastEntry?, onClose: () -> Unit) {
    val now = Instant.now().truncatedTo(ChronoUnit.MINUTES)
    var start by remember { mutableStateOf(entry?.start ?: now.minus(Duration.ofHours(vm.state.value.targetHours.toLong()))) }
    var end by remember { mutableStateOf(entry?.end ?: now) }
    var problem by remember { mutableStateOf<AppViewModel.SaveProblem?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr(if (entry == null) R.string.modalAddEntry else R.string.modalEditEntry)) },
        text = {
            Column {
                DateTimeField(tr(R.string.startTimeLabel), start, { start = it; problem = null }, showNow = false)
                DateTimeField(tr(R.string.endTimeLabel), end, { end = it; problem = null })
                val dur = Duration.between(start, end).toMillis()
                Text(if (dur > 0) Fmt.hm(dur) else "–", color = FtColors.Orange, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 12.dp))
                problem?.let { Text(it.message, color = if (it.canConfirm) FtColors.Amber else FtColors.Red, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val p = vm.saveEntry(entry?.id, start, end, confirmed = problem?.canConfirm == true)
                if (p == null) onClose() else problem = p
            }) { Text(tr(if (problem?.canConfirm == true) R.string.btnSaveAnyway else R.string.btnSave)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr(R.string.btnCancel)) } },
    )
}

private fun reasonLabel(reason: String): Int = when (reason) {
    "base" -> R.string.jokerLogReasonBase
    "persistence" -> R.string.jokerLogReasonPersistence
    "overtime" -> R.string.jokerLogReasonOvertime
    "perfect" -> R.string.jokerLogReasonPerfect
    "cleanRun" -> R.string.jokerLogReasonCleanRun
    "record" -> R.string.jokerLogReasonRecord
    "anniversary" -> R.string.jokerLogReasonAnniversary
    "refund" -> R.string.jokerLogReasonRefund
    "import" -> R.string.jokerLogReasonImport
    "spent" -> R.string.jokerLogReasonSpent
    "spentImport" -> R.string.jokerLogReasonSpentImport
    "expired" -> R.string.jokerLogReasonExpired
    "importDecay" -> R.string.jokerLogReasonImportDecay
    else -> R.string.jokerLogReasonUnknown
}

@Composable
private fun JokerLog(vm: AppViewModel, s: AppState) {
    val now = vm.engine.now()
    var showValidity by rememberPersistentFlag("history.jokerValidity", false)
    FtCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().background(Color(0xFF243044), RoundedCornerShape(20.dp)).padding(16.dp)) {
            JokerBalanceChart(vm, s)
        }

        // Gültigkeit der aktiven Joker – eingeklappt, damit das Protokoll im Vordergrund steht
        val active = s.jokerBatches.filter { JokerRules.isActive(it, now, s.streak, Fmt.zone) }.sortedBy { it.earnedDate }
        if (active.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 44.dp).clickable { showValidity = !showValidity },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr(R.string.jokerValidityToggle, "n" to active.sumOf { it.amount }), color = FtColors.SubText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Icon(if (showValidity) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = FtColors.Muted)
            }
            if (showValidity) active.forEach { b ->
                val win = JokerRules.effectiveWindow(b, s.streak)
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${b.amount}×", color = FtColors.Joker, fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
                    Text(tr(reasonLabel(b.reason)), color = Color(0xFFCBD5E1), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        if (win == null) tr(R.string.jokerLogNoExpiry) else tr(R.string.jokerLogExpires, "date" to Fmt.date(b.earnedDate.plusDays(win.toLong()))),
                        color = FtColors.Muted, fontSize = 11.sp,
                    )
                }
            }
        }

        // Protokoll + berechneter Zerfall des Altbestands
        val events = (s.jokerLog.map { Triple(it.date, it.delta, it.reason) } +
            vm.stats.importDecayEvents(s).map { Triple(it.date, it.amount, "importDecay") })
            .sortedByDescending { it.first }.take(120)
        if (events.isEmpty()) {
            Text(tr(R.string.jokerLogEmpty), color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
        }
        events.forEachIndexed { i, (date, delta, reason) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (delta > 0) "+$delta" else "$delta", color = if (delta > 0) FtColors.Eat else FtColors.Red, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.width(52.dp))
                Text(tr(reasonLabel(reason)), color = Color(0xFFE2E8F0), fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(Fmt.shortDay(date), color = FtColors.Muted, fontSize = 13.sp)
            }
            if (i < events.lastIndex) HorizontalDivider(color = FtColors.Border, thickness = 1.dp)
        }
    }
}

@Composable
private fun BonusDialog(vm: AppViewModel, s: AppState, onDismiss: () -> Unit) {
    val engine = vm.engine
    val today = engine.today()
    InfoDialog("🎟️ " + tr(R.string.bonusModalTitle), onDismiss) {
        Text(tr(R.string.bonusModalSubtitle), color = FtColors.SubText, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
        val base = s.weeksClean % 7
        AccentCard(tr(R.string.bonusBaseHead), tr(R.string.bonusBaseText, "left" to 7 - base), FtColors.Joker, base / 7f)

        val clean = engine.cleanRunProgress(s)
        AccentCard(tr(R.string.bonusCleanRunHead), tr(R.string.bonusCleanRunText, "done" to clean, "left" to 7 - clean), FtColors.Eat, clean / 7f)
        val wb = vm.stats.weekBasics(s, engine.startOfWeek())
        val overtimeText = when {
            wb.overtimeReached -> tr(R.string.bonusOvertimeReached)
            wb.avgHrs == null -> tr(R.string.bonusOvertimeTextMinus, "delta" to Fmt.hours1(wb.avgTarget))
            wb.avgHrs >= wb.avgTarget -> tr(R.string.bonusOvertimeTextPlus, "delta" to Fmt.hours1(wb.avgHrs - wb.avgTarget))
            else -> tr(R.string.bonusOvertimeTextMinus, "delta" to Fmt.hours1(wb.avgTarget - wb.avgHrs))
        }
        // Beide Bedingungen nötig: Ø über (Ø-)Ziel (0 → +1 Std.) und Anzahl Fasten (→ 6)
        val avgFactor = ((wb.avgHrs ?: wb.avgTarget) - wb.avgTarget).coerceIn(0.0, 1.0).toFloat()
        AccentCard(tr(R.string.bonusOvertimeHead), overtimeText, FtColors.Cyan, if (wb.overtimeReached) 1f else avgFactor * minOf(1f, wb.fastCount / 6f))


        val p = s.weeksClean % 90
        AccentCard(tr(R.string.bonusStreakHead), tr(R.string.bonusStreakText, "done" to p, "left" to 90 - p), FtColors.Orange, p / 90f)
        AccentCard(
            tr(R.string.bonusRecordHead),
            if (s.longestFastMs > 0) tr(R.string.bonusRecordText, "pr" to Fmt.hm(s.longestFastMs)) else tr(R.string.bonusRecordNone),
            FtColors.Amber,
        )

        engine.firstFastDate(s)?.let { first ->
            var next = engine.anniversaryIn(first, today.year)
            if (today.year <= first.year || next.isBefore(today)) next = engine.anniversaryIn(first, maxOf(today.year, first.year) + 1)
            val daysLeft = ChronoUnit.DAYS.between(today, next)
            val text = if (next == today && today.year > first.year) tr(R.string.bonusAnniversaryToday)
            else tr(R.string.bonusAnniversaryText, "days" to daysLeft)
            AccentCard(tr(R.string.bonusAnniversaryHead), text, Color(0xFFFF6B8A), (365 - daysLeft).coerceIn(0, 365) / 365f)
        }
    }
}


/** Joker-Bestand je Woche: zurück bis zu den ältesten Daten, 12 Wochen Prognose, seitlich scrollbar (Vorbild: Fastenstatistik). Antippen zeigt Details. */
@Composable
private fun JokerBalanceChart(vm: AppViewModel, s: AppState) {
    val series = remember(s) { vm.stats.jokerBalanceSeries(s, weeksBack = vm.stats.balanceWeeksBack(s), weeksAhead = 12) }
    var selected by remember(s) { mutableStateOf<Int?>(null) }
    val todayIdx = series.indexOfFirst { it.isCurrent }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (todayIdx - 3).coerceAtLeast(0))
    // y-Achse richtet sich nach dem sichtbaren Ausschnitt, nicht nach der ganzen Historie –
    // sonst drückt ein großer Altbestand (z. B. Import aus 3.x) alle aktuellen Säulen platt.
    val visibleMax by remember(series) {
        derivedStateOf {
            val vis = listState.layoutInfo.visibleItemsInfo
            val range = if (vis.isEmpty()) (todayIdx - 3).coerceAtLeast(0)..(todayIdx + 6).coerceAtMost(series.lastIndex)
                else vis.first().index..vis.last().index
            maxOf(1, range.maxOf { series[it].total })
        }
    }
    val axisMax = maxOf(4, ((visibleMax * 1.15).toInt() + 3) / 4 * 4) // etwas Luft nach oben, auf Vielfache von 4 gerundet
    val axisScale by animateFloatAsState(axisMax.toFloat(), label = "jokerAxis")
    val chartH = 160.dp
    Text(tr(R.string.jokerChartTitle), color = FtColors.SubText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
    selected?.let { i ->
        val b = series[i]
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).background(Color(0xFF0F172A), RoundedCornerShape(12.dp)).padding(10.dp)) {
            Text(
                tr(R.string.jokerChartWeekOf, "date" to Fmt.date(b.weekStart)) +
                    (if (b.isFuture) " · " + tr(R.string.jokerChartForecastTag) else if (!b.hasData) " · " + tr(R.string.jokerChartNoDataTag) else ""),
                color = FtColors.SubText, fontSize = 12.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 2.dp)) {
                Text("${tr(R.string.jokerChartEarned)}: ${b.earned}", color = FtColors.Joker, fontSize = 13.sp)
                Text("${tr(R.string.jokerChartImported)}: ${b.imported}", color = FtColors.Cyan, fontSize = 13.sp)
                Text("${tr(R.string.jokerChartTotal)}: ${b.total}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        // y-Achse
        Column(Modifier.height(chartH).padding(end = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("$axisMax", color = Color(0xFF475569), fontSize = 11.sp)
            Text("0", color = Color(0xFF475569), fontSize = 11.sp)
        }
        // Feste Spaltenbreite wie in der Fastenstatistik: jede Woche beschriftet, seitlich scrollbar.
        // Start so, dass „Heute“ mit drei Wochen Vorlauf links sichtbar ist und die Prognose rechts folgt.
        LazyRow(Modifier.weight(1f), state = listState, verticalAlignment = Alignment.Bottom) {
            items(series.size) { i ->
                val b = series[i]
                // Vergangenheit kräftig, Prognose gedämpft
                val joker = if (b.isFuture) Color(0xFF6B2E8C) else if (!b.hasData) FtColors.Joker.copy(alpha = 0.3f) else FtColors.Joker
                val cyan = if (b.isFuture) Color(0xFF14707F) else if (!b.hasData) FtColors.Cyan.copy(alpha = 0.3f) else FtColors.Cyan
                Column(
                    Modifier.width(40.dp).clickable { selected = if (selected == i) null else i }.padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.fillMaxWidth().height(chartH), verticalArrangement = Arrangement.Bottom) {
                        val jH = (b.earned.toFloat() / axisScale * chartH.value).coerceAtMost(chartH.value).dp
                        val iH = (b.imported.toFloat() / axisScale * chartH.value).coerceAtMost(chartH.value).dp
                        val shapeTop = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                        if (b.earned > 0) Box(Modifier.fillMaxWidth().height(jH).background(joker, if (b.imported > 0) shapeTop else RoundedCornerShape(4.dp)))
                        if (b.imported > 0) Box(Modifier.fillMaxWidth().height(iH).background(cyan, if (b.earned > 0) RoundedCornerShape(0.dp) else shapeTop))
                        if (selected == i) Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White))
                    }
                    Text(
                        if (b.isCurrent) tr(R.string.jokerChartToday) else "${b.weekStart.dayOfMonth}.${b.weekStart.monthValue}.",
                        color = if (b.isCurrent) FtColors.Orange else Color(0xFF64748B), fontSize = 11.sp, maxLines = 1,
                        softWrap = false, overflow = TextOverflow.Visible,
                        fontWeight = if (b.isCurrent) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(top = 6.dp).wrapContentWidth(unbounded = true),
                    )
                }
            }
        }
    }
    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(FtColors.Joker, RoundedCornerShape(2.dp))); Text(" " + tr(R.string.jokerChartEarned), color = FtColors.SubText, fontSize = 13.sp) }
        Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(10.dp).background(FtColors.Cyan, RoundedCornerShape(2.dp))); Text(" " + tr(R.string.jokerChartImported), color = FtColors.SubText, fontSize = 13.sp) }
    }
    Text(tr(R.string.jokerChartTapHint), color = Color(0xFF475569), fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
    Text(tr(R.string.jokerChartForecastNote), color = Color(0xFF475569), fontSize = 11.sp)
}

