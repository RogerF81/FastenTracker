package de.fasten.tracker.v4.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import de.fasten.tracker.v4.data.BackupCodec
import de.fasten.tracker.v4.domain.AppState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Wöchentliches Backup ohne Zutun: Der Nutzer wählt einmal einen Ordner (Drive, Downloads …),
 * danach schreibt die App zur eingestellten Zeit selbst eine Datei hinein und behält die letzten [KEEP].
 * Die Ordnerfreigabe ist gerätegebunden und liegt daher in SharedPreferences, nicht im App-Zustand.
 */
object AutoBackup {
    private const val PREFS = "auto_backup"
    private const val KEY_URI = "treeUri"
    private const val KEY_LAST = "lastSuccess"
    private const val PREFIX = "fastentracker_backup_"
    const val KEEP = 8

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun folder(ctx: Context): Uri? = prefs(ctx).getString(KEY_URI, null)?.let(Uri::parse)

    fun folderName(ctx: Context): String? = folder(ctx)?.let { runCatching { DocumentFile.fromTreeUri(ctx, it)?.name }.getOrNull() }

    fun lastSuccess(ctx: Context): Instant? = prefs(ctx).getLong(KEY_LAST, 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli)

    fun setFolder(ctx: Context, uri: Uri?) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        folder(ctx)?.let { old -> runCatching { ctx.contentResolver.releasePersistableUriPermission(old, flags) } }
        if (uri != null) ctx.contentResolver.takePersistableUriPermission(uri, flags)
        prefs(ctx).edit().putString(KEY_URI, uri?.toString()).apply()
    }

    /** @return true, wenn die Datei geschrieben wurde. Ohne Ordner oder bei Fehlern false. */
    fun write(ctx: Context, s: AppState, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val tree = folder(ctx) ?: return false
        return try {
            val dir = DocumentFile.fromTreeUri(ctx, tree) ?: return false
            if (!dir.canWrite()) return false
            val name = "$PREFIX${LocalDate.now(zone)}.json"
            dir.findFile(name)?.delete()
            val file = dir.createFile("application/json", name) ?: return false
            ctx.contentResolver.openOutputStream(file.uri, "wt")?.use { it.write(BackupCodec.encodeBackup(s, zone).toByteArray()) } ?: return false
            // Aufräumen: nur die neuesten KEEP Dateien behalten (Dateiname enthält das Datum → alphabetisch = zeitlich)
            dir.listFiles()
                .filter { it.name?.startsWith(PREFIX) == true && it.name?.endsWith(".json") == true }
                .sortedByDescending { it.name }
                .drop(KEEP)
                .forEach { it.delete() }
            prefs(ctx).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            true
        } catch (e: Exception) {
            Log.w("FT4", "Automatisches Backup fehlgeschlagen", e)
            false
        }
    }
}
