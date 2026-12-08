package de.fasten.tracker.v4.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * Ein-/Ausklapp-Zustand, der Tabwechsel und App-Neustarts überlebt.
 * rememberSaveable reicht dafür nicht: Beim Tabwechsel verlässt der Screen die Komposition
 * und der Zustand geht verloren. Gespeichert wird in eigenen SharedPreferences ("ui_state"),
 * die bewusst nicht ins Backup gehören (backup_rules sichert nur state.json).
 */
@Composable
fun rememberPersistentFlag(key: String, default: Boolean): MutableState<Boolean> {
    val prefs = LocalContext.current.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val state = remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
    LaunchedEffect(key, state.value) { prefs.edit().putBoolean(key, state.value).apply() }
    return state
}

private const val PREFS = "ui_state"
