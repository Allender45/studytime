package ru.studytime.app

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

/** Хранилище настроек, баланса, статистики и журнала. */
object Prefs {
    private const val FILE = "studytime_prefs"
    private const val KEY_BALANCE_SEC = "balance_sec"
    private const val KEY_BLOCKED = "blocked_packages"
    private const val KEY_SERVICE_ENABLED = "service_enabled"
    private const val KEY_REWARD_MIN = "reward_min"
    private const val KEY_DAILY_CAP_MIN = "daily_cap_min"
    private const val KEY_STREAK = "streak"
    private const val KEY_DAY = "day_marker"
    private const val KEY_EARNED_TODAY_SEC = "earned_today_sec"
    private const val KEY_SPENT_TODAY_SEC = "spent_today_sec"
    private const val KEY_TOTAL_CORRECT = "total_correct"
    private const val KEY_TOTAL_WRONG = "total_wrong"
    private const val KEY_TOTAL_EARNED_SEC = "total_earned_sec"
    private const val KEY_TOTAL_SPENT_SEC = "total_spent_sec"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_CHILD_DISC = "child_discipline"
    private const val KEY_JOURNAL = "journal"
    private const val JOURNAL_MAX_LINES = 300

    const val DEFAULT_REWARD_MIN = 2
    const val DEFAULT_DAILY_CAP_MIN = 60

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var Context.balanceSec: Int
        get() = prefs(this).getInt(KEY_BALANCE_SEC, 0)
        set(value) = prefs(this).edit().putInt(KEY_BALANCE_SEC, value.coerceAtLeast(0)).apply()

    var Context.blockedPackages: Set<String>
        get() = prefs(this).getStringSet(KEY_BLOCKED, emptySet()) ?: emptySet()
        set(value) = prefs(this).edit().putStringSet(KEY_BLOCKED, value).apply()

    var Context.serviceEnabled: Boolean
        get() = prefs(this).getBoolean(KEY_SERVICE_ENABLED, false)
        set(value) = prefs(this).edit().putBoolean(KEY_SERVICE_ENABLED, value).apply()

    /** Награда за правильный ответ, минут */
    var Context.rewardMin: Int
        get() = prefs(this).getInt(KEY_REWARD_MIN, DEFAULT_REWARD_MIN)
        set(value) = prefs(this).edit().putInt(KEY_REWARD_MIN, value.coerceIn(1, 60)).apply()

    /** Дневной потолок заработка, минут */
    var Context.dailyCapMin: Int
        get() = prefs(this).getInt(KEY_DAILY_CAP_MIN, DEFAULT_DAILY_CAP_MIN)
        set(value) = prefs(this).edit().putInt(KEY_DAILY_CAP_MIN, value.coerceIn(5, 600)).apply()

    /** Текущая серия правильных ответов подряд */
    var Context.streak: Int
        get() = prefs(this).getInt(KEY_STREAK, 0)
        set(value) = prefs(this).edit().putInt(KEY_STREAK, value).apply()

    /** Маркер текущего дня (для сброса дневных счётчиков) */
    var Context.dayMarker: String
        get() = prefs(this).getString(KEY_DAY, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_DAY, value).apply()

    var Context.earnedTodaySec: Int
        get() = prefs(this).getInt(KEY_EARNED_TODAY_SEC, 0)
        set(value) = prefs(this).edit().putInt(KEY_EARNED_TODAY_SEC, value).apply()

    var Context.spentTodaySec: Int
        get() = prefs(this).getInt(KEY_SPENT_TODAY_SEC, 0)
        set(value) = prefs(this).edit().putInt(KEY_SPENT_TODAY_SEC, value).apply()

    var Context.totalCorrect: Int
        get() = prefs(this).getInt(KEY_TOTAL_CORRECT, 0)
        set(value) = prefs(this).edit().putInt(KEY_TOTAL_CORRECT, value).apply()

    var Context.totalWrong: Int
        get() = prefs(this).getInt(KEY_TOTAL_WRONG, 0)
        set(value) = prefs(this).edit().putInt(KEY_TOTAL_WRONG, value).apply()

    var Context.totalEarnedSec: Int
        get() = prefs(this).getInt(KEY_TOTAL_EARNED_SEC, 0)
        set(value) = prefs(this).edit().putInt(KEY_TOTAL_EARNED_SEC, value).apply()

    var Context.totalSpentSec: Int
        get() = prefs(this).getInt(KEY_TOTAL_SPENT_SEC, 0)
        set(value) = prefs(this).edit().putInt(KEY_TOTAL_SPENT_SEC, value).apply()

    /** Дисциплина, выбранная ребёнком для тренировки */
    var Context.childDiscipline: String
        get() = prefs(this).getString(KEY_CHILD_DISC, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_CHILD_DISC, value).apply()

    // --- Настройки дисциплин (родительские): включена ли, и какой уровень ---

    fun Context.discEnabled(id: String, default: Boolean = false): Boolean =
        prefs(this).getBoolean("disc_${id}_enabled", default)

    fun Context.setDiscEnabled(id: String, enabled: Boolean) =
        prefs(this).edit().putBoolean("disc_${id}_enabled", enabled).apply()

    fun Context.discLevel(id: String, default: Int = 1): Int =
        prefs(this).getInt("disc_${id}_level", default)

    fun Context.setDiscLevel(id: String, level: Int) =
        prefs(this).edit().putInt("disc_${id}_level", level).apply()

    // --- Опции математики: операции и диапазоны (галочки в родительском кабинете) ---

    private const val KEY_MATH_OPERATIONS = "math_operations"
    private const val KEY_MATH_RANGES = "math_ranges"

    /** Включённые операции: add, sub, mul, div */
    var Context.mathOperations: Set<String>
        get() = prefs(this).getStringSet(KEY_MATH_OPERATIONS, emptySet()) ?: emptySet()
        set(value) = prefs(this).edit().putStringSet(KEY_MATH_OPERATIONS, value).apply()

    /** Включённые диапазоны: 1-9, 1-99, 1-999 */
    var Context.mathRanges: Set<String>
        get() = prefs(this).getStringSet(KEY_MATH_RANGES, emptySet()) ?: emptySet()
        set(value) = prefs(this).edit().putStringSet(KEY_MATH_RANGES, value).apply()

    // --- Журнал ответов (TSV-строки, новые сверху) ---

    fun Context.appendJournal(line: String) {
        val current = prefs(this).getString(KEY_JOURNAL, "") ?: ""
        val lines = (listOf(line) + current.lines().filter { it.isNotBlank() })
            .take(JOURNAL_MAX_LINES)
        prefs(this).edit().putString(KEY_JOURNAL, lines.joinToString("\n")).apply()
    }

    fun Context.journal(): List<String> =
        (prefs(this).getString(KEY_JOURNAL, "") ?: "").lines().filter { it.isNotBlank() }

    // --- Родительский PIN ---

    var Context.pinHash: String?
        get() = prefs(this).getString(KEY_PIN_HASH, null)
        set(value) = prefs(this).edit().putString(KEY_PIN_HASH, value).apply()

    fun hashPin(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("studytime_salt_v1:$pin".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun Context.checkPin(pin: String): Boolean = pinHash == hashPin(pin)

    // --- Синхронизация с сервером ---

    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_DEVICE_TOKEN = "device_token"
    private const val KEY_CHILD_ID = "child_id"
    private const val KEY_SETTINGS_APPLIED_AT = "settings_applied_at"
    private const val KEY_PENDING_BONUS_IDS = "pending_bonus_ids"
    private const val KEY_EVENT_QUEUE = "event_queue"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val KEY_LAST_SYNC_ERROR = "last_sync_error"
    private const val KEY_FCM_TOKEN = "fcm_token"

    const val DEFAULT_SERVER_URL = "https://109.195.134.181.sslip.io"
    const val EVENT_QUEUE_MAX = 500

    var Context.serverUrl: String
        get() = prefs(this).getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
        set(value) = prefs(this).edit().putString(KEY_SERVER_URL, value.trim().trimEnd('/')).apply()

    var Context.deviceToken: String
        get() = prefs(this).getString(KEY_DEVICE_TOKEN, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_DEVICE_TOKEN, value).apply()

    var Context.childId: String
        get() = prefs(this).getString(KEY_CHILD_ID, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_CHILD_ID, value).apply()

    /** Метка updated_at настроек, которые уже применены с сервера */
    var Context.settingsAppliedAt: String
        get() = prefs(this).getString(KEY_SETTINGS_APPLIED_AT, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_SETTINGS_APPLIED_AT, value).apply()

    /** ID бонусов, применённых локально, но ещё не подтверждённых сервером */
    var Context.pendingBonusIds: Set<String>
        get() = prefs(this).getStringSet(KEY_PENDING_BONUS_IDS, emptySet()) ?: emptySet()
        set(value) = prefs(this).edit().putStringSet(KEY_PENDING_BONUS_IDS, value).apply()

    /** Офлайн-очередь событий: JSON-строки, новые в конце */
    var Context.eventQueueRaw: String
        get() = prefs(this).getString(KEY_EVENT_QUEUE, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_EVENT_QUEUE, value).apply()

    var Context.lastSyncAt: Long
        get() = prefs(this).getLong(KEY_LAST_SYNC_AT, 0L)
        set(value) = prefs(this).edit().putLong(KEY_LAST_SYNC_AT, value).apply()

    var Context.lastSyncError: String
        get() = prefs(this).getString(KEY_LAST_SYNC_ERROR, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_LAST_SYNC_ERROR, value).apply()

    /** FCM-токен устройства для push-сигналов (отправляется на сервер при sync) */
    var Context.fcmToken: String
        get() = prefs(this).getString(KEY_FCM_TOKEN, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_FCM_TOKEN, value).apply()

    /** Отвязка устройства от сервера (локальная) */
    fun Context.clearPairing() {
        prefs(this).edit()
            .remove(KEY_DEVICE_TOKEN)
            .remove(KEY_CHILD_ID)
            .remove(KEY_SETTINGS_APPLIED_AT)
            .remove(KEY_PENDING_BONUS_IDS)
            .remove(KEY_EVENT_QUEUE)
            .remove(KEY_LAST_SYNC_AT)
            .remove(KEY_LAST_SYNC_ERROR)
            .apply()
    }

    // --- Обновления приложения ---

    private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
    private const val KEY_DOWNLOAD_ID = "update_download_id"
    private const val KEY_LATEST_VERSION_CODE = "latest_version_code"
    private const val KEY_LATEST_VERSION_NAME = "latest_version_name"

    var Context.lastUpdateCheck: Long
        get() = prefs(this).getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(value) = prefs(this).edit().putLong(KEY_LAST_UPDATE_CHECK, value).apply()

    var Context.updateDownloadId: Long
        get() = prefs(this).getLong(KEY_DOWNLOAD_ID, -1L)
        set(value) = prefs(this).edit().putLong(KEY_DOWNLOAD_ID, value).apply()

    /** Последняя известная на сервере версия (versionCode) */
    var Context.latestVersionCode: Int
        get() = prefs(this).getInt(KEY_LATEST_VERSION_CODE, 0)
        set(value) = prefs(this).edit().putInt(KEY_LATEST_VERSION_CODE, value).apply()

    var Context.latestVersionName: String
        get() = prefs(this).getString(KEY_LATEST_VERSION_NAME, "") ?: ""
        set(value) = prefs(this).edit().putString(KEY_LATEST_VERSION_NAME, value).apply()
}
