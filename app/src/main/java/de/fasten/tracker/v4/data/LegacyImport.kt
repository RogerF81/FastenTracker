package de.fasten.tracker.v4.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import de.fasten.tracker.v4.domain.AppState
import java.time.ZoneId

/**
 * Übernimmt beim ersten Start die Daten der React-Native-Version (3.x).
 *
 * v4 hat denselben Paketnamen wie 3.x und installiert sich als Update darüber. Die alte App speicherte
 * ihren Zustand per AsyncStorage in der SQLite-Datenbank „RKStorage“ (Tabelle catalystLocalStorage),
 * Schlüssel „fastingState_apk_v1“ – dasselbe Format, das auch der Backup-Import versteht.
 * Die alte Datenbank wird nur gelesen, nie verändert oder gelöscht.
 */
object LegacyImport {
    private const val DB_NAME = "RKStorage"
    private const val TABLE = "catalystLocalStorage"

    fun read(ctx: Context, zone: ZoneId = ZoneId.systemDefault()): AppState? {
        val file = ctx.getDatabasePath(DB_NAME)
        if (!file.exists()) return null
        return try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT value FROM $TABLE WHERE key = ?", arrayOf(BackupCodec.STATE_KEY)).use { c ->
                    if (c.moveToFirst()) c.getString(0)?.let { BackupCodec.decodeStateString(it, zone) } else null
                }
            }
        } catch (e: Exception) {
            Log.w("FT4", "3.x-Daten konnten nicht gelesen werden", e)
            null
        }
    }
}
