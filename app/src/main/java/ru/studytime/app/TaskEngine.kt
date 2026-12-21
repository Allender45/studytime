package ru.studytime.app

import android.content.Context
import ru.studytime.app.Prefs.appendJournal
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.dailyCapMin
import ru.studytime.app.Prefs.dayMarker
import ru.studytime.app.Prefs.discEnabled
import ru.studytime.app.Prefs.earnedTodaySec
import ru.studytime.app.Prefs.mathOpRanges
import ru.studytime.app.Prefs.rewardMin
import ru.studytime.app.Prefs.spentTodaySec
import ru.studytime.app.Prefs.streak
import ru.studytime.app.Prefs.totalCorrect
import ru.studytime.app.Prefs.totalEarnedSec
import ru.studytime.app.Prefs.totalWrong
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Движок задач. Опционная модель: родитель в кабинете галочками включает
 * операции (сложение/вычитание/умножение/деление) и диапазоны чисел,
 * а движок генерирует задачи, случайно смешивая включённые опции.
 *
 * Масштабирование: новые предметы (русский, английский) добавляются
 * отдельными блоками настроек и генераторами.
 */

data class Task(val question: String, val answer: Int, val disciplineTitle: String)

/** Включённые опции математики: для каждой операции свой набор диапазонов. */
data class MathOptions(
    val opRanges: Map<String, Set<String>>, // "add" -> {"1-9", "1-99"}, ...
) {
    /** Операции, у которых выбран хотя бы один диапазон. */
    val enabledOps: List<String>
        get() = TaskEngine.OPERATION_TITLES.keys.filter { !opRanges[it].isNullOrEmpty() }
}

object TaskEngine {

    const val MATH_ID = "math"
    const val MATH_TITLE = "Математика"

    val OPERATION_TITLES: Map<String, String> = linkedMapOf(
        "add" to "Сложение",
        "sub" to "Вычитание",
        "mul" to "Умножение",
        "div" to "Деление",
    )

    val RANGE_TITLES: Map<String, String> = linkedMapOf(
        "1-9" to "Числа от 1 до 9",
        "1-99" to "Числа от 1 до 99",
        "1-999" to "Числа от 1 до 999",
    )

    private val DEFAULT_OPTIONS = MathOptions(mapOf("add" to setOf("1-9")))

    /** Бонус за серию: каждые N верных ответов подряд — +60 сек */
    const val STREAK_EVERY = 5
    const val STREAK_BONUS_SEC = 60

    private fun today(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun time(): String =
        SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date())

    /** Сброс дневных счётчиков при смене дня. Вызывается при любом событии. */
    fun rolloverDayIfNeeded(ctx: Context) {
        val t = today()
        if (ctx.dayMarker != t) {
            ctx.dayMarker = t
            ctx.earnedTodaySec = 0
            ctx.spentTodaySec = 0
        }
    }

    /** Текущие опции математики (с дефолтами, если родитель ничего не настроил). */
    fun mathOptions(ctx: Context): MathOptions {
        val map = OPERATION_TITLES.keys.associateWith { op -> ctx.mathOpRanges(op) }
        return if (map.values.any { it.isNotEmpty() }) MathOptions(map) else DEFAULT_OPTIONS
    }

    fun isMathEnabled(ctx: Context): Boolean = ctx.discEnabled(MATH_ID, default = true)

    /** Случайная задача по включённым опциям. */
    fun generate(ctx: Context): Task = generateMath(mathOptions(ctx))

    /** Совместимость со старым вызовом из TaskActivity: дисциплина пока одна. */
    fun generateFor(ctx: Context, @Suppress("UNUSED_PARAMETER") disciplineId: String): Task =
        generate(ctx)

    /** Сначала случайная операция (из имеющих диапазоны), потом случайный её диапазон. */
    fun generateMath(options: MathOptions): Task {
        val op = options.enabledOps.ifEmpty { DEFAULT_OPTIONS.enabledOps }.random()
        val ranges = options.opRanges[op].orEmpty().ifEmpty { setOf("1-9") }
        val max = ranges.random().substringAfter("-").toIntOrNull() ?: 9
        return when (op) {
            "add" -> genAdd(max)
            "sub" -> genSub(max)
            "mul" -> genMul(max)
            "div" -> genDiv(max)
            else -> genAdd(max)
        }
    }

    private fun genAdd(max: Int): Task {
        val a = Random.nextInt(1, max + 1)
        val b = Random.nextInt(1, max + 1)
        return Task("$a + $b = ?", a + b, MATH_TITLE)
    }

    private fun genSub(max: Int): Task {
        val a = Random.nextInt(1, max + 1)
        val b = Random.nextInt(1, a + 1) // ответ неотрицательный
        return Task("$a − $b = ?", a - b, MATH_TITLE)
    }

    /** Таблица умножения, масштабируется диапазоном: до 9 → до 9, до 99 → до 12, до 999 → до 20. */
    private fun tableLimit(max: Int): Int = when {
        max >= 999 -> 20
        max >= 99 -> 12
        else -> 9
    }

    private fun genMul(max: Int): Task {
        val lim = tableLimit(max)
        val a = Random.nextInt(2, lim + 1)
        val b = Random.nextInt(2, lim + 1)
        return Task("$a × $b = ?", a * b, MATH_TITLE)
    }

    /** Деление: берём делитель и частное из таблицы, делимое = их произведение (всегда нацело). */
    private fun genDiv(max: Int): Task {
        val lim = tableLimit(max)
        val divisor = Random.nextInt(2, lim + 1)
        val quotient = Random.nextInt(2, lim + 1)
        val dividend = divisor * quotient
        return Task("$dividend ÷ $divisor = ?", quotient, MATH_TITLE)
    }

    /** Дневной лимит заработка исчерпан? */
    fun isCapped(ctx: Context): Boolean {
        rolloverDayIfNeeded(ctx)
        return ctx.earnedTodaySec >= ctx.dailyCapMin * 60
    }

    data class EarnResult(
        val grantedSec: Int,
        val streakBonusSec: Int,
        val newStreak: Int,
        val capped: Boolean
    )

    /** Правильный ответ: награда, серия, дневной потолок, статистика, журнал. */
    fun onCorrect(ctx: Context, task: Task? = null): EarnResult {
        rolloverDayIfNeeded(ctx)
        ctx.totalCorrect = ctx.totalCorrect + 1
        log(ctx, task, correct = true)

        val capSec = ctx.dailyCapMin * 60
        val alreadyEarned = ctx.earnedTodaySec
        if (alreadyEarned >= capSec) {
            return EarnResult(0, 0, ctx.streak, capped = true)
        }

        ctx.streak = ctx.streak + 1
        val bonus = if (ctx.streak % STREAK_EVERY == 0) STREAK_BONUS_SEC else 0
        val raw = ctx.rewardMin * 60 + bonus
        val grant = minOf(raw, capSec - alreadyEarned)

        ctx.balanceSec = ctx.balanceSec + grant
        ctx.earnedTodaySec = alreadyEarned + grant
        ctx.totalEarnedSec = ctx.totalEarnedSec + grant

        syncEvent(ctx, task, correct = true, rewardSec = grant)
        return EarnResult(grant, bonus, ctx.streak, capped = false)
    }

    /** Неверный ответ: серия сгорает, статистика, журнал. */
    fun onWrong(ctx: Context, task: Task? = null) {
        ctx.streak = 0
        ctx.totalWrong = ctx.totalWrong + 1
        log(ctx, task, correct = false)
        syncEvent(ctx, task, correct = false, rewardSec = 0)
    }

    /** Отправить событие ответа на сервер (через офлайн-очередь). */
    private fun syncEvent(ctx: Context, task: Task?, correct: Boolean, rewardSec: Int) {
        try {
            SyncManager.enqueueEvent(ctx, "task_answer", org.json.JSONObject()
                .put("discipline", task?.disciplineTitle ?: "")
                .put("question", task?.question ?: "")
                .put("correct", correct)
                .put("rewardSec", rewardSec)
                .put("streak", ctx.streak))
            SyncManager.requestSync(ctx)
        } catch (_: Exception) {
            // Синхронизация не должна ломать основную логику
        }
    }

    private fun log(ctx: Context, task: Task?, correct: Boolean) {
        val mark = if (correct) "✅" else "❌"
        val disc = task?.disciplineTitle ?: "?"
        val question = task?.question?.replace("\t", " ") ?: "?"
        ctx.appendJournal("${time()}\t$mark\t$disc\t$question")
    }
}
