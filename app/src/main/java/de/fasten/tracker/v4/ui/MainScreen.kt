package de.fasten.tracker.v4.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.ShortNavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.fasten.tracker.v4.R
import de.fasten.tracker.v4.platform.HealthSync
import de.fasten.tracker.v4.ui.theme.FtColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MainScreen(vm: AppViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val tab by vm.tab.collectAsStateWithLifecycle()
    val dialogs by vm.dialogs.collectAsStateWithLifecycle()
    val exportRequest by vm.exportRequest.collectAsStateWithLifecycle()
    val undo by vm.undo.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // --- System-Dialoge
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportTo(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }
    val hcLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (granted.containsAll(HealthSync.PERMISSIONS)) vm.setHealthSync(true)
        else vm.alert(ctx.getString(R.string.hcTitle), ctx.getString(R.string.hcPermissionDenied))
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.setBackupFolder(uri)
    }

    val doExport = { exportLauncher.launch(vm.backupFileName()) }
    val doImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }
    val enableHealth: () -> Unit = {
        if (!vm.health.isAvailable()) vm.alert(ctx.getString(R.string.hcTitle), ctx.getString(R.string.hcUnavailable))
        else scope.launch {
            if (vm.health.hasPermission()) vm.setHealthSync(true) else hcLauncher.launch(HealthSync.PERMISSIONS)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(exportRequest, loaded) { if (exportRequest > 0 && loaded) doExport() }
    LaunchedEffect(undo) {
        val u = undo ?: return@LaunchedEffect
        vm.undoShown()
        snackbar.currentSnackbarData?.dismiss()
        val r = snackbar.showSnackbar(u.message, actionLabel = ctx.getString(R.string.undoAction), duration = SnackbarDuration.Short)
        if (r == SnackbarResult.ActionPerformed) vm.undoDelete()
    }

    // --- Zurück-Taste: erst zu Home, dann zweimal zum Beenden
    var lastBack by remember { mutableLongStateOf(0L) }
    BackHandler(enabled = tab != Tab.HOME) { vm.select(Tab.HOME) }
    BackHandler(enabled = tab == Tab.HOME) {
        val now = System.currentTimeMillis()
        if (now - lastBack < 2000) (ctx as? android.app.Activity)?.finish()
        else {
            lastBack = now
            Toast.makeText(ctx, ctx.getString(R.string.toastBackAgain), Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        containerColor = FtColors.Bg,
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(data, containerColor = FtColors.Border, contentColor = Color.White, actionColor = FtColors.Orange, shape = RoundedCornerShape(16.dp))
            }
        },
        topBar = {
            // Kopfzeile wie in 3.x: Logo + zweizeiliger Schriftzug, rechts der Einstellungs-Knopf
            Row(
                Modifier.fillMaxWidth().background(FtColors.Bg).statusBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.app_logo), null, Modifier.size(52.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("FASTEN", color = Color(0xFFF87332), fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, lineHeight = 30.sp)
                    Text("TRACKER", color = Color(0xFFE1F6F1), fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.5.sp, lineHeight = 16.sp)
                }
                val inSettings = tab == Tab.SETTINGS
                Box(
                    Modifier.size(48.dp)
                        .background(FtColors.Card, RoundedCornerShape(14.dp))
                        .border(1.dp, if (inSettings) FtColors.Orange else FtColors.Border, RoundedCornerShape(14.dp))
                        .clickable { vm.select(if (inSettings) Tab.HOME else Tab.SETTINGS) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (inSettings) Icons.Filled.Settings else Icons.Outlined.Settings,
                        ctx.getString(R.string.settingsTitle),
                        tint = if (inSettings) FtColors.Orange else FtColors.Text,
                    )
                }
            }
        },
        bottomBar = {
            // M3 Expressive: ShortNavigationBar (flach, Pillen-Indikator, Expressive-Motion)
            ShortNavigationBar(containerColor = FtColors.Card) {
                val colors = ShortNavigationBarItemDefaults.colors(
                    selectedIconColor = FtColors.Orange, selectedTextColorTopIconPosition = FtColors.Orange,
                    selectedIndicatorColor = FtColors.Orange.copy(alpha = 0.18f),
                    unselectedIconColor = FtColors.SubText, unselectedTextColor = FtColors.SubText,
                )
                NavItem(tab == Tab.STATS, tr(R.string.tabStats), Icons.Filled.BarChart, Icons.Outlined.BarChart, colors) { vm.select(Tab.STATS) }
                NavItem(tab == Tab.HOME, tr(R.string.tabHome), Icons.Filled.LocalFireDepartment, Icons.Outlined.LocalFireDepartment, colors) { vm.select(Tab.HOME) }
                NavItem(tab == Tab.HISTORY, tr(R.string.tabHistory), Icons.Filled.History, Icons.Outlined.History, colors) { vm.select(Tab.HISTORY) }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (!loaded) {
                LoadingIndicator(Modifier.align(Alignment.Center))
            } else when (tab) {
                Tab.HOME -> HomeScreen(vm, s)
                Tab.STATS -> StatsScreen(vm, s)
                Tab.HISTORY -> HistoryScreen(vm, s)
                Tab.SETTINGS -> SettingsScreen(
                    vm, s, onExport = doExport, onImport = doImport, onEnableHealth = enableHealth,
                    onPickBackupFolder = { folderLauncher.launch(null) },
                )
            }
        }
    }

    if (loaded && !s.onboardingDone && dialogs.isEmpty()) {
        OnboardingScreen(vm, s, onImport = doImport)
    }

    // Kurze Bestätigungs-Vibration bei Joker-/Bonus-Meldungen (wie Haptics.notificationAsync in RN)
    val haptics = LocalHapticFeedback.current
    val top = dialogs.firstOrNull()
    LaunchedEffect(top) { if (top?.haptic == true) haptics.performHapticFeedback(HapticFeedbackType.Confirm) }

    top?.let { d -> DialogHost(d, vm) }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NavItem(
    selected: Boolean, label: String,
    filled: androidx.compose.ui.graphics.vector.ImageVector, outlined: androidx.compose.ui.graphics.vector.ImageVector,
    colors: androidx.compose.material3.NavigationItemColors, onClick: () -> Unit,
) {
    ShortNavigationBarItem(
        selected = selected, onClick = onClick,
        icon = { Icon(if (selected) filled else outlined, null) },
        label = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        colors = colors,
    )
}

/** Zeigt den obersten Dialog der Warteschlange; bis zu drei Knöpfe wie Alert.alert in RN. */
@Composable
private fun DialogHost(d: UiDialog, vm: AppViewModel) {
    val cancel = d.buttons.firstOrNull { it.style == UiButton.Style.CANCEL }
    val others = d.buttons.filter { it !== cancel }
    AlertDialog(
        onDismissRequest = { vm.dismissTop(cancel?.action ?: {}) },
        title = { Text(d.title) },
        text = { Text(d.message, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            // Mehr als zwei Aktionen untereinander, damit nichts abgeschnitten wird
            Column(horizontalAlignment = Alignment.End) {
                others.forEach { b ->
                    TextButton(
                        onClick = { vm.dismissTop(b.action) },
                        colors = if (b.style == UiButton.Style.DESTRUCTIVE) ButtonDefaults.textButtonColors(contentColor = FtColors.Red) else ButtonDefaults.textButtonColors(),
                    ) { Text(b.label, textAlign = androidx.compose.ui.text.style.TextAlign.End) }
                }
                if (cancel != null) TextButton(onClick = { vm.dismissTop(cancel.action) }) { Text(cancel.label, color = FtColors.SubText) }
            }
        },
    )
}

