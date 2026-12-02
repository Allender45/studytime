package ru.studytime.app

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.text.InputType
import ru.studytime.app.Prefs.streak

/**
 * Экран-заглушка поверх заблокированного приложения.
 * Синглтон: показывать/прятать можно из любого сервиса.
 * Кнопка «Назад» поглощается — закрыть заглушку жестами нельзя.
 */
object Overlay {

    private var view: View? = null
    private var currentTask: Task? = null

    val isShowing: Boolean get() = view != null

    fun show(ctx: Context) {
        if (view != null) return
        if (Build.VERSION.SDK_INT >= 26 && !android.provider.Settings.canDrawOverlays(ctx)) return

        val appCtx = ctx.applicationContext
        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val layout = LinearLayout(appCtx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(appCtx, 24), dp(appCtx, 24), dp(appCtx, 24), dp(appCtx, 24))
            setBackgroundColor(Color.parseColor("#F5F7FA"))
        }

        // Поглощаем кнопку «Назад» — заглушку нельзя закрыть жестом
        layout.isFocusableInTouchMode = true
        layout.setOnKeyListener { _, keyCode, _ -> keyCode == KeyEvent.KEYCODE_BACK }

        if (TaskEngine.isCapped(appCtx)) {
            buildCapView(appCtx, layout)
        } else {
            buildTaskView(appCtx, layout)
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        wm.addView(layout, params)
        layout.requestFocus()
        view = layout
    }

    fun hide(ctx: Context? = null) {
        val v = view ?: return
        val appCtx = ctx?.applicationContext ?: v.context.applicationContext
        val wm = appCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try { wm.removeView(v) } catch (_: Exception) {}
        view = null
        currentTask = null
    }

    // --- Экран с задачей ---

    private fun buildTaskView(appCtx: Context, layout: LinearLayout) {
        val title = TextView(appCtx).apply {
            text = "⏳ Время вышло!"
            textSize = 26f
            setTextColor(Color.parseColor("#1565C0"))
            gravity = Gravity.CENTER
        }
        val streakView = TextView(appCtx).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#E65100"))
            gravity = Gravity.CENTER
            setPadding(0, dp(appCtx, 4), 0, dp(appCtx, 12))
        }
        val questionView = TextView(appCtx).apply {
            textSize = 34f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(appCtx, 4))
        }
        val disciplineView = TextView(appCtx).apply {
            textSize = 13f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(appCtx, 16))
        }
        val input = EditText(appCtx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            hint = "Ответ"
            textSize = 22f
            gravity = Gravity.CENTER
            setEms(6)
        }
        val feedback = TextView(appCtx).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(appCtx, 8), 0, dp(appCtx, 8))
        }
        val checkBtn = Button(appCtx).apply { text = "Проверить" }
        val homeBtn = Button(appCtx).apply { text = "На главный экран" }

        layout.addView(title)
        layout.addView(streakView)
        layout.addView(questionView)
        layout.addView(disciplineView)
        layout.addView(input)
        layout.addView(feedback)
        layout.addView(checkBtn)
        layout.addView(homeBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(appCtx, 16)
        })

        fun renderStreak() {
            val s = appCtx.streak
            streakView.text = if (s > 0) "🔥 Серия: $s (до бонуса: ${TaskEngine.STREAK_EVERY - s % TaskEngine.STREAK_EVERY})" else ""
        }

        fun newTask() {
            currentTask = TaskEngine.generate(appCtx)
            questionView.text = currentTask?.question ?: ""
            disciplineView.text = currentTask?.disciplineTitle ?: ""
            input.setText("")
            renderStreak()
        }

        val submit = {
            val entered = input.text.toString().trim().toIntOrNull()
            val task = currentTask
            if (entered != null && task != null && entered == task.answer) {
                val res = TaskEngine.onCorrect(appCtx, task)
                if (res.capped) {
                    Toast.makeText(appCtx, "Дневной лимит заработка исчерпан", Toast.LENGTH_LONG).show()
                } else {
                    val bonusText = if (res.streakBonusSec > 0) " + бонус за серию!" else ""
                    Toast.makeText(
                        appCtx,
                        "✅ Верно! +${res.grantedSec / 60} мин$bonusText",
                        Toast.LENGTH_LONG
                    ).show()
                }
                hide(appCtx)
            } else {
                TaskEngine.onWrong(appCtx, task)
                feedback.text = "❌ Неверно, серия сгорела. Попробуй ещё!"
                feedback.setTextColor(Color.parseColor("#C62828"))
                newTask()
            }
        }

        checkBtn.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, _, _ -> submit(); true }

        homeBtn.setOnClickListener { goHome(appCtx) }

        input.post {
            input.requestFocus()
            val imm = appCtx.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }

        newTask()
    }

    // --- Экран «дневной лимит исчерпан» ---

    private fun buildCapView(appCtx: Context, layout: LinearLayout) {
        val title = TextView(appCtx).apply {
            text = "🌙 На сегодня всё!"
            textSize = 26f
            setTextColor(Color.parseColor("#1565C0"))
            gravity = Gravity.CENTER
        }
        val subtitle = TextView(appCtx).apply {
            text = "Дневной лимит заработка исчерпан.\nНовые задачи — завтра."
            textSize = 16f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(appCtx, 12), 0, dp(appCtx, 24))
        }
        val homeBtn = Button(appCtx).apply { text = "На главный экран" }

        layout.addView(title)
        layout.addView(subtitle)
        layout.addView(homeBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER_HORIZONTAL })

        homeBtn.setOnClickListener { goHome(appCtx) }
    }

    private fun goHome(appCtx: Context) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        appCtx.startActivity(intent)
    }

    private fun dp(ctx: Context, v: Int): Int =
        (v * ctx.resources.displayMetrics.density).toInt()
}
