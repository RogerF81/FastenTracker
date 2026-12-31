package de.fasten.tracker.v4.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import de.fasten.tracker.v4.domain.AppState
import java.io.File
import java.time.ZoneId

/**
 * Persistiert den kompletten Zustand als JSON (gleiches Format wie der RN-Speicherschlüssel
 * fastingState_apk_v1). AtomicFile schützt vor halb geschriebenen Dateien.
 */
class StateStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "state.json"))
    private val lock = Any()

    fun load(zone: ZoneId = ZoneId.systemDefault()): AppState? = synchronized(lock) {
        try {
            if (!file.baseFile.exists()) return null
            BackupCodec.decodeStateString(String(file.readFully(), Charsets.UTF_8), zone)
        } catch (e: Exception) {
            Log.e("FT4", "State laden fehlgeschlagen", e)
            // Unlesbare Datei aufheben, bevor der nächste Speichervorgang sie überschreibt
            runCatching { file.baseFile.copyTo(File(file.baseFile.parentFile, "state-defekt-${System.currentTimeMillis()}.json")) }
            null
        }
    }

    /** [state] wird erst innerhalb der Sperre gelesen, damit nie ein älterer Stand einen neueren überschreibt. */
    fun save(zone: ZoneId = ZoneId.systemDefault(), state: () -> AppState): Unit = synchronized(lock) {
        val bytes = BackupCodec.encodeStateString(state(), zone).toByteArray(Charsets.UTF_8)
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.e("FT4", "State speichern fehlgeschlagen", e)
        }
    }
}
