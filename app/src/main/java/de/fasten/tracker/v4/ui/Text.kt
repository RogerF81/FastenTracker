package de.fasten.tracker.v4.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * Die Texte stammen 1:1 aus der RN-Version (translations.js) und behalten die benannten
 * Platzhalter %{name}. Ersetzt wird hier, statt Android-Positionsformate zu nutzen.
 */
fun fill(raw: String, args: Array<out Pair<String, Any?>>): String {
    var s = raw
    for ((k, v) in args) s = s.replace("%{$k}", v?.toString() ?: "")
    return s
}

fun Context.tr(@StringRes id: Int, vararg args: Pair<String, Any?>): String = fill(getString(id), args)

@Composable
fun tr(@StringRes id: Int, vararg args: Pair<String, Any?>): String = fill(stringResource(id), args)
