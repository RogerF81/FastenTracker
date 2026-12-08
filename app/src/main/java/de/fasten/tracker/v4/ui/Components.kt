package de.fasten.tracker.v4.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.ui.theme.FtColors
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

@Composable
fun FtCard(
    modifier: Modifier = Modifier,
    border: Color = FtColors.Border,
    container: Color = FtColors.Card,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    val colors = CardDefaults.cardColors(containerColor = container)
    val b = BorderStroke(1.dp, border)
    if (onClick != null) {
        Card(onClick = onClick, modifier = modifier, shape = shape, colors = colors, border = b) { Column(Modifier.padding(16.dp), content = content) }
    } else {
        Card(modifier = modifier, shape = shape, colors = colors, border = b) { Column(Modifier.padding(16.dp), content = content) }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier.padding(top = 20.dp, bottom = 8.dp, start = 4.dp),
        color = FtColors.SubText, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
    )
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = if (enabled) FtColors.Text else FtColors.Muted)
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
fun ValueRow(label: String, value: String, valueColor: Color = FtColors.Text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = FtColors.SubText, fontSize = 14.sp)
        Text(value, color = valueColor, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

// ---------------------------------------------------------------- Datum/Uhrzeit

/** Datum- und Uhrzeit-Knopf nebeneinander, jeweils mit nativem M3-Picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateTimeField(label: String, value: Instant, onChange: (Instant) -> Unit, showNow: Boolean = true) {
    val zone = Fmt.zone
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    val zdt = value.atZone(zone)

    Text(label, color = FtColors.SubText, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.CalendarMonth, null); Spacer(Modifier.width(6.dp)); Text(Fmt.date(value))
        }
        OutlinedButton(onClick = { pickTime = true }, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Schedule, null); Spacer(Modifier.width(6.dp)); Text(Fmt.time(value))
        }
    }
    if (showNow) {
        AssistChip(onClick = { onChange(Instant.now().truncatedTo(ChronoUnit.MINUTES)) }, label = { Text(tr(R.string.pickerNow)) })
    }

    if (pickDate) {
        val utcMillis = zdt.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val st = rememberDatePickerState(initialSelectedDateMillis = utcMillis)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    st.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onChange(d.atTime(zdt.toLocalTime()).atZone(zone).toInstant())
                    }
                    pickDate = false
                }) { Text(tr(R.string.btnSet)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(tr(R.string.btnCancel)) } },
        ) { DatePicker(state = st) }
    }
    if (pickTime) {
        TimeDialog(zdt.hour, zdt.minute, onDismiss = { pickTime = false }) { h, m ->
            onChange(zdt.toLocalDate().atTime(LocalTime.of(h, m)).atZone(zone).toInstant())
            pickTime = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onSet: (Int, Int) -> Unit) {
    val st = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.timeLabel)) },
        text = { TimePicker(state = st) },
        confirmButton = { TextButton(onClick = { onSet(st.hour, st.minute) }) { Text(tr(R.string.btnSet)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.btnCancel)) } },
    )
}

/** Uhrzeit als Minuten des Tages (feste Fenster, Backup-Erinnerung). */
@Composable
fun TimeOfDayRow(label: String, minutes: Int, onChange: (Int) -> Unit, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled) { open = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = if (enabled) FtColors.Text else FtColors.Muted)
        Text(Fmt.minutes(minutes) + tr(R.string.timeSuffix), color = if (enabled) MaterialTheme.colorScheme.primary else FtColors.Muted, fontWeight = FontWeight.Bold)
    }
    if (open) TimeDialog(minutes / 60, minutes % 60, onDismiss = { open = false }) { h, m -> onChange(h * 60 + m); open = false }
}

/** Ein schlichter Info-Dialog mit scrollbarem Inhalt. */
@Composable
fun InfoDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // Gestaltung wie die 3.x-Modals: zentrierter oranger Titel, scrollbarer Inhalt, breiter oranger Knopf
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 640.dp)
                .background(FtColors.Card, RoundedCornerShape(28.dp))
                .border(1.dp, FtColors.Border, RoundedCornerShape(28.dp))
                .padding(20.dp),
        ) {
            Text(
                title, color = Color(0xFFFF8A65), fontSize = 22.sp, fontWeight = FontWeight.Bold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
            androidx.compose.material3.Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = FtColors.Orange, contentColor = Color.White),
            ) { Text(tr(R.string.understood), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
        }
    }
}

/** Farbig abgesetzte Info-Karte mit Akzentleiste links (Joker-Boni, Joker-Info). */
@Composable
fun AccentCard(head: String, body: String, color: Color, progress: Float? = null) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .clip(RoundedCornerShape(16.dp)).background(Color(0xFF243044)),
    ) {
        androidx.compose.foundation.layout.Box(Modifier.width(4.dp).fillMaxHeight().background(color))
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(head, color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(body, color = Color(0xFFCBD5E1), fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp))
            if (progress != null) FtBar(progress, color, Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
fun InfoBlock(head: String, body: String, headColor: Color = FtColors.Green) {
    Text(head, color = headColor, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
    Text(body, color = FtColors.SubText, fontSize = 14.sp, lineHeight = 20.sp)
}

fun LocalDate.isToday(): Boolean = this == LocalDate.now(Fmt.zone)

/** Schlichter Fortschrittsbalken wie in 3.x (ohne M3-Stopp-Punkt und Lücke). */
@Composable
fun FtBar(pct: Float, color: Color, modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 6.dp, track: Color = FtColors.Border) {
    androidx.compose.foundation.layout.Box(
        modifier.fillMaxWidth().height(height).background(track, RoundedCornerShape(50)),
    ) {
        val p = pct.coerceIn(0f, 1f)
        if (p > 0f) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(p).height(height).background(color, RoundedCornerShape(50)))
    }
}

/** Abschnittskopf wie in 3.x: Trennlinie, farbiges Symbol, weißer Titel, Auf-/Zuklappen. */
@Composable
fun FtSectionHeader(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconColor: Color,
    open: Boolean,
    showDivider: Boolean = true,
    onClick: () -> Unit,
) {
    if (showDivider) androidx.compose.material3.HorizontalDivider(Modifier.padding(top = 12.dp), color = FtColors.Card, thickness = 1.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = iconColor, modifier = Modifier.width(24.dp))
        Spacer(Modifier.width(14.dp))
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Icon(
            if (open) androidx.compose.material.icons.Icons.Outlined.ExpandLess else androidx.compose.material.icons.Icons.Outlined.ExpandMore,
            null, tint = FtColors.SubText,
        )
    }
}

/** Kartentitel innerhalb der Karte (Einstellungen), groß geschrieben und gesperrt wie in 3.x. */
@Composable
fun CardTitle(text: String) = Text(
    text.uppercase(), color = FtColors.SubText, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
    modifier = Modifier.padding(bottom = 8.dp),
)
