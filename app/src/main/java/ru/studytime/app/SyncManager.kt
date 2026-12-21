package ru.studytime.app

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import ru.studytime.app.Prefs.appendJournal
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.childId
import ru.studytime.app.Prefs.dayMarker
import ru.studytime.app.Prefs.deviceToken
import ru.studytime.app.Prefs.discLevel
import ru.studytime.app.Prefs.earnedTodaySec
import ru.studytime.app.Prefs.eventQueueRaw
import ru.studytime.app.Prefs.fcmToken
import ru.studytime.app.Prefs.lastSyncAt
import ru.studytime.app.Prefs.lastSyncError
import ru.studytime.app.Prefs.setMathOpRanges
import ru.studytime.app.Prefs.pendingBonusIds
import ru.studytime.app.Prefs.serverUrl
import ru.studytime.app.Prefs.setDiscEnabled
import ru.studytime.app.Prefs.setDiscLevel
import ru.studytime.app.Prefs.settingsAppliedAt
import ru.studytime.app.Prefs.spentTodaySec
import ru.studytime.app.Prefs.streak
import ru.studytime.app.Prefs.totalCorrect
import ru.studytime.app.Prefs.totalWrong
import ru.studytime.app.Prefs.dailyCapMin
import ru.studytime.app.Prefs.rewardMin
import ru.studytime.app.Prefs.blockedPackages
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

/**
 * Синхронизация устройства с сервером StudyTime.
 *
 * Направления:
 *  - устройство → сервер: состояние (баланс, статистика) и события (ответы на задачи);
 *  - сервер → устройство: настройки (награда, потолок, блокировки, дисциплины)
 *    и бонусные начисления от родителя.
 *
 * События копятся в офлайн-очереди и уходят при первой возможности.
 * Идемпотентность на стороне сервера по clientId — повторная отправка безопасна.
 */
object SyncManager {

    private val lock = Any()
    private const val MIN_INTERVAL_MS = 15_000L
    private var lastAttempt = 0L

    @Volatile
    var syncing = false
        private set

    fun isPaired(ctx: Context): Boolean = ctx.deviceToken.isNotEmpty()

    // --- Привязка ---

    fun pair(ctx: Context, code: String, callback: (success: Boolean, message: String) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            val result = try {
                val res = SyncApi.pair(app.serverUrl, code, deviceName(), appVersion(app))
                app.deviceToken = res.deviceToken
                app.childId = res.childId
                app.lastSyncError = ""
                true to "Устройство привязано"
            } catch (e: SyncApi.ApiException) {
                false to e.message.orEmpty()
            } catch (e: Exception) {
                false to "Нет связи с сервером: ${e.javaClass.simpleName}"
            }
            callback(result.first, result.second)
        }.start()
    }

    // --- Очередь событий ---

    fun enqueueEvent(ctx: Context, type: String, payload: JSONObject) {
        val ev = JSONObject()
            .put("clientId", UUID.randomUUID().toString())
            .put("ts", isoNow())
            .put("type", type)
            .put("payload", payload)
        synchronized(lock) {
            val lines = ctx.eventQueueRaw.lines().filter { it.isNotBlank() }.toMutableList()
            lines.add(ev.toString())
            while (lines.size > Prefs.EVENT_QUEUE_MAX) lines.removeAt(0)
            ctx.eventQueueRaw = lines.joinToString("\n")
        }
    }

    // --- Синхронизация ---

    /** Запросить синхронизацию (с троттлингом). force — игнорировать троттлинг. */
    fun requestSync(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        if (!isPaired(app)) return
        val now = System.currentTimeMillis()
        synchronized(lock) {
            if (syncing) return
            if (!force && now - lastAttempt < MIN_INTERVAL_MS) return
            lastAttempt = now
            syncing = true
        }
        Thread {
            try {
                doSync(app)
            } finally {
                synchronized(lock) { syncing = false }
            }
        }.start()
    }

    private fun doSync(ctx: Context) {
        // Снимок очереди и ожидающих бонусов
        val eventsSnapshot: List<String>
        val bonusIdsSnapshot: List<Int>
        synchronized(lock) {
            eventsSnapshot = ctx.eventQueueRaw.lines().filter { it.isNotBlank() }
            bonusIdsSnapshot = ctx.pendingBonusIds.mapNotNull { it.toIntOrNull() }
        }

        val body = JSONObject()
            .put("deviceName", deviceName())
            .put("appVersion", appVersion(ctx))
            .put("fcmToken", ctx.fcmToken)
            .put("state", JSONObject()
                .put("balanceSec", ctx.balanceSec)
                .put("streak", ctx.streak)
                .put("dayMarker", ctx.dayMarker)
                .put("earnedTodaySec", ctx.earnedTodaySec)
                .put("spentTodaySec", ctx.spentTodaySec)
                .put("totalCorrect", ctx.totalCorrect)
                .put("totalWrong", ctx.totalWrong))

        if (eventsSnapshot.isNotEmpty()) {
            val arr = JSONArray()
            for (line in eventsSnapshot) {
                try { arr.put(JSONObject(line)) } catch (_: Exception) { /* битая строка — пропускаем */ }
            }
            body.put("events", arr)
        }
        if (bonusIdsSnapshot.isNotEmpty()) {
            body.put("appliedBonusIds", JSONArray(bonusIdsSnapshot))
        }

        try {
            val data = SyncApi.sync(ctx.serverUrl, ctx.deviceToken, body)

            // Успех: убираем отправленные события и подтверждённые бонусы
            synchronized(lock) {
                val remaining = ctx.eventQueueRaw.lines().filter { it.isNotBlank() }
                    .drop(eventsSnapshot.size)
                ctx.eventQueueRaw = remaining.joinToString("\n")
                if (bonusIdsSnapshot.isNotEmpty()) {
                    ctx.pendingBonusIds = ctx.pendingBonusIds - bonusIdsSnapshot.map { it.toString() }.toSet()
                }
            }

            applySettings(ctx, data.optJSONObject("settings"))
            applyBonuses(ctx, data.optJSONArray("bonuses"))

            ctx.lastSyncAt = System.currentTimeMillis()
            ctx.lastSyncError = ""
        } catch (e: SyncApi.ApiException) {
            ctx.lastSyncError = e.message.orEmpty()
            if (e.code == 401) {
                // Токен невалиден — требуется новая привязка
                ctx.lastSyncError = "Привязка недействительна: ${e.message}"
            }
        } catch (e: Exception) {
            ctx.lastSyncError = "Нет связи: ${e.javaClass.simpleName}"
        }
    }

    /** Применить настройки с сервера, если они новее уже применённых. */
    private fun applySettings(ctx: Context, settings: JSONObject?) {
        if (settings == null) return
        val updatedAt = settings.optString("updatedAt", "")
        if (updatedAt.isEmpty() || updatedAt == ctx.settingsAppliedAt) return

        if (settings.has("rewardMin")) ctx.rewardMin = settings.getInt("rewardMin")
        if (settings.has("dailyCapMin")) ctx.dailyCapMin = settings.getInt("dailyCapMin")

        settings.optJSONArray("blockedPackages")?.let { arr ->
            val set = mutableSetOf<String>()
            for (i in 0 until arr.length()) set.add(arr.getString(i))
            ctx.blockedPackages = set
        }

        settings.optJSONObject("disciplines")?.let { discs ->
            // Формат: {"math": {"enabled": true, "operations": {"add": ["1-9"], "sub": ["1-99"]}}}
            discs.optJSONObject(TaskEngine.MATH_ID)?.let { math ->
                ctx.setDiscEnabled(TaskEngine.MATH_ID, math.optBoolean("enabled", true))
                applyMathOperations(ctx, math)
            }
        }

        ctx.settingsAppliedAt = updatedAt
    }

    /** Разобрать operations из настроек: объект op→ranges (новый) или массив+общий ranges (старый). */
    private fun applyMathOperations(ctx: Context, math: JSONObject) {
        val opsNode = math.opt("operations") ?: return
        if (opsNode is JSONObject) {
            for (op in TaskEngine.OPERATION_TITLES.keys) {
                val arr = opsNode.optJSONArray(op) ?: continue
                val ranges = (0 until arr.length()).map { arr.getString(it) }
                    .filter { it in TaskEngine.RANGE_TITLES }.toSet()
                ctx.setMathOpRanges(op, ranges)
            }
        } else if (opsNode is JSONArray) {
            // Старый формат: "operations": ["add"], "ranges": ["1-9"] — общий диапазон всем операциям
            val ops = (0 until opsNode.length()).map { opsNode.getString(it) }
                .filter { it in TaskEngine.OPERATION_TITLES }
            val rangesArr = math.optJSONArray("ranges")
            val ranges = if (rangesArr != null) {
                (0 until rangesArr.length()).map { rangesArr.getString(it) }
                    .filter { it in TaskEngine.RANGE_TITLES }.toSet()
            } else emptySet()
            if (ranges.isNotEmpty()) {
                for (op in ops) ctx.setMathOpRanges(op, ranges)
            }
        }
    }

    /** Применить бонусы от родителя: начислить секунды, запомнить для подтверждения. */
    private fun applyBonuses(ctx: Context, bonuses: JSONArray?) {
        if (bonuses == null || bonuses.length() == 0) return
        val applied = mutableListOf<Int>()
        for (i in 0 until bonuses.length()) {
            val b = bonuses.optJSONObject(i) ?: continue
            val id = b.optInt("id", 0)
            val addSec = b.optInt("addSec", 0)
            if (id <= 0 || addSec <= 0) continue
            ctx.balanceSec = ctx.balanceSec + addSec
            TaskEngine.rolloverDayIfNeeded(ctx)
            val comment = b.optString("comment", "")
            ctx.appendJournal("${timeNow()}\t🎁\tБонус от родителя\t+${addSec / 60} мин" +
                (if (comment.isNotEmpty()) " ($comment)" else ""))
            enqueueEvent(ctx, "bonus_applied", JSONObject()
                .put("bonusId", id)
                .put("addSec", addSec)
                .put("comment", comment))
            applied.add(id)
        }
        if (applied.isNotEmpty()) {
            synchronized(lock) {
                ctx.pendingBonusIds = ctx.pendingBonusIds + applied.map { it.toString() }
            }
        }
    }

    // --- Утилиты ---

    private fun isoNow(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

    private fun timeNow(): String =
        SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date())

    private fun deviceName(): String =
        "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    private fun appVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (_: Exception) { "?" }
}
