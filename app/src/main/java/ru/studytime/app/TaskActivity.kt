package ru.studytime.app

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.content.Context
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.childDiscipline
import ru.studytime.app.Prefs.streak

/**
 * Детская тренировка: ребёнок сам решает задачи и пополняет банк времени.
 * Дисциплина — та, что выбрана на детском экране (из включённых родителем).
 */
class TaskActivity : Activity() {

    private var currentTask: Task? = null

    private lateinit var balanceView: TextView
    private lateinit var streakView: TextView
    private lateinit var questionView: TextView
    private lateinit var disciplineView: TextView
    private lateinit var feedback: TextView
    private lateinit var input: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }

        balanceView = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.parseColor("#2E7D32"))
            gravity = Gravity.CENTER
        }
        streakView = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#E65100"))
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(16))
        }
        disciplineView = TextView(this).apply {
            textSize = 13f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        questionView = TextView(this).apply {
            textSize = 36f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(16))
        }
        input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            hint = "Ответ"
            textSize = 22f
            gravity = Gravity.CENTER
            setEms(6)
        }
        feedback = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        val checkBtn = Button(this).apply { text = "Проверить" }
        val doneBtn = Button(this).apply { text = "Закончить" }

        root.addView(balanceView)
        root.addView(streakView)
        root.addView(disciplineView)
        root.addView(questionView)
        root.addView(input)
        root.addView(feedback)
        root.addView(checkBtn)
        root.addView(doneBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(24) })

        setContentView(root)

        val submit = {
            val entered = input.text.toString().trim().toIntOrNull()
            val task = currentTask
            if (entered != null && task != null && entered == task.answer) {
                val res = TaskEngine.onCorrect(this, task)
                if (res.capped) {
                    feedback.text = "🌙 Дневной лимит заработка исчерпан!"
                    feedback.setTextColor(Color.parseColor("#1565C0"))
                } else {
                    val bonusText = if (res.streakBonusSec > 0) " Бонус за серию!" else ""
                    feedback.text = "✅ Верно! +${res.grantedSec / 60} мин.$bonusText"
                    feedback.setTextColor(Color.parseColor("#2E7D32"))
                }
                newTask()
            } else {
                TaskEngine.onWrong(this, task)
                feedback.text = "❌ Неверно, попробуй ещё"
                feedback.setTextColor(Color.parseColor("#C62828"))
                newTask()
            }
            refreshHeader()
        }

        checkBtn.setOnClickListener { submit() }
        input.setOnEditorActionListener { _, _, _ -> submit(); true }
        doneBtn.setOnClickListener { finish() }

        input.post {
            input.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }

        newTask()
        refreshHeader()
    }

    private fun newTask() {
        val discId = childDiscipline.ifEmpty {
            TaskEngine.enabledDisciplines(this).firstOrNull()?.id
                ?: TaskEngine.disciplines.first().id
        }
        currentTask = TaskEngine.generateFor(this, discId)
        questionView.text = currentTask?.question ?: ""
        disciplineView.text = currentTask?.disciplineTitle ?: ""
        input.setText("")
    }

    private fun refreshHeader() {
        balanceView.text = "⏱ %d:%02d".format(balanceSec / 60, balanceSec % 60)
        val s = streak
        streakView.text = if (s > 0) "🔥 Серия: $s" else ""
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
