package de.fasten.tracker.v4.platform

import android.content.Context
import android.util.Log
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.MealType
import androidx.health.connect.client.records.NutritionRecord
import androidx.health.connect.client.records.metadata.Metadata
import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.HealthPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId

/**
 * Gleicht die Einträge aus [HealthPlan] mit Health Connect ab (Fastenstart, Fastenende, Joker – siehe dort,
 * inklusive der mit OmniHealth abgestimmten Namen).
 *  - Upsert über clientRecordId, nur geänderte Einträge werden geschrieben
 *  - Löschungen laufen nach dem Schreiben und werden bei Fehlschlag gemerkt
 * Aufrufe während eines laufenden Abgleichs gehen nicht verloren: der Kanal ist CONFLATED,
 * es wird immer mit dem neuesten Stand nachgezogen.
 */
class HealthSync(private val ctx: Context) {
    companion object {
        val PERMISSIONS = setOf(HealthPermission.getWritePermission(NutritionRecord::class))
        private const val PREFS = "hc"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requests = Channel<AppState>(Channel.CONFLATED)
    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        scope.launch { for (s in requests) runCatching { sync(s) }.onFailure { Log.w("FT4", "HC-Sync: ${it.message}") } }
    }

    fun isAvailable(): Boolean = HealthConnectClient.getSdkStatus(ctx) == HealthConnectClient.SDK_AVAILABLE

    suspend fun hasPermission(): Boolean = isAvailable() &&
            HealthConnectClient.getOrCreate(ctx).permissionController.getGrantedPermissions().containsAll(PERMISSIONS)

    fun request(s: AppState) {
        if (s.hcSyncEnabled) requests.trySend(s)
    }

    private suspend fun sync(s: AppState) {
        if (!isAvailable()) return
        val client = HealthConnectClient.getOrCreate(ctx)
        if (!client.permissionController.getGrantedPermissions().containsAll(PERMISSIONS)) return

        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val cutoff = now.minusSeconds(HealthPlan.WINDOW_DAYS * 86_400)
        val plan = HealthPlan.build(s, now, zone)
        val desired = plan.mapValues { it.value.endMs }

        val prev = readMap("written")
        var pending = readList("pending").toMutableSet()

        val changed = desired.filter { (id, ms) -> prev[id] != ms }
        if (changed.isNotEmpty()) {
            val records = changed.map { (id, ms) ->
                val end = Instant.ofEpochMilli(ms)
                val start = end.minusSeconds(60)
                NutritionRecord(
                    startTime = start,
                    startZoneOffset = zone.rules.getOffset(start),
                    endTime = end,
                    endZoneOffset = zone.rules.getOffset(end),
                    metadata = Metadata.manualEntry(clientRecordId = id, clientRecordVersion = now.toEpochMilli()),
                    name = plan.getValue(id).name,
                    mealType = MealType.MEAL_TYPE_UNKNOWN,
                )
            }
            withTimeout(15_000) { client.insertRecords(records) }
        }
        writeMap("written", desired)

        val vanished = prev.keys.filter { id ->
            id !in desired && HealthPlan.dayOf(id)?.atTime(12, 0)?.atZone(zone)?.toInstant()?.isAfter(cutoff) == true
        }
        pending.addAll(vanished)
        pending = pending.filter { it !in desired }.toMutableSet()
        if (pending.isNotEmpty()) {
            writeList("pending", pending)
            withTimeout(15_000) { client.deleteRecords(NutritionRecord::class, emptyList(), pending.toList()) }
            writeList("pending", emptySet())
        }
    }

    private fun readMap(key: String): Map<String, Long> = runCatching {
        val o = JSONObject(prefs.getString(key, "{}")!!)
        o.keys().asSequence().associateWith { o.getLong(it) }
    }.getOrDefault(emptyMap())

    private fun writeMap(key: String, m: Map<String, Long>) {
        prefs.edit().putString(key, JSONObject(m as Map<*, *>).toString()).apply()
    }

    private fun readList(key: String): List<String> = runCatching {
        val a = JSONArray(prefs.getString(key, "[]")!!)
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun writeList(key: String, l: Collection<String>) {
        prefs.edit().putString(key, JSONArray(l).toString()).apply()
    }
}