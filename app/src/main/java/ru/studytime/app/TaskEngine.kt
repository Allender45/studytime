package ru.studytime.app

import android.content.Context
import ru.studytime.app.Prefs.appendJournal
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.dailyCapMin
import ru.studytime.app.Prefs.dayMarker
import ru.studytime.app.Prefs.discEnabled
import ru.studytime.app.Prefs.discLevel
import ru.studytime.app.Prefs.earnedTodaySec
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
 * Движок задач. Архитектура масштабируемая:
 * каждая дисциплина — реализация интерфейса [Discipline] со своими
 * уровнями и параметрами. Чтобы добавить русский/английский язык —
 * добавь новый класс-дисциплину в [TaskEngine.disciplines].
 */

data class Task(val question: String, val answer: Int, val disciplineTitle: String)

interface Discipline {
    val id: String
    val title: String
    /** Названия уровней сложности, индекс +1 = уровень */
    val levelTitles: List<String>
    fun generate(level: Int): Task
}

/** Математика: сложение простых чисел. */
class MathAdditionDiscipline : Discipline {
    override val id = "math_add"
    override val title = "Математика: сложение"
    override val levelTitles = listOf(
        "Числа от 1 до 9",
        "Числа до 50",
        "Двузначные числа"
    )

    override fun generate(level: Int): Task = when (level.coerceIn(1, 3)) {
        1 -> {
            val a = Random.nextInt(1, 10)
            val b = Random.nextInt(1, 10)
            Task("$a + $b = ?", a + b, title)
        }
        2 -> {
            val a = Random.nextInt(5, 50)
            val b = Random.nextInt(5, 50)
            Task("$a + $b = ?", a + b, title)
        }
        else -> {
            val a = Random.nextInt(10, 100)
            val b = Random.nextInt(10, 100)
            Task("$a + $b = ?", a + b, title)
        }
    }
}

// Сюда позже добавляются новые дисциплины:
// class RussianLanguageDiscipline : Discipline { ... }
// class EnglishLanguageDiscipline : Discipline { ... }

object TaskEngine {

    val disciplines: List<Discipline> = listOf(
        MathAdditionDiscipline()
    )

    /** Бонус за серию: каждые N верных ответов подряд — +60 сек */
    const val STREAK_EVERY = 5
    const val STREAK_BONUS_SEC = 60

    // Крючок под будущий «бонус сложности»: множитель награды от уровня.
    // Пока не используется — награда одинаковая на всех уровнях.
    @Suppress("unused")
    fun difficultyMultiplier(level: Int): Float = 1.0f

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

    /** Дисциплины, включённые родителем (для выбора ребёнком). */
    fun enabledDisciplines(ctx: Context): List<Discipline> =
        disciplines.filter { ctx.discEnabled(it.id) }

    /** Случайная задача из включённых дисциплин (режим заглушки). */
    fun generate(ctx: Context): Task {
        val pool = enabledDisciplines(ctx).ifEmpty { disciplines.take(1) }
        val disc = pool.random()
        return disc.generate(ctx.discLevel(disc.id))
    }

    /** Задача по конкретной дисциплине (режим тренировки в детской части). */
    fun generateFor(ctx: Context, disciplineId: String): Task {
        val disc = disciplines.find { it.id == disciplineId } ?: disciplines.first()
        return disc.generate(ctx.discLevel(disc.id))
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
