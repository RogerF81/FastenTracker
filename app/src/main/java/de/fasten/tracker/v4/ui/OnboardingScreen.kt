package de.fasten.tracker.v4.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.ui.theme.FtColors
import kotlinx.coroutines.launch

/**
 * Einführung beim ersten Start: vier kurze Seiten statt eines langen Textes.
 * 1 Willkommen · 2 Serie & Gnadenfrist · 3 Joker · 4 Ziel wählen, Daten übernehmen, los geht's.
 * Die Details zu allen Joker-Regeln bleiben im Info-Fenster bzw. unter Verlauf › Wochen-Fortschritt.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingScreen(vm: AppViewModel, s: AppState, onImport: () -> Unit) {
    val pages = 4
    val pager = rememberPagerState { pages }
    val scope = rememberCoroutineScope()
    var migrate by remember { mutableStateOf(false) }
    var streak by remember { mutableStateOf("") }
    var jokers by remember { mutableStateOf("") }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Column(Modifier.fillMaxSize().background(FtColors.Bg).safeDrawingPadding().padding(24.dp)) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    when (page) {
                        0 -> {
                            Image(painterResource(R.drawable.app_logo), null, Modifier.size(140.dp))
                            Spacer(Modifier.height(24.dp))
                            PageTitle(tr(R.string.onboardWelcome))
                            PageText(tr(R.string.onboardIntro))
                        }
                        1 -> {
                            PageIcon(Icons.Filled.LocalFireDepartment, FtColors.Orange)
                            PageTitle(tr(R.string.onboardStreakHead))
                            PageText(tr(R.string.onboardStreakBody))
                            Spacer(Modifier.height(20.dp))
                            PageCard(tr(R.string.onboardGraceHead), tr(R.string.onboardGraceBody), FtColors.Cyan)
                        }
                        2 -> {
                            PageIcon(Icons.Filled.ConfirmationNumber, FtColors.Joker)
                            PageTitle(tr(R.string.onboardJokerHead))
                            PageText(tr(R.string.onboardJokerBody))
                            Spacer(Modifier.height(20.dp))
                            PageCard(tr(R.string.onboardBonusHead), tr(R.string.onboardBonusBody), FtColors.Amber)
                        }
                        else -> {
                            PageTitle(tr(R.string.onboardGoalTitle))
                            PageText(tr(R.string.onboardGoalText))
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 16.dp)) {
                                FilledTonalIconButton(onClick = { vm.setTarget(s.targetHours - 1) }, modifier = Modifier.size(52.dp)) { Icon(Icons.Outlined.Remove, "-") }
                                Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("${s.targetHours}h", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                                    Text("${s.targetHours}:${24 - s.targetHours}", color = FtColors.SubText, fontSize = 13.sp)
                                }
                                FilledTonalIconButton(onClick = { vm.setTarget(s.targetHours + 1) }, modifier = Modifier.size(52.dp)) { Icon(Icons.Outlined.Add, "+") }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(tr(R.string.onboardDataTitle), color = FtColors.SubText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            OutlinedButton(onClick = onImport, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp)) {
                                Text(tr(R.string.btnPickBackup))
                            }
                            TextButton(onClick = { migrate = !migrate }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(tr(R.string.onboardMigrateToggle), color = FtColors.SubText)
                            }
                            if (migrate) {
                                OutlinedTextField(streak, { streak = it.filter(Char::isDigit) }, label = { Text(tr(R.string.migrationCurrentStreak)) },
                                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(jokers, { jokers = it.filter(Char::isDigit) }, label = { Text(tr(R.string.migrationJokerCount)) },
                                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                            }
                        }
                    }
                }
            }

            // Seitenpunkte
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center) {
                repeat(pages) { i ->
                    val w by animateDpAsState(if (pager.currentPage == i) 22.dp else 8.dp, label = "dot")
                    Box(
                        Modifier.padding(horizontal = 4.dp).height(8.dp).width(w)
                            .background(if (pager.currentPage == i) FtColors.Orange else FtColors.Border, RoundedCornerShape(50)),
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (pager.currentPage > 0) {
                    TextButton(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(tr(R.string.onboardBack), color = FtColors.SubText)
                    }
                } else {
                    TextButton(onClick = { scope.launch { pager.animateScrollToPage(pages - 1) } }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(tr(R.string.onboardSkipIntro), color = FtColors.SubText)
                    }
                }
                Spacer(Modifier.weight(1f))
                val last = pager.currentPage == pages - 1
                Button(
                    onClick = {
                        if (!last) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                        else {
                            val st = streak.toIntOrNull()
                            if (migrate && st != null) vm.applyMigration(st, jokers.toIntOrNull() ?: 0) else vm.finishOnboarding()
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = FtColors.Orange, contentColor = Color.White),
                    modifier = Modifier.heightIn(min = 52.dp),
                ) {
                    Text(tr(if (!last) R.string.onboardNext else if (migrate && streak.isNotBlank()) R.string.migrationApply else R.string.onboardStart), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable private fun PageIcon(icon: ImageVector, color: Color) {
    Box(Modifier.size(96.dp).background(color.copy(alpha = 0.12f), RoundedCornerShape(32.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color, modifier = Modifier.size(52.dp))
    }
    Spacer(Modifier.height(24.dp))
}

@Composable private fun PageTitle(t: String) =
    Text(t, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

@Composable private fun PageText(t: String) =
    Text(t, color = Color(0xFFCBD5E1), fontSize = 16.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))

@Composable private fun ColumnScope.PageCard(head: String, body: String, color: Color) = AccentCard(head, body, color)
