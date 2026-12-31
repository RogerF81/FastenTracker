package de.fasten.tracker.v4.data

import de.fasten.tracker.v4.domain.AppState
import de.fasten.tracker.v4.domain.EntryType
import de.fasten.tracker.v4.domain.FastEntry
import de.fasten.tracker.v4.domain.JokerBatch
import de.fasten.tracker.v4.domain.JokerLogEntry
import de.fasten.tracker.v4.domain.VacationUse
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MAX
import de.fasten.tracker.v4.domain.WEEKDAY_TARGET_MIN
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Liest und schreibt das Speicher-/Backup-Format der React-Native-Version.
 * Ein RN-Backup ist ein AsyncStorage-Dump: { "fastingState_apk_v1": "<JSON als String>", ... }.
 * FastenTracker 4 exportiert im selben Format → Backups funktionieren in beide Richtungen.
 */
object BackupCodec {
    const val STATE_KEY = "fastingState_apk_v1"
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val pretty = Json { prettyPrint = true }

    class InvalidBackup(msg: String) : Exception(msg)

    /** Akzeptiert einen AsyncStorage-Dump oder direkt das State-Objekt. */
    fun decodeBackup(text: String, zone: ZoneId): AppState {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse { throw InvalidBackup("no json object") }
        val stateEl = root[STATE_KEY]
        val stateObj = when {
            stateEl is JsonPrimitive && stateEl.isString -> json.parseToJsonElement(stateEl.content).jsonObject
            stateEl is JsonObject -> stateEl
            root.containsKey("history") -> root
            else -> throw InvalidBackup("missing $STATE_KEY")
        }
        return decodeState(stateObj, zone)
    }

    fun encodeBackup(s: AppState, zone: ZoneId): String {
        val dump = buildJsonObject {
            put(STATE_KEY, json.encodeToString(JsonObject.serializer(), encodeState(s, zone)))
            put("exportedBy", "FastenTracker4")
        }
        return pretty.encodeToString(JsonObject.serializer(), dump)
    }

    fun encodeStateString(s: AppState, zone: ZoneId): String = json.encodeToString(JsonObject.serializer(), encodeState(s, zone))
    fun decodeStateString(text: String, zone: ZoneId): AppState = decodeState(json.parseToJsonElement(text).jsonObject, zone)

    // ---------------------------------------------------------------- Decode

    fun decodeState(p: JsonObject, zone: ZoneId): AppState {
        val history = (p["history"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::decodeEntry) }
            .sortedByDescending { it.end }
        val hasImport = p.containsKey("importedJokers") && p["importedJokers"] !is JsonNull
        return AppState(
            isFasting = p.bool("isFasting") ?: false,
            startTime = p.instant("startTime"),
            isEating = p.bool("isEating") ?: false,
            eatingStartTime = p.instant("eatingStartTime"),
            history = history,
            targetHours = p.long("targetHours")?.toInt() ?: 16,
            streak = p.long("streak")?.toInt() ?: 0,
            longestStreak = p.long("longestStreak")?.toInt() ?: (p.long("streak")?.toInt() ?: 0),
            longestFastMs = p.long("longestFastMs") ?: 0,
            pendingComeback = p.bool("pendingComeback") ?: false,
            lastSuccessDate = p.date("lastSuccessDate"),
            brokenStreak = p.long("brokenStreak")?.toInt() ?: 0,
            brokenDate = p.date("brokenDate"),
            brokenWeeksClean = p.long("brokenWeeksClean")?.toInt() ?: 0,
            weeksClean = p.long("weeksClean")?.toInt() ?: 0,
            jokerBatches = (p["jokerBatches"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::decodeBatch) },
            // Altstand ohne Batch-System: bisherige Joker werden zum Import-Pool
            importedJokers = if (hasImport) p.long("importedJokers")?.toInt() ?: 0 else p.long("jokers")?.toInt() ?: 0,
            importedJokersDate = if (hasImport) p.instant("importedJokersDate") else Instant.now(),
            importedJokersSpent = p.long("importedJokersSpent")?.toInt() ?: 0,
            vacationMode = p.bool("vacationMode") ?: false,
            vacationStart = p.instant("vacationStartDate"),
            vacationEnd = p.instant("vacationEndDate"),
            vacationsUsed = (p["vacationsUsedThisYear"] as? JsonArray).orEmpty().mapNotNull { el ->
                when {
                    el is JsonPrimitive && el.isString -> parseInstant(el.content)?.let { VacationUse(it, 7) }
                    el is JsonObject -> el.instant("start")?.let { VacationUse(it, el.long("days")?.toInt() ?: 7) }
                    else -> null
                }
            },
            windowStartMin = p.minutesOfDay("windowStart", zone) ?: (20 * 60),
            windowEndMin = p.minutesOfDay("windowEnd", zone) ?: (12 * 60),
            useFixedWindow = p.bool("useFixedWindow") ?: true,
            notifyPre60 = p.bool("notifyPre60") ?: p.bool("notifyPre") ?: true,
            notifyPre30 = p.bool("notifyPre30") ?: p.bool("notifyPre") ?: true,
            notifyExact = p.bool("notifyExact") ?: true,
            backupReminderEnabled = p.bool("autoExportEnabled") ?: false,
            backupDay = p.long("autoExportDay")?.toInt() ?: 0,
            backupHour = p.long("autoExportHour")?.toInt() ?: 19,
            backupMinute = p.long("autoExportMinute")?.toInt() ?: 0,
            migrationDone = p.bool("migrationDone") ?: false,
            lastGraceDate = p.instant("lastGraceDate"),
            pendingJokerDate = p.date("pendingJokerDate"),
            lastBonusWeek = p.date("lastBonusWeek"),
            cleanRunMarker = (p["cleanRunMarker"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
            lastAnniversaryYear = p.long("lastAnniversaryYear")?.toInt(),
            jokerLog = (p["jokerLog"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val date = o.instant("date") ?: return@mapNotNull null
                JokerLogEntry(o.str("id") ?: date.toEpochMilli().toString(), date, o.long("delta")?.toInt() ?: 0, o.str("reason") ?: "")
            },
            fastingOriginDate = p.date("fastingOriginDate"),
            hcSyncEnabled = p.bool("hcSyncEnabled") ?: true,
            countdownEnabled = p.bool("countdownEnabled") ?: true,
            weekdayGoalsEnabled = p.bool("weekdayGoalsEnabled") ?: false,
            weekdayTargets = (p["weekdayTargets"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.longOrNull?.toInt()?.coerceIn(WEEKDAY_TARGET_MIN, WEEKDAY_TARGET_MAX) }
                ?.takeIf { it.size == 7 }
                ?: List(7) { (p.long("targetHours")?.toInt() ?: 16).coerceIn(WEEKDAY_TARGET_MIN, WEEKDAY_TARGET_MAX) },
            // Wer ein Backup mitbringt, braucht das Onboarding nicht mehr
            onboardingDone = true,
        )
    }

    private fun decodeEntry(o: JsonObject): FastEntry? {
        val start = o.instant("start") ?: return null
        val end = o.instant("end") ?: return null
        val type = when (o.str("type")) { "joker" -> EntryType.JOKER; "vacation" -> EntryType.VACATION; else -> EntryType.FAST }
        return FastEntry(
            id = o.str("id") ?: "${start.toEpochMilli()}",
            start = start, end = end,
            durationMs = o.long("duration") ?: (end.toEpochMilli() - start.toEpochMilli()),
            targetReached = o.bool("targetReached") ?: false,
            type = type,
            usedGrace = o.bool("usedGrace") ?: false,
        )
    }

    private fun decodeBatch(o: JsonObject): JokerBatch? {
        val earned = o.date("earnedDate") ?: return null
        val amount = o.long("amount")?.toInt() ?: return null
        val window = o["windowDays"].let { if (it == null || it is JsonNull) null else (it as JsonPrimitive).longOrNull?.toInt() }
        return JokerBatch(o.str("id") ?: "b${earned}-$amount", amount, earned, window, o.str("reason") ?: "unknown")
    }

    // ---------------------------------------------------------------- Encode

    fun encodeState(s: AppState, zone: ZoneId): JsonObject = buildJsonObject {
        put("schemaVersion", 2)
        put("isFasting", s.isFasting)
        putInstant("startTime", s.startTime)
        put("isEating", s.isEating)
        putInstant("eatingStartTime", s.eatingStartTime)
        put("history", buildJsonArray {
            s.history.forEach { e ->
                add(buildJsonObject {
                    put("id", e.id)
                    put("start", e.start.toString())
                    put("end", e.end.toString())
                    put("duration", e.durationMs)
                    put("targetReached", e.targetReached)
                    put("type", e.type.name.lowercase())
                    if (e.usedGrace) put("usedGrace", true)
                })
            }
        })
        put("targetHours", s.targetHours)
        put("streak", s.streak)
        put("longestStreak", s.longestStreak)
        put("longestFastMs", s.longestFastMs)
        put("pendingComeback", s.pendingComeback)
        putStr("lastSuccessDate", s.lastSuccessDate?.toString())
        put("weeksClean", s.weeksClean)
        put("brokenStreak", s.brokenStreak)
        putStr("brokenDate", s.brokenDate?.toString())
        put("brokenWeeksClean", s.brokenWeeksClean)
        put("jokerBatches", buildJsonArray {
            s.jokerBatches.forEach { b ->
                add(buildJsonObject {
                    put("id", b.id); put("amount", b.amount); put("earnedDate", b.earnedDate.toString())
                    if (b.windowDays == null) put("windowDays", JsonNull) else put("windowDays", b.windowDays)
                    put("reason", b.reason)
                })
            }
        })
        put("importedJokers", s.importedJokers)
        putInstant("importedJokersDate", s.importedJokersDate)
        put("importedJokersSpent", s.importedJokersSpent)
        put("vacationMode", s.vacationMode)
        putInstant("vacationStartDate", s.vacationStart)
        putInstant("vacationEndDate", s.vacationEnd)
        put("vacationsUsedThisYear", buildJsonArray {
            s.vacationsUsed.forEach { v -> add(buildJsonObject { put("start", v.start.toString()); put("days", v.days) }) }
        })
        val today = LocalDate.now(zone)
        put("windowStart", today.atStartOfDay(zone).plusMinutes(s.windowStartMin.toLong()).toInstant().toEpochMilli())
        put("windowEnd", today.atStartOfDay(zone).plusMinutes(s.windowEndMin.toLong()).toInstant().toEpochMilli())
        put("useFixedWindow", s.useFixedWindow)
        put("notifyPre60", s.notifyPre60)
        put("notifyPre30", s.notifyPre30)
        put("notifyExact", s.notifyExact)
        put("autoExportEnabled", s.backupReminderEnabled)
        put("autoExportDay", s.backupDay)
        put("autoExportHour", s.backupHour)
        put("autoExportMinute", s.backupMinute)
        put("migrationDone", s.migrationDone)
        putInstant("lastGraceDate", s.lastGraceDate)
        putStr("pendingJokerDate", s.pendingJokerDate?.toString())
        putStr("lastBonusWeek", s.lastBonusWeek?.toString())
        putStr("cleanRunMarker", s.cleanRunMarker)
        if (s.lastAnniversaryYear == null) put("lastAnniversaryYear", JsonNull) else put("lastAnniversaryYear", s.lastAnniversaryYear)
        put("jokerLog", buildJsonArray {
            s.jokerLog.forEach { l ->
                add(buildJsonObject { put("id", l.id); put("date", l.date.toString()); put("delta", l.delta); put("reason", l.reason) })
            }
        })
        putStr("fastingOriginDate", s.fastingOriginDate?.toString())
        put("hcSyncEnabled", s.hcSyncEnabled)
        put("countdownEnabled", s.countdownEnabled)
        put("weekdayGoalsEnabled", s.weekdayGoalsEnabled)
        put("weekdayTargets", buildJsonArray { s.weekdayTargets.forEach { add(JsonPrimitive(it)) } })
        put("onboardingDone", s.onboardingDone)
    }

    // ---------------------------------------------------------------- Hilfen

    private fun kotlinx.serialization.json.JsonObjectBuilder.putInstant(k: String, v: Instant?) =
        if (v == null) put(k, JsonNull) else put(k, v.toString())

    private fun kotlinx.serialization.json.JsonObjectBuilder.putStr(k: String, v: String?) =
        if (v == null) put(k, JsonNull) else put(k, v)

    private fun JsonObject.prim(k: String): JsonPrimitive? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }
    private fun JsonObject.str(k: String): String? = prim(k)?.contentOrNull
    private fun JsonObject.bool(k: String): Boolean? = prim(k)?.booleanOrNull
    private fun JsonObject.long(k: String): Long? = prim(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() ?: it.contentOrNull?.toLongOrNull() }

    private fun JsonObject.instant(k: String): Instant? {
        val pr = prim(k) ?: return null
        if (!pr.isString) return pr.doubleOrNull?.let { Instant.ofEpochMilli(it.toLong()) }
        return parseInstant(pr.content)
    }

    private fun JsonObject.date(k: String): LocalDate? =
        str(k)?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }

    private fun JsonObject.minutesOfDay(k: String, zone: ZoneId): Int? =
        instant(k)?.atZone(zone)?.let { it.hour * 60 + it.minute }

    fun parseInstant(s: String): Instant? =
        runCatching { Instant.parse(s) }.getOrNull()
            ?: runCatching { java.time.OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: s.toLongOrNull()?.let { Instant.ofEpochMilli(it) }

    @Suppress("unused")
    private fun JsonElement?.orEmptyArray(): JsonArray = (this as? JsonArray) ?: JsonArray(emptyList())
}

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
