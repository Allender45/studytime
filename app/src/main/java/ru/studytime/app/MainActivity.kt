package ru.studytime.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.childDiscipline
import ru.studytime.app.Prefs.checkPin
import ru.studytime.app.Prefs.earnedTodaySec
import ru.studytime.app.Prefs.hashPin
import ru.studytime.app.Prefs.pinHash
import ru.studytime.app.Prefs.streak

/**
 * ДЕТСКАЯ ЧАСТЬ (запускается по умолчанию):
 * банк времени, кнопка «Решать задачи», выбор дисциплины, серия.
 * Переход в родительскую часть — по PIN.
 */
class MainActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var balanceView: TextView? = null
    private var streakView: TextView? = null
    private var todayView: TextView? = null

    private val refresher = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Инициализация push (если Firebase настроен)
        PushManager.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "StudyTime"
            textSize = 26f
            setTextColor(Color.parseColor("#1565C0"))
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        })

        balanceView = TextView(this).apply {
            textSize = 44f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(Color.parseColor("#2E7D32"))
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(4))
        }
        root.addView(balanceView)

        todayView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
        }
        root.addView(todayView)

        streakView = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.parseColor("#E65100"))
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(24))
        }
        root.addView(streakView)

        // Выбор дисциплины (из включённых родителем)
        val enabled = TaskEngine.enabledDisciplines(this)
        if (enabled.size > 1) {
            root.addView(TextView(this).apply {
                text = "Что тренируем?"
                textSize = 15f
                setPadding(0, 0, 0, dp(4))
            })
            val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            for (disc in enabled) {
                val rb = RadioButton(this).apply {
                    text = disc.title
                    id = android.view.View.generateViewId()
                    textSize = 15f
                }
                rg.addView(rb)
                if (childDiscipline == disc.id) rb.isChecked = true
            }
            if (rg.checkedRadioButtonId == -1) {
                (rg.getChildAt(0) as? RadioButton)?.isChecked = true
                childDiscipline = enabled.first().id
            }
            rg.setOnCheckedChangeListener { group, checkedId ->
                val idx = group.indexOfChild(group.findViewById(checkedId))
                if (idx >= 0) childDiscipline = enabled[idx].id
            }
            root.addView(rg)
        } else if (enabled.size == 1 && childDiscipline.isEmpty()) {
            childDiscipline = enabled.first().id
        }

        root.addView(Button(this).apply {
            text = "🎯 Решать задачи"
            textSize = 18f
            setOnClickListener {
                startActivity(Intent(this@MainActivity, TaskActivity::class.java))
            }
        })

        root.addView(Button(this).apply {
            text = "🔒 Родителям"
            setOnClickListener { showPinDialog() }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(32) })

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        handler.post(refresher)
    }

    override fun onPause() {
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    private fun refreshUi() {
        TaskEngine.rolloverDayIfNeeded(this)
        balanceView?.text = "⏱ %d:%02d".format(balanceSec / 60, balanceSec % 60)
        val s = streak
        streakView?.text = if (s > 0) "🔥 Серия: $s" else ""
        todayView?.text = "Сегодня заработано: ${earnedTodaySec / 60} мин"
    }

    // ---------- PIN ----------

    private fun showPinDialog() {
        if (pinHash == null) {
            showPinSetupDialog()
            return
        }
        val input = EditText(this).apply {
            hint = "PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("Родительский PIN")
            .setView(input)
            .setPositiveButton("Войти") { _, _ ->
                if (checkPin(input.text.toString().trim())) {
                    startActivity(Intent(this, ParentActivity::class.java))
                } else {
                    Toast.makeText(this, "Неверный PIN", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showPinSetupDialog() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val p1 = EditText(this).apply {
            hint = "PIN (4+ цифры)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        val p2 = EditText(this).apply {
            hint = "Повторите PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        layout.addView(p1)
        layout.addView(p2)
        AlertDialog.Builder(this)
            .setTitle("Создайте родительский PIN")
            .setMessage("Он защищает настройки от ребёнка")
            .setView(layout)
            .setPositiveButton("Сохранить") { _, _ ->
                val a = p1.text.toString().trim()
                val b = p2.text.toString().trim()
                when {
                    a.length < 4 -> Toast.makeText(this, "PIN от 4 цифр", Toast.LENGTH_SHORT).show()
                    a != b -> Toast.makeText(this, "PIN-коды не совпадают", Toast.LENGTH_SHORT).show()
                    else -> {
                        pinHash = hashPin(a)
                        Toast.makeText(this, "PIN сохранён", Toast.LENGTH_SHORT).show()
                        startActivity(Intent(this, ParentActivity::class.java))
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .setCancelable(false)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
