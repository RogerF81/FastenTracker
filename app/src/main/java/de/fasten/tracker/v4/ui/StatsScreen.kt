package de.fasten.tracker.v4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonColors
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.EntryType
import de.fasten.tracker.v4.domain.FastEntry
import de.fasten.tracker.v4.domain.Stats
import de.fasten.tracker.v4.ui.theme.FtColors
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val Inner = Color(0xFF0F172A)

@Composable
fun StatsScreen(vm: AppViewModel, s: AppState) {
    val stats = remember(s) { vm.stats }
    val ov = remember(s) { stats.overview(s) }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val maxOffset = remember(s) { stats.maxReportOffset(s) }
    val report = remember(s, offset) { stats.report(s, offset) }
    var openReport by rememberPersistentFlag("stats.openReport", true)
    var openStats by rememberPersistentFlag("stats.openStats", true)
    var openAdv by rememberPersistentFlag("stats.openAdv", false)
    var openChart by rememberPersistentFlag("stats.openChart", false)

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {

        FtSectionHeader(tr(R.string.reportTitle), Icons.AutoMirrored.Outlined.Assignment, FtColors.Amber, openReport, showDivider = false) { openReport = !openReport }
        if (openReport) ReportCard(s, report, offset, maxOffset, onPrev = { if (offset < maxOffset) offset++ }, onNext = { if (offset > 0) offset-- }, vm = vm)

        FtSectionHeader(tr(R.string.statsTitle), Icons.AutoMirrored.Outlined.TrendingUp, FtColors.Orange, openStats) { openStats = !openStats }
        if (openStats) BasicStats(s, ov)

        FtSectionHeader(tr(R.string.statsAdvTitle), Icons.Outlined.MonitorHeart, FtColors.Cyan, openAdv) { openAdv = !openAdv }
        if (openAdv) AdvancedStats(vm, s, ov)

        FtSectionHeader(tr(R.string.statsFastingStats), Icons.Outlined.BarChart, FtColors.Orange, openChart) { openChart = !openChart }
        if (openChart) PeriodChart(vm, s)

        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, open: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp).clickable(onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = FtColors.SubText, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = FtColors.Muted)
    }
}

/** Innere Kachel wie in RN (dunkler Block innerhalb einer Karte). */
@Composable
private fun Block(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(top = 10.dp)
            .background(Inner, RoundedCornerShape(16.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(12.dp),
        content = content,
    )
}

@Composable private fun BlockTitle(t: String) = Text(t, color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))

private fun rateColor(rate: Int?, good: Int = 80, mid: Int = 55) = when {
    rate == null -> Color(0xFF1E293B)
    rate >= good -> FtColors.Green
    rate >= mid -> FtColors.Amber
    else -> FtColors.Red
}

// ---------------------------------------------------------------- Statistiken

@Composable
private fun BasicStats(s: AppState, ov: Stats.Overview) {
    FtCard(Modifier.fillMaxWidth()) {
        // Längste Serie mit Aufschlüsselung
        Column(Modifier.fillMaxWidth().background(Inner, RoundedCornerShape(16.dp)).padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${s.longestStreak} ${tr(R.string.dayPlural)}", color = Color(0xFFFF8A65), fontSize = 32.sp, fontWeight = FontWeight.Bold)
            if (s.longestStreak > 0) Text("${s.longestStreak / 7} ${tr(R.string.weekPlural)}", color = FtColors.SubText, fontSize = 12.sp)
            if (s.longestStreak >= 7) Text(breakdown(s.longestStreak, tr(R.string.unitShortYMWD)), color = FtColors.Muted, fontSize = 11.sp)
            Text(tr(R.string.statsLongestStreak), color = FtColors.Muted, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GridItem("${ov.totalHours}h", tr(R.string.statsTotalHours))
            GridItem(ov.avg30Ms?.let { Fmt.hours1(it / 3_600_000.0) + "h" } ?: "0h", tr(R.string.statsAvg30))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GridItem("${ov.successRate ?: 0}%", tr(R.string.statsHitRate))
            GridItem(if (s.longestFastMs > 0) Fmt.hm(s.longestFastMs) else "–", tr(R.string.statsPR), FtColors.Amber)
        }
    }
}

private fun breakdown(days: Int, units: String): String {
    val u = units.split(",")
    val y = days / 365; val m = (days % 365) / 30; val w = ((days % 365) % 30) / 7; val d = ((days % 365) % 30) % 7
    return listOf(y to 0, m to 1, w to 2, d to 3).filter { it.first > 0 }.joinToString(" ") { "${it.first}${u.getOrElse(it.second) { "" }}" }
}

@Composable
private fun RowScope.GridItem(value: String, label: String, color: Color = FtColors.Text, sub: String? = null, subColor: Color = FtColors.Muted, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.weight(1f).background(Inner, RoundedCornerShape(16.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = color, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(label, color = FtColors.SubText, fontSize = 12.sp, textAlign = TextAlign.Center)
        if (sub != null) Text(sub, color = subColor, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------------------------------------------------------------- Erweiterte Statistiken

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AdvancedStats(vm: AppViewModel, s: AppState, ov: Stats.Overview) {
    val consistencyTitle = tr(R.string.consistencyInfoTitle); val consistencyBody = tr(R.string.consistencyInfoBody)
    val qualityTitle = tr(R.string.qualityInfoTitle); val qualityBody = tr(R.string.qualityInfoBody)
    FtCard(Modifier.fillMaxWidth()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val median = ov.medianMs?.let { it / 3_600_000.0 }
            val avg = ov.avg30Ms?.let { it / 3_600_000.0 }
            val outlier = if (median != null && avg != null && Fmt.hours1(median) != Fmt.hours1(avg))
                "Ø ${Fmt.hours1(avg)}h " + tr(if (avg > median) R.string.statsOutlierUp else R.string.statsOutlierDown) else null
            GridItem(median?.let { Fmt.hours1(it) + "h" } ?: "–", tr(R.string.statsMedian), FtColors.Green, outlier)
            val c = ov.consistency
            GridItem(
                c?.let { "$it/100" } ?: "–", tr(R.string.statsConsistency), if (c == null) FtColors.Muted else rateColor(c, 80, 50),
                tr(when { c == null -> R.string.consistencyMin3; c >= 80 -> R.string.consistencyHigh; c >= 50 -> R.string.consistencyMid; else -> R.string.consistencyLow }),
            ) { vm.alert(consistencyTitle, consistencyBody) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GridItem(ov.avgStartMin?.let { Fmt.minutes(it) + tr(R.string.timeSuffix) } ?: "–", tr(R.string.statsAvgStart), FtColors.Cyan, tr(R.string.statsAvgStartTime))
            GridItem(ov.avgEndMin?.let { Fmt.minutes(it) + tr(R.string.timeSuffix) } ?: "–", tr(R.string.statsAvgEnd), FtColors.Green, tr(R.string.statsAvgEndTime))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GridItem("${ov.jokersUsed}", tr(R.string.statsJokerUsed), FtColors.Joker, tr(R.string.statsPerMonth, "n" to Fmt.hours1(ov.jokersPerMonth)))
        }

        // PR mit Datum
        if (ov.prDate != null && s.longestFastMs > 0) Block {
            BlockTitle(tr(R.string.statsPRCaps))
            Text(Fmt.hm(s.longestFastMs), color = FtColors.Amber, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(tr(R.string.statsPRDateOn, "date" to Fmt.date(ov.prDate)), color = FtColors.SubText, fontSize = 13.sp)
        }
        // Längste Serie mit Zeitraum
        ov.longestRun?.let { r ->
            Block {
                BlockTitle(tr(R.string.statsLongestCaps))
                Text("${r.length} ${tr(R.string.dayPlural)}", color = FtColors.Orange, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("${Fmt.shortDate(r.from)} – ${Fmt.shortDate(r.to)}", color = FtColors.SubText, fontSize = 13.sp)
            }
        }

        // Monatsübersicht
        Block {
            BlockTitle(tr(R.string.statsMonthOverview))
            val m = ov.month
            Row {
                Triple("${m.success}", tr(R.string.statsMonthSuccess), FtColors.Green).let { MiniStat(it) }
                Triple("${m.fail}", tr(R.string.statsMonthFails), FtColors.Red).let { MiniStat(it) }
                Triple("${m.notTracked}", tr(R.string.statsMonthNotTracked), FtColors.SubText).let { MiniStat(it) }
            }
            if (m.jokers > 0 || m.vacation > 0) Row(Modifier.padding(top = 8.dp)) {
                MiniStat(Triple("${m.jokers}", tr(R.string.statsMonthJokers), FtColors.Joker))
                MiniStat(Triple("${m.vacation}", tr(R.string.statsMonthVacation), FtColors.Cyan))
            }
            LinearProgressIndicator(
                progress = { (m.success.toFloat() / max(1, m.trackableDays)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp), color = FtColors.Green, trackColor = Color(0xFF1E293B),
            )
            Text(tr(R.string.statsMonthSuccessOf, "done" to m.success, "total" to m.trackableDays), color = FtColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }

        // 4-Wochen-Trend
        Block {
            BlockTitle(tr(R.string.stats4WeekTrend))
            Row(Modifier.fillMaxWidth().height(76.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                ov.weekTrend.forEachIndexed { i, count ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$count", color = FtColors.SubText, fontSize = 12.sp)
                        Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(max(4f, count / 7f * 36f).dp)
                            .background(if (i == 3) FtColors.Orange else FtColors.Border, RoundedCornerShape(4.dp)))
                        val ago = 3 - i
                        Text(if (ago == 0) tr(R.string.trendThisWeek) else tr(R.string.trendWeeksAgo, "n" to ago), color = FtColors.Muted, fontSize = 9.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }

        // Aktivität 28 Tage
        Block {
            BlockTitle(tr(R.string.statsActivity))
            ActivityGrid(vm, s)
            FlowRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                Legend(FtColors.Green, tr(R.string.statsSuccess))
                Legend(FtColors.Joker, tr(R.string.homeJoker))
                Legend(FtColors.Cyan, tr(R.string.historyEntryVacation))
                Legend(FtColors.Border, tr(R.string.statsNotReachedNoEntry))
            }
        }

        // Fastenqualität
        ov.quality?.let { q ->
            val col = if (q.score >= 80) FtColors.Green else if (q.score >= 55) FtColors.Amber else FtColors.Red
            Block(onClick = { vm.alert(qualityTitle, qualityBody) }) {
                BlockTitle(tr(R.string.statsQuality))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(56.dp).border(3.dp, col, CircleShape), contentAlignment = Alignment.Center) {
                        Text("${q.score}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            tr(when { q.score >= 80 -> R.string.qualityExcellent; q.score >= 65 -> R.string.qualityGood; q.score >= 55 -> R.string.qualitySolid; else -> R.string.qualityImprove }),
                            color = col, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                        )
                        q.trend?.let { t ->
                            Text(
                                tr(if (t > 0.05) R.string.trendPositive else if (t < -0.05) R.string.trendNegative else R.string.trendStable),
                                color = if (t > 0.05) FtColors.Green else if (t < -0.05) FtColors.Red else FtColors.Muted, fontSize = 13.sp,
                            )
                        }
                        Text(tr(R.string.statsCalcDetailHint), color = Color(0xFF475569), fontSize = 13.sp)
                    }
                }
            }
        }

        // Wochentag-Analyse
        if (ov.totalFasts >= 5) Block {
            BlockTitle(tr(R.string.statsWeekday))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                ov.weekday.forEach { w ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(w.successRate?.let { "$it%" } ?: "–", color = FtColors.SubText, fontSize = 9.sp)
                        Box(Modifier.padding(top = 2.dp).fillMaxWidth().height((w.successRate?.let { max(4f, it / 100f * 44f) } ?: 4f).dp)
                            .background(rateColor(w.successRate), RoundedCornerShape(4.dp)))
                        Text(w.day.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        Text(if (w.count > 0) "n=${w.count}" else "", color = FtColors.Border, fontSize = 9.sp)
                    }
                }
            }
            Text(tr(R.string.statsWeekdayHint), color = Color(0xFF475569), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }

        // Joker nach Wochentag (Starttag des verfehlten Fastens) – zeigt, ob ein Wochentagsziel helfen würde
        val jokerTotal = ov.jokerWeekday.sum()
        if (jokerTotal >= 3) Block {
            BlockTitle(tr(R.string.statsJokerWeekday))
            val maxCount = ov.jokerWeekday.max()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                java.time.DayOfWeek.entries.forEachIndexed { i, d ->
                    val n = ov.jokerWeekday[i]
                    val top = n == maxCount && n > 0
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$n", color = if (top) FtColors.Joker else FtColors.SubText, fontSize = 11.sp, fontWeight = if (top) FontWeight.Bold else FontWeight.Normal)
                        Box(Modifier.padding(top = 2.dp).fillMaxWidth().height(max(4f, n.toFloat() / maxCount * 44f).dp)
                            .background(if (top) FtColors.Joker else FtColors.Joker.copy(alpha = 0.45f), RoundedCornerShape(4.dp)))
                        Text(d.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        Text("${(n * 100.0 / jokerTotal).roundToInt()}%", color = FtColors.Border, fontSize = 9.sp)
                    }
                }
            }
            Text(tr(R.string.statsJokerWeekdayHint, "total" to jokerTotal), color = Color(0xFF475569), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }

        // Monatlicher Trend
        if (ov.monthlyTrend.any { it.rate != null }) Block {
            BlockTitle(tr(R.string.statsMonthlyTrend))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                ov.monthlyTrend.forEachIndexed { i, m ->
                    val prev = ov.monthlyTrend.getOrNull(i - 1)
                    val arrow = if (prev?.rate != null && m.rate != null) { if (m.rate > prev.rate) "↑" else if (m.rate < prev.rate) "↓" else "→" } else ""
                    val isLast = i == ov.monthlyTrend.lastIndex
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(arrow, color = when (arrow) { "↑" -> FtColors.Green; "↓" -> FtColors.Red; else -> FtColors.Muted }, fontSize = 13.sp)
                        Text(m.rate?.let { "$it%" } ?: "–", color = FtColors.SubText, fontSize = 9.sp)
                        Box(Modifier.padding(top = 2.dp).fillMaxWidth().height((m.rate?.let { max(4f, it / 100f * 44f) } ?: 4f).dp)
                            .background(if (m.rate == null) Color(0xFF1E293B) else if (isLast) FtColors.Orange else rateColor(m.rate), RoundedCornerShape(4.dp)))
                        Text(m.month.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()), color = FtColors.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            val valid = ov.monthlyTrend.filter { it.rate != null }
            if (valid.size >= 2) {
                val diff = valid.last().rate!! - valid.first().rate!!
                Text(
                    (if (diff >= 0) "↑ " else "↓ ") + tr(R.string.statsVsMonth, "diff" to abs(diff), "month" to valid.first().month.month.getDisplayName(TextStyle.SHORT, Locale.getDefault())),
                    color = if (diff >= 0) FtColors.Green else FtColors.Red, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun RowScope.MiniStat(t: Triple<String, String, Color>) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(t.first, color = t.third, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(t.second, color = FtColors.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, RoundedCornerShape(2.dp)))
        Text(" $label", color = FtColors.Muted, fontSize = 11.sp)
    }
}

/** 28 Tage, Status wie in RN: Urlaub > Joker > Erfolg > verfehlt/kein Eintrag (Start- oder Endtag zählt). */
@Composable
private fun ActivityGrid(vm: AppViewModel, s: AppState) {
    val engine = vm.engine
    val today = engine.today()
    val byDay = remember(s) {
        val m = mutableMapOf<java.time.LocalDate, MutableList<FastEntry>>()
        s.history.forEach { e -> setOf(engine.dateOf(e.start), engine.dateOf(e.end)).forEach { m.getOrPut(it) { mutableListOf() } += e } }
        m
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (row in 0 until 4) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (col in 0 until 7) {
                    val d = today.minusDays((27 - (row * 7 + col)).toLong())
                    val entries = byDay[d].orEmpty()
                    val color = when {
                        entries.any { it.type == EntryType.VACATION } -> FtColors.Cyan
                        entries.any { it.type == EntryType.JOKER } -> FtColors.Joker
                        entries.any { it.targetReached || it.usedGrace } -> FtColors.Green
                        else -> FtColors.Border
                    }
                    Box(Modifier.weight(1f).aspectRatio(1f).background(color, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                        Text("${d.dayOfMonth}", fontSize = 10.sp, color = if (color == FtColors.Border) FtColors.Muted else Inner)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Fastenstatistik (Zeitraum)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PeriodChart(vm: AppViewModel, s: AppState) {
    var period by rememberSaveable { mutableStateOf(Stats.Period.WEEK) }
    val entries = remember(s, period) { vm.stats.periodEntries(s, period).filter { it.type != EntryType.FAST || it.durationMs > 0 } }
    val fasts = entries.filter { it.type == EntryType.FAST }
    // Ziel je Eintrag (Wochentagsziele) – die Ziellinie folgt dem Tagesziel jedes Balkens
    fun targetOf(e: FastEntry) = vm.engine.targetFor(s, e.start).toDouble()
    val target = if (fasts.isEmpty()) s.targetHours.toDouble() else fasts.sumOf { targetOf(it) } / fasts.size
    val maxH = max(entries.maxOfOrNull { targetOf(it) } ?: target, fasts.maxOfOrNull { it.durationMs / 3_600_000.0 } ?: target)
    val avgH = if (fasts.isEmpty()) 0.0 else fasts.sumOf { it.durationMs } / 3_600_000.0 / fasts.size
    val success = fasts.count { it.targetReached }
    val labels = listOf(
        Stats.Period.WEEK to tr(R.string.periodWeek), Stats.Period.MONTH to tr(R.string.periodMonth),
        Stats.Period.YEAR to tr(R.string.periodYear), Stats.Period.ALL to tr(R.string.periodAll),
    )
    FtCard(Modifier.fillMaxWidth()) {
        // M3 Expressive: verbundene Knopfgruppe (Nachfolger der Segment-Buttons)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            labels.forEachIndexed { i, (p, label) ->
                ToggleButton(
                    checked = period == p,
                    onCheckedChange = { period = p },
                    modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                    // Öffentlicher Konstruktor statt der Factory – die wurde zwischen Material3-Versionen umbenannt
                    colors = ToggleButtonColors(
                        containerColor = Inner, contentColor = FtColors.SubText,
                        disabledContainerColor = Inner, disabledContentColor = FtColors.Muted,
                        checkedContainerColor = FtColors.Border, checkedContentColor = FtColors.Orange,
                    ),
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) { Text(label, fontSize = 13.sp, fontWeight = if (period == p) FontWeight.Bold else FontWeight.Normal, maxLines = 1) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            MiniStat(Triple(if (avgH > 0) Fmt.hours1(avgH) + "h" else "–", tr(R.string.statsAvgFastShort), Color(0xFFFF8A65)))
            MiniStat(Triple("$success", tr(R.string.statsSuccessful), FtColors.Green))
            MiniStat(Triple("${if (fasts.isEmpty()) 0 else (success * 100.0 / fasts.size).roundToInt()}%", tr(R.string.statsSuccessRate), FtColors.Cyan))
            MiniStat(Triple("${entries.size}", tr(R.string.statsEntriesShort), FtColors.Amber))
        }
        if (entries.isEmpty()) {
            Text(tr(R.string.statsNoDataRange), color = Color(0xFF475569), modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), textAlign = TextAlign.Center)
        } else {
            Text(
                if (s.weekdayGoalsEnabled) tr(R.string.circleGoalAvg, "hours" to Fmt.hours1(target)) else tr(R.string.circleGoal, "hours" to s.targetHours),
                color = FtColors.Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.End))
            val chartH = 120.dp
            // Wenige Balken (Woche) füllen die Breite, viele werden seitlich scrollbar (neueste rechts)
            val fill = entries.size <= 10
            Row(
                (if (fill) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState(Int.MAX_VALUE))),
                verticalAlignment = Alignment.Bottom,
            ) {
                entries.forEach { e ->
                    val joker = e.type == EntryType.JOKER
                    val vac = e.type == EntryType.VACATION
                    val eTarget = targetOf(e)
                    val h = if (joker || vac) eTarget else e.durationMs / 3_600_000.0
                    val reached = e.targetReached || joker || vac
                    val barH: Dp = if (joker || vac) chartH else max(4f, (h / maxH * chartH.value).toFloat()).dp
                    val targetH: Dp = (eTarget / maxH * chartH.value).toFloat().dp
                    val color = if (vac) FtColors.Cyan else if (joker) FtColors.Joker else if (reached) FtColors.Orange else FtColors.Border
                    Column((if (fill) Modifier.weight(1f) else Modifier.width(40.dp)).padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (vac) "🌴" else if (joker) "🎟️" else Fmt.hours1(h) + "h", color = FtColors.SubText, fontSize = 11.sp, maxLines = 1)
                        Box(Modifier.height(chartH).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            Box(
                                Modifier.fillMaxWidth().height(barH).background(color, RoundedCornerShape(4.dp))
                                    .let { if (!reached) it.border(BorderStroke(1.dp, Color(0xFF475569)), RoundedCornerShape(4.dp)) else it },
                            )
                            // Ziellinie
                            Box(Modifier.align(Alignment.BottomCenter).offset(y = -targetH).fillMaxWidth().height(1.dp).background(Color(0x66FB923C)))
                        }
                        val d = vm.engine.dateOf(e.end)
                        Text("${d.dayOfMonth}.${d.monthValue}.", color = Color(0xFF64748B), fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Legend(FtColors.Orange, tr(R.string.statsGoalReached))
                Legend(FtColors.Border, tr(R.string.statsNotReached))
                Legend(FtColors.Joker, tr(R.string.homeJoker))
                Legend(FtColors.Cyan, tr(R.string.historyEntryVacation))
            }
        }
    }
}

// ---------------------------------------------------------------- Wochenbericht

private data class Delta(val text: String, val color: Color)

@Composable
private fun ReportCard(s: AppState, r: Stats.Report, offset: Int, maxOffset: Int, onPrev: () -> Unit, onNext: () -> Unit, vm: AppViewModel) {
    val cur = r.cur
    val prev = r.prev
    val minU = tr(R.string.reportMinUnit)
    val later = tr(R.string.reportLater); val earlier = tr(R.string.reportEarlier)
    val none = Delta("–", Color(0xFF475569))
    fun delta(diff: Int?, better: Int, unit: String = ""): Delta {
        if (diff == null) return none
        if (diff == 0) return Delta("±0$unit", FtColors.SubText)
        val col = if (better == 0) FtColors.SubText else if ((diff > 0) == (better > 0)) FtColors.Green else FtColors.Red
        return Delta((if (diff > 0) "▲ +" else "▼ ") + diff + unit, col)
    }
    fun minDiff(a: Long?, b: Long?) = if (a == null || b == null) null else ((a - b) / 60_000.0).roundToInt()
    fun shift(a: Int?, b: Int?): Delta {
        if (a == null || b == null) return none
        val d = Stats.circularDiff(a, b)
        return if (d == 0) Delta("±0 $minU", FtColors.SubText) else Delta("${abs(d)} $minU ${if (d > 0) later else earlier}", FtColors.SubText)
    }
    val hasPrev = prev.fastCount > 0

    FtCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev, enabled = offset < maxOffset) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, null) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    tr(R.string.reportWeekLabel, "week" to r.weekNo, "from" to Fmt.shortDate(cur.weekStart), "to" to Fmt.shortDate(cur.weekStart.plusDays(6))),
                    color = FtColors.Text, fontWeight = FontWeight.Bold,
                )
                Text(if (offset == 0) tr(R.string.reportRunning) else tr(R.string.reportVsPrev), color = FtColors.Muted, fontSize = 12.sp)
            }
            IconButton(onClick = onNext, enabled = offset > 0) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null) }
        }

        if (cur.fastCount == 0) {
            Text(tr(R.string.reportNoData), color = FtColors.SubText, modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth(), textAlign = TextAlign.Center)
            return@FtCard
        }

        // Erkenntnisse
        Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp)
                .background(FtColors.Amber.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .border(1.dp, FtColors.Amber.copy(alpha = 0.25f), RoundedCornerShape(16.dp)).padding(12.dp),
        ) {
            Text(tr(R.string.reportInsightsTitle), color = FtColors.Amber, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            r.insights.forEach { i -> Text("• " + insightText(i, s), color = Color(0xFFCBD5E1), fontSize = 13.sp, lineHeight = 20.sp) }
        }

        val rows = listOf(
            Triple(tr(R.string.reportAvgDuration), cur.avgMs?.let { Fmt.hm(it) } ?: "–", if (hasPrev) delta(minDiff(cur.avgMs, prev.avgMs), 1, " $minU") else none),
            Triple(tr(R.string.reportGoalDays), tr(R.string.reportGoalDaysValue, "done" to cur.successCount, "total" to cur.totalDays), if (hasPrev) delta(cur.successCount - prev.successCount, 1) else none),
            Triple(tr(R.string.reportAvgStart), cur.avgStartMin?.let { Fmt.minutes(it) } ?: "–", if (hasPrev) shift(cur.avgStartMin, prev.avgStartMin) else none),
            Triple(tr(R.string.reportAvgEnd), cur.avgEndMin?.let { Fmt.minutes(it) } ?: "–", if (hasPrev) shift(cur.avgEndMin, prev.avgEndMin) else none),
            Triple(tr(R.string.reportEatWindow), cur.avgEatMs?.let { Fmt.hm(it) } ?: "–", if (hasPrev) delta(minDiff(cur.avgEatMs, prev.avgEatMs), -1, " $minU") else none),
            Triple(tr(R.string.reportSpread), cur.spreadMin?.let { tr(R.string.reportSpreadValue, "min" to it) } ?: "–",
                if (hasPrev && cur.spreadMin != null && prev.spreadMin != null) delta(cur.spreadMin - prev.spreadMin, -1, " $minU") else none),
            Triple(tr(R.string.reportGrace), "${cur.graceCount}", if (hasPrev) delta(cur.graceCount - prev.graceCount, -1) else none),
            Triple(tr(R.string.reportJokersUsed), "${cur.jokersUsed}", if (hasPrev) delta(cur.jokersUsed - prev.jokersUsed, -1) else none),
            Triple(tr(R.string.reportJokersEarned), "${cur.jokersEarned}", if (hasPrev) delta(cur.jokersEarned - prev.jokersEarned, 1) else none),
            Triple(tr(R.string.reportJokersLost), "${cur.jokersExpired}", if (hasPrev) delta(cur.jokersExpired - prev.jokersExpired, -1) else none),
            Triple(tr(R.string.reportJokerBalance), r.balanceCur?.toString() ?: "–",
                if (r.balanceCur != null && r.balancePrev != null) delta(r.balanceCur - r.balancePrev, 1) else none),
        )
        rows.forEach { (label, value, d) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = FtColors.SubText, fontSize = 13.sp, modifier = Modifier.weight(1.3f))
                Text(value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                Text(d.text, color = d.color, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.weight(1.1f))
            }
        }

        Spacer(Modifier.height(10.dp))
        val dayFmt = java.time.format.DateTimeFormatter.ofPattern(if (Locale.getDefault().language == "de") "EE dd.MM." else "EEE MM/dd", Locale.getDefault())
        cur.best?.let { b -> Text(tr(R.string.reportBestDay, "day" to dayFmt.format(vm.engine.dateOf(b.end)), "dur" to Fmt.hm(b.durationMs)), color = FtColors.Green, fontSize = 13.sp) }
        cur.worst?.let { w -> Text(tr(R.string.reportWorstDay, "day" to dayFmt.format(vm.engine.dateOf(w.end)), "dur" to Fmt.hm(w.durationMs)), color = Color(0xFFFF8A65), fontSize = 13.sp) }
        Text(
            if (cur.overtimeReached) tr(R.string.reportOvertimeReached)
            else tr(R.string.reportOvertimeMissed, "avg" to (cur.avgHrs?.let { Fmt.hours1(it) } ?: "–"), "count" to cur.fastCount, "need" to Fmt.hours1(cur.avgTarget + 1)),
            color = if (cur.overtimeReached) FtColors.Green else FtColors.SubText, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun insightText(i: Stats.InsightItem, s: AppState): String = when (i.type) {
    Stats.Insight.PERFECT -> tr(R.string.reportInsPerfect)
    Stats.Insight.BEST8 -> tr(R.string.reportInsBest8)
    Stats.Insight.JOKER_HEAVY -> tr(R.string.reportInsJokerHeavy, "n" to i.a, "earned" to i.b)
    Stats.Insight.START_LATER_WORSE -> tr(R.string.reportInsStartLaterWorse, "min" to i.a)
    Stats.Insight.START_SHIFT -> tr(R.string.reportInsStartShift, "min" to i.a, "dir" to tr(if (i.b > 0) R.string.reportLater else R.string.reportEarlier))
    Stats.Insight.GOAL_UP -> tr(R.string.reportInsGoalUp, "n" to i.a)
    Stats.Insight.GOAL_DOWN -> tr(R.string.reportInsGoalDown, "n" to i.a)
    Stats.Insight.DUR_UP -> tr(R.string.reportInsDurUp, "min" to i.a)
    Stats.Insight.DUR_DOWN -> tr(R.string.reportInsDurDown, "min" to i.a)
    Stats.Insight.EAT_LONG -> tr(R.string.reportInsEatLong, "h" to Fmt.hours1(i.a / 10.0), "target" to i.b)
    Stats.Insight.IRREGULAR -> tr(R.string.reportInsIrregular, "min" to i.a)
    Stats.Insight.REGULAR -> tr(R.string.reportInsRegular, "min" to i.a)
    Stats.Insight.JOKER_NONE -> tr(R.string.reportInsJokerNone)
    Stats.Insight.NOTHING -> tr(R.string.reportInsNothing)
}

