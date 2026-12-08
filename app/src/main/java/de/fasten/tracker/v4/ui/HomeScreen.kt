package de.fasten.tracker.v4.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.JokerRules
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MIN
import de.fasten.tracker.v4.domain.currentTarget
import de.fasten.tracker.v4.ui.theme.FtColors
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun rememberNow(): Instant {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000L - now % 1000L)
        }
    }
    return Instant.ofEpochMilli(now)
}

private fun phaseFor(ms: Long): Int {
    val h = ms / 3_600_000.0
    return when {
        h < 4 -> R.string.phaseDigestion
        h < 10 -> R.string.phaseBloodSugar
        h < 13 -> R.string.phaseGlycogen
        h < 15 -> R.string.phaseFatBurn
        h < 18 -> R.string.phaseKetosis
        h < 24 -> R.string.phaseDeepKetosis
        else -> R.string.phaseAutophagy
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(vm: AppViewModel, s: AppState) {
    val now = rememberNow()
    val engine = vm.engine
    val vacActive = engine.isVacationActive(s, now)
    val jokers = JokerRules.total(s, now, Fmt.zone)
    var showSerieInfo by remember { mutableStateOf(false) }
    var showJokerInfo by remember { mutableStateOf(false) }
    var editStart by remember { mutableStateOf(false) }

    // Werte für den Kreis
    // Bei Wochentagszielen: Ziel des Starttags (laufend) bzw. des heutigen Tags (bereit)
    val target = s.currentTarget(now, Fmt.zone)
    val targetMs = target * 3_600_000L
    val eatTargetMs = (24 - target) * 3_600_000L
    val elapsed = s.startTime?.let { Duration.between(it, now).toMillis().coerceAtLeast(0) } ?: 0L
    val eatElapsed = s.eatingStartTime?.let { Duration.between(it, now).toMillis().coerceAtLeast(0) } ?: 0L
    val pending = s.pendingJokerDate != null && !s.isFasting && !s.isEating
    val ringColor = when {
        vacActive -> FtColors.Cyan
        pending -> FtColors.Joker
        s.isFasting -> if (elapsed >= targetMs) FtColors.Green else FtColors.Orange
        else -> FtColors.Eat
    }
    val progress = when {
        vacActive || pending -> 1f
        s.isFasting -> (elapsed.toFloat() / targetMs).coerceIn(0f, 1f)
        s.isEating -> (eatElapsed.toFloat() / eatTargetMs).coerceIn(0f, 1f)
        else -> 0f
    }
    // Inhalt in drei Gruppen (oben / Kreis / Aktionen); freier Platz wird gleichmäßig verteilt,
    // damit der Kreis auf jedem Bildschirm ruhig in der Mitte sitzt. Reicht der Platz nicht, wird gescrollt.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val minH = maxHeight
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = minH).padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // --- Serie / Joker
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val fastedToday = s.lastSuccessDate == LocalDate.now(Fmt.zone)
            StatBox(
                Modifier.weight(1f),
                icon = if (vacActive) Icons.Outlined.Flight else Icons.Filled.LocalFireDepartment,
                iconColor = if (vacActive) FtColors.Cyan else if (fastedToday) FtColors.Orange else Color(0xFF475569),
                label = tr(if (vacActive) R.string.homeVacation else R.string.homeSerie) + " ⓘ",
                labelColor = if (vacActive) FtColors.Cyan else FtColors.SubText,
                value = "${s.streak}", unit = tr(R.string.homeDays),
                border = if (vacActive) Color(0xFF00B8D4) else FtColors.Border,
            ) { showSerieInfo = true }
            StatBox(
                Modifier.weight(1f),
                icon = Icons.Filled.ConfirmationNumber,
                iconColor = if (jokers > 0) FtColors.Joker else Color(0xFF475569),
                label = tr(R.string.homeJoker) + " ⓘ", labelColor = FtColors.SubText,
                value = "$jokers", unit = tr(R.string.homePieces),
            ) { showJokerInfo = true }
        }

        // --- Urlaub
        if (vacActive) {
            val end = s.vacationEnd
            val daysLeft = end?.let { ChronoUnit.DAYS.between(LocalDate.now(Fmt.zone), engine.dateOf(it)).toInt() } ?: 0
            val title = tr(R.string.vacationActiveTitle)
            val msg = tr(
                R.string.vacationBannerDetail, "days" to daysLeft,
                "dayWord" to tr(if (daysLeft == 1) R.string.daySingular else R.string.dayPlural),
                "date" to (end?.let { Fmt.date(it) } ?: "–"),
            )
            Banner(tr(R.string.homeVacationActiveBanner), FtColors.Cyan) { vm.alert(title, msg) }
        } else if (s.vacationMode && s.vacationStart != null) {
            Banner(
                tr(R.string.homeVacationPlanned, "start" to Fmt.date(s.vacationStart), "end" to (s.vacationEnd?.let { Fmt.date(it) } ?: "–")),
                Color(0xFF38BDF8), null,
            )
        }

    }

    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(RingSize), contentAlignment = Alignment.Center) {
            // Glatter Bogen mit runden Enden (bewusst keine wandernde Welle: der Ring ist eine Uhr, kein Ladevorgang)
            val animated by animateFloatAsState(progress, animationSpec = tween(600), label = "ring")
            Canvas(Modifier.size(RingSize)) {
                val stroke = RingStroke.toPx()
                val inset = stroke / 2
                val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
                val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)
                // Spur und Bogen mit kleiner Lücke dazwischen, beide mit runden Enden (Expressive-Fortschritt ohne Welle)
                val radius = (size.width - stroke) / 2f
                val gapDeg = Math.toDegrees(((stroke + RingGap.toPx()) / radius).toDouble()).toFloat()
                val sweep = 360f * animated
                val round = Stroke(stroke, cap = StrokeCap.Round)
                when {
                    animated <= 0f -> drawArc(FtColors.Border, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                    animated >= 1f -> drawArc(ringColor, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
                    else -> {
                        val trackSweep = 360f - sweep - 2 * gapDeg
                        if (trackSweep > 0f) drawArc(FtColors.Border, -90f + sweep + gapDeg, trackSweep, false, topLeft, arcSize, style = round)
                        drawArc(ringColor, -90f, sweep, false, topLeft, arcSize, style = round)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                when {
                    vacActive -> {
                        CircleLabel(tr(R.string.circleVacationLabel), FtColors.Cyan)
                        Text("🌴", fontSize = 46.sp)
                        CircleSub(tr(R.string.circleVacationSub), FtColors.SubText)
                    }
                    s.isFasting -> {
                        CircleLabel(tr(phaseFor(elapsed)), FtColors.SubText)
                        CircleTime(Fmt.hms(elapsed))
                        val goalAt = s.startTime!!.plus(Duration.ofHours(target.toLong()))
                        CircleSub(tr(R.string.circleGoalAt, "hours" to target, "time" to Fmt.time(goalAt)), Color(0xFFFF8A65))
                    }
                    s.isEating -> {
                        CircleLabel(tr(R.string.phaseEating), FtColors.Eat)
                        CircleTime(Fmt.hms(eatElapsed))
                        CircleSub(tr(R.string.circleRemaining, "time" to Fmt.hms((eatTargetMs - eatElapsed).coerceAtLeast(0))), FtColors.Eat)
                    }
                    pending -> {
                        CircleLabel(tr(R.string.circleJokerLabel), FtColors.Joker)
                        Icon(Icons.Filled.ConfirmationNumber, null, tint = FtColors.Joker, modifier = Modifier.size(36.dp))
                        CircleSub(tr(R.string.circleJokerSub), FtColors.SubText)
                    }
                    else -> {
                        CircleLabel(tr(R.string.phaseReady), FtColors.SubText)
                        Text(tr(R.string.phaseGo), style = MaterialTheme.typography.headlineMedium, color = FtColors.Text)
                    }
                }
            }
        }

        if (!s.isFasting && !s.isEating && !pending && s.useFixedWindow && !vacActive) {
            Row(Modifier.padding(top = 8.dp).background(FtColors.Border, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(R.string.windowRange, "start" to Fmt.minutes(s.windowStartMin), "end" to Fmt.minutes(s.windowEndMin)), color = FtColors.SubText, fontSize = 13.sp)
                if (s.notifyPre60 || s.notifyPre30 || s.notifyExact) {
                    Icon(Icons.Outlined.NotificationsActive, null, tint = FtColors.SubText, modifier = Modifier.padding(start = 4.dp).size(14.dp))
                }
            }
        }

    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (s.pendingJokerDate != null && !s.isFasting) {
            FtCard(Modifier.fillMaxWidth(), border = FtColors.Joker.copy(alpha = 0.3f), container = FtColors.Joker.copy(alpha = 0.10f)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.ConfirmationNumber, null, tint = FtColors.Joker, modifier = Modifier.size(32.dp))
                    Text(tr(R.string.jokerPendingTitle), color = FtColors.Joker, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 12.dp))
                    Text(tr(R.string.jokerPendingDesc), color = FtColors.SubText, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    TextButton(onClick = vm::discardPendingJokerPressed, modifier = Modifier.padding(top = 8.dp)) {
                        Text(tr(R.string.jokerPendingDiscard), color = FtColors.Muted)
                    }
                }
            }
        } else {
            if (!s.isFasting && !s.isEating) {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 18.dp)
                        .background(FtColors.Card, RoundedCornerShape(24.dp))
                        .border(1.dp, FtColors.Border, RoundedCornerShape(24.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val label = if (s.weekdayGoalsEnabled)
                        tr(R.string.targetChooseDay, "day" to engine.today().dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()).uppercase())
                    else tr(R.string.targetChoose)
                    Text(label, color = FtColors.SubText, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp, start = 10.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(onClick = { vm.setTodayTarget(target - 1) }, enabled = target > (if (s.weekdayGoalsEnabled) WEEKDAY_TARGET_MIN else 1), modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Remove, "-") }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${target}h", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Text("$target:${24 - target}", color = FtColors.SubText, fontSize = 12.sp)
                        }
                        FilledTonalIconButton(onClick = { vm.setTodayTarget(target + 1) }, modifier = Modifier.size(48.dp)) { Icon(Icons.Outlined.Add, "+") }
                    }
                }
            }

            if (s.isFasting) {
                // Getönte dunkle Fläche mit roter Schrift + dezenter roter Schein (wie 3.x)
                Button(
                    onClick = vm::stopFastPressed,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(0.8f).height(60.dp)
                        .shadow(8.dp, RoundedCornerShape(30.dp), ambientColor = FtColors.Red, spotColor = FtColors.Red),
                    border = androidx.compose.foundation.BorderStroke(1.dp, FtColors.Border),
                    colors = ButtonDefaults.buttonColors(containerColor = FtColors.Card, contentColor = FtColors.Red),
                ) {
                    Icon(Icons.Filled.Stop, null, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(10.dp))
                    Text(tr(R.string.btnStopFasting), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = vm::startFastPressed, shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(0.8f).height(60.dp)
                        .shadow(10.dp, RoundedCornerShape(30.dp), ambientColor = FtColors.Orange, spotColor = FtColors.Orange),
                    colors = ButtonDefaults.buttonColors(containerColor = FtColors.Orange, contentColor = Color.White),
                ) {
                    Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(26.dp)); Spacer(Modifier.width(10.dp))
                    Text(tr(R.string.btnStartFasting), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (!s.isFasting && !s.isEating && !vacActive) {
                Button(
                    onClick = vm::startEatingManually,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(top = 14.dp).fillMaxWidth(0.8f).heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FtColors.Eat.copy(alpha = 0.1f), contentColor = FtColors.Eat),
                    border = androidx.compose.foundation.BorderStroke(1.dp, FtColors.Eat.copy(alpha = 0.3f)),
                ) {
                    Icon(Icons.Outlined.Restaurant, null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.btnStartEating), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }

            if (!vacActive) {
                // Zweitaktion: lila getönte Fläche
                Button(
                    onClick = vm::useJokerPressed,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.padding(top = 18.dp).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FtColors.Joker.copy(alpha = 0.1f), contentColor = FtColors.Joker),
                    border = androidx.compose.foundation.BorderStroke(1.dp, FtColors.Joker.copy(alpha = 0.2f)),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Filled.ConfirmationNumber, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.btnUseJoker), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Startzeit anzeigen/korrigieren (Fasten oder Essenszeit)
        val runningStart = if (s.isFasting) s.startTime else if (s.isEating) s.eatingStartTime else null
        if (runningStart != null) {
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr(R.string.startedAt, "time" to Fmt.shortDateTime(runningStart)), color = FtColors.Muted, fontSize = 14.sp)
                IconButton(onClick = { editStart = true }) { Icon(Icons.Outlined.Edit, tr(R.string.adjustStartTime), tint = FtColors.SubText, modifier = Modifier.size(18.dp)) }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    }
    }
    }

    if (editStart) {
        val initial = (if (s.isFasting) s.startTime else s.eatingStartTime) ?: Instant.now()
        var temp by remember { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = { editStart = false },
            title = { Text(tr(R.string.adjustStartTime)) },
            text = { Column { DateTimeField(tr(R.string.startTimeLabel), temp, { temp = it }) } },
            confirmButton = { TextButton(onClick = { vm.adjustRunningStart(temp); editStart = false }) { Text(tr(R.string.btnSave)) } },
            dismissButton = { TextButton(onClick = { editStart = false }) { Text(tr(R.string.btnCancel)) } },
        )
    }
    if (showSerieInfo) SerieInfoDialog(vm, s) { showSerieInfo = false }
    if (showJokerInfo) JokerInfoDialog(vm, s) { showJokerInfo = false }
}

@Composable
private fun StatBox(
    modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, iconColor: Color,
    label: String, labelColor: Color, value: String, unit: String, border: Color = FtColors.Border, onClick: () -> Unit,
) {
    Row(
        modifier
            .heightIn(min = 72.dp)
            .background(FtColors.Card, RoundedCornerShape(20.dp))
            .border(1.dp, border, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = iconColor, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label, color = labelColor, style = MaterialTheme.typography.labelMedium)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(value, color = FtColors.Text, style = MaterialTheme.typography.headlineSmall)
                Text(" $unit", color = FtColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 3.dp))
            }
        }
    }
}

@Composable
private fun Banner(text: String, color: Color, onClick: (() -> Unit)?) {
    Box(
        Modifier.padding(top = 12.dp).fillMaxWidth()
            .background(color.copy(alpha = 0.15f), RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontSize = 13.sp, textAlign = TextAlign.Center) }
}

private val RingSize = 260.dp
private val RingStroke = 20.dp
private val RingGap = 6.dp

@Composable private fun CircleLabel(t: String, c: Color) =
    Text(t.uppercase(), color = c, fontSize = 12.sp, fontWeight = FontWeight.Normal, letterSpacing = 1.667.sp, textAlign = TextAlign.Center, maxLines = 2,
        modifier = Modifier.padding(horizontal = 28.dp).padding(bottom = 5.dp))

@Composable private fun CircleTime(t: String) =
    Text(t, color = Color.White, fontSize = 42.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))

@Composable private fun CircleSub(t: String, c: Color) =
    Text(t, color = c, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 5.dp))


@Composable
private fun breakdownWords(days: Int): String {
    val y = days / 365; val m = (days % 365) / 30; val w = ((days % 365) % 30) / 7; val d = ((days % 365) % 30) % 7
    val parts = mutableListOf<String>()
    if (y > 0) parts += "$y " + tr(if (y == 1) R.string.yearSingular else R.string.yearPlural)
    if (m > 0) parts += "$m " + tr(if (m == 1) R.string.monthSingular else R.string.monthPlural)
    if (w > 0) parts += "$w " + tr(if (w == 1) R.string.weekSingular else R.string.weekPlural)
    if (d > 0) parts += "$d " + tr(if (d == 1) R.string.daySingular else R.string.dayPlural)
    return parts.joinToString(", ")
}

@Composable
private fun SerieBlock(title: String, days: Int, color: Color, extra: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).background(Color(0xFF0F172A), RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text(title, color = FtColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Text("$days ${tr(R.string.dayPlural)}", color = color, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text("${days / 7} ${tr(R.string.weekPlural)}", color = FtColors.SubText, fontSize = 14.sp)
        if (days >= 7) Text(breakdownWords(days), color = FtColors.Muted, fontSize = 12.sp)
        extra()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SerieInfoDialog(vm: AppViewModel, s: AppState, onDismiss: () -> Unit) {
    val run = remember(s) { vm.stats.overview(s).longestRun }
    InfoDialog(tr(R.string.statsSeriesOverview), onDismiss) {
        SerieBlock(tr(R.string.serieCurrentCaps), s.streak, FtColors.Orange)
        SerieBlock(tr(R.string.statsLongestStreakCaps), s.longestStreak, Color(0xFFFF8A65)) {
            run?.let { Text("📅 ${Fmt.shortDate(it.from)} – ${Fmt.shortDate(it.to)}", color = FtColors.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp)) }
            val appStart = s.history.minByOrNull { it.start }?.let { Fmt.date(it.start) } ?: "–"
            Text(
                tr(R.string.historyOriginInfo, "origin" to (s.fastingOriginDate?.let { Fmt.date(it) } ?: "–"), "appStart" to appStart),
                color = FtColors.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (s.streak > 0 && s.longestStreak > 0) {
            Column(Modifier.fillMaxWidth().background(Color(0xFF0F172A), RoundedCornerShape(16.dp)).padding(14.dp)) {
                Text(tr(R.string.serieProgressCaps), color = FtColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
                val atHigh = s.streak >= s.longestStreak
                LinearProgressIndicator(
                    progress = { (s.streak.toFloat() / s.longestStreak).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(), color = if (atHigh) FtColors.Green else FtColors.Orange, trackColor = Color(0xFF1E293B),
                )
                Text(
                    if (atHigh) tr(R.string.streakAllTimeHigh) else tr(R.string.streakToRecord, "days" to s.longestStreak - s.streak),
                    color = FtColors.SubText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

@Composable
fun JokerInfoDialog(vm: AppViewModel, s: AppState, onDismiss: () -> Unit) {
    InfoDialog(tr(R.string.jokerInfoTitle1) + " " + tr(R.string.jokerInfoTitle2), onDismiss) {
        InfoBlock(tr(R.string.jokerInfoEarnHead), tr(R.string.jokerInfoEarnBody))
        InfoBlock(tr(R.string.jokerInfoBonusHead), tr(R.string.jokerInfoBonusBody))
        InfoBlock(tr(R.string.jokerInfoVacationHead), tr(R.string.jokerInfoVacationBody))
        InfoBlock(tr(R.string.jokerInfoExpiryHead), tr(R.string.jokerInfoExpiryBody))
        InfoBlock(tr(R.string.jokerInfoImportHead), tr(R.string.jokerInfoImportBody))
        InfoBlock(tr(R.string.jokerInfoLimitHead), tr(R.string.jokerInfoLimitBody))
        InfoBlock(tr(R.string.jokerInfoSupplyHead), tr(R.string.jokerInfoSupplyBody))
        InfoBlock(tr(R.string.infoPhasesHead), tr(R.string.infoPhasesBody), FtColors.Amber)
        val imp = s.importedJokersDate
        if (s.importedJokers > 0 && imp != null) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().background(FtColors.Joker.copy(alpha = 0.1f), RoundedCornerShape(8.dp)).padding(10.dp)) {
                Text(
                    tr(
                        R.string.jokerImportLegacy,
                        "remaining" to JokerRules.importRemaining(s.importedJokers, imp, s.importedJokersSpent, vm.engine.now()),
                        "orig" to s.importedJokers,
                        "date" to (JokerRules.importExpiry(imp)?.let { Fmt.date(it) } ?: "–"),
                    ),
                    color = FtColors.Joker, fontSize = 12.sp,
                )
            }
        }
    }
}

