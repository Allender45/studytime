package ru.studytime.app

import android.app.Activity
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.blockedPackages
import ru.studytime.app.Prefs.childId
import ru.studytime.app.Prefs.clearPairing
import ru.studytime.app.Prefs.dailyCapMin
import ru.studytime.app.Prefs.discEnabled
import ru.studytime.app.Prefs.earnedTodaySec
import ru.studytime.app.Prefs.journal
import ru.studytime.app.Prefs.lastSyncAt
import ru.studytime.app.Prefs.lastSyncError
import ru.studytime.app.Prefs.latestVersionCode
import ru.studytime.app.Prefs.latestVersionName
import ru.studytime.app.Prefs.mathOperations
import ru.studytime.app.Prefs.mathRanges
import ru.studytime.app.Prefs.rewardMin
import ru.studytime.app.Prefs.serverUrl
import ru.studytime.app.Prefs.serviceEnabled
import ru.studytime.app.Prefs.setDiscEnabled
import ru.studytime.app.Prefs.spentTodaySec
import ru.studytime.app.Prefs.streak
import ru.studytime.app.Prefs.totalCorrect
import ru.studytime.app.Prefs.totalEarnedSec
import ru.studytime.app.Prefs.totalSpentSec
import ru.studytime.app.Prefs.totalWrong

/**
 * РОДИТЕЛЬСКАЯ ЧАСТЬ (вход по PIN из MainActivity):
 * разрешения, правила заработка, дисциплины, блокируемые приложения,
 * статистика и журнал ответов.
 */
class ParentActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var statusView: TextView? = null
    private var toggleBtn: Button? = null
    private var syncStatusView: TextView? = null
    private var updateStatusView: TextView? = null

    private val refresher = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        root.addView(label("Родительская панель", 20f, bold = true, color = Color.parseColor("#1565C0")))

        statusView = label("", 14f).also { root.addView(it) }

        // --- Разрешения ---
        root.addView(label("Разрешения:", 16f, bold = true))
        root.addView(Button(this).apply {
            text = "Статистика использования"
            setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        })
        root.addView(Button(this).apply {
            text = "Показ поверх приложений"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:$packageName")))
            }
        })
        root.addView(Button(this).apply {
            text = "Специальные возможности (мгновенная блокировка)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })

        // --- Сервис ---
        toggleBtn = Button(this).apply {
            setOnClickListener {
                if (serviceEnabled) {
                    BlockerService.stop(this@ParentActivity)
                    serviceEnabled = false
                } else {
                    BlockerService.start(this@ParentActivity)
                    serviceEnabled = true
                }
                refreshUi()
            }
        }.also { root.addView(it) }

        root.addView(Button(this).apply {
            text = "＋ Добавить 5 минут (тест)"
            setOnClickListener {
                balanceSec = balanceSec + 300
            }
        })

        // --- Синхронизация с сервером ---
        root.addView(label("Синхронизация с сервером:", 16f, bold = true))
        syncStatusView = label("", 13f, color = Color.DKGRAY).also { root.addView(it) }

        val serverInput = EditText(this).apply {
            setText(serverUrl)
            hint = "Адрес сервера"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        serverInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val v = serverInput.text.toString().trim()
                if (v.isNotEmpty()) serverUrl = v
            }
        }
        root.addView(serverInput)

        val codeInput = EditText(this).apply {
            hint = "Код привязки из веб-кабинета"
            setSingleLine()
        }
        root.addView(codeInput)

        val pairBtn = Button(this).apply { text = "Привязать устройство" }
        pairBtn.setOnClickListener {
            serverUrl = serverInput.text.toString().trim() // сохранить адрес даже без потери фокуса
            val code = codeInput.text.toString().trim()
            if (code.isEmpty()) return@setOnClickListener
            pairBtn.isEnabled = false
            pairBtn.text = "Привязка…"
            SyncManager.pair(this, code) { ok, msg ->
                handler.post {
                    pairBtn.isEnabled = true
                    pairBtn.text = "Привязать устройство"
                    if (ok) codeInput.text.clear()
                    android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()
                    refreshUi()
                }
            }
        }
        root.addView(pairBtn)

        val syncRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        syncRow.addView(Button(this).apply {
            text = "⟳ Синхронизировать"
            setOnClickListener {
                SyncManager.requestSync(this@ParentActivity, force = true)
                refreshUi()
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        syncRow.addView(Button(this).apply {
            text = "Отвязать"
            setOnClickListener {
                clearPairing()
                refreshUi()
            }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(syncRow)

        // --- Обновление приложения ---
        root.addView(label("Обновление приложения:", 16f, bold = true))
        updateStatusView = label("", 13f, color = Color.DKGRAY).also { root.addView(it) }
        val updateBtn = Button(this).apply { text = "Проверить обновление" }
        val downloadBtn = Button(this).apply {
            text = "Скачать и установить"
            visibility = View.GONE
        }
        updateBtn.setOnClickListener {
            updateBtn.isEnabled = false
            updateBtn.text = "Проверка…"
            UpdateManager.checkNow(this) { info, hasUpdate, error ->
                handler.post {
                    updateBtn.isEnabled = true
                    updateBtn.text = "Проверить обновление"
                    when {
                        error != null -> android.widget.Toast.makeText(this, error, android.widget.Toast.LENGTH_LONG).show()
                        hasUpdate && info != null -> {
                            downloadBtn.visibility = View.VISIBLE
                            android.widget.Toast.makeText(this,
                                "Доступна версия ${info.versionName}", android.widget.Toast.LENGTH_LONG).show()
                        }
                        else -> android.widget.Toast.makeText(this,
                            "Установлена последняя версия", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    refreshUi()
                }
            }
        }
        downloadBtn.setOnClickListener {
            if (UpdateManager.startDownload(this)) {
                android.widget.Toast.makeText(this,
                    "Скачивание началось. По завершении откроется установка.",
                    android.widget.Toast.LENGTH_LONG).show()
            } else {
                android.widget.Toast.makeText(this,
                    "Сначала привяжите устройство к серверу",
                    android.widget.Toast.LENGTH_LONG).show()
            }
        }
        root.addView(updateBtn)
        root.addView(downloadBtn)

        // --- Правила заработка ---
        root.addView(label("Правила заработка:", 16f, bold = true))
        root.addView(numberRow("Минут за правильный ответ:", rewardMin) { rewardMin = it })
        root.addView(numberRow("Дневной потолок заработка (мин):", dailyCapMin) { dailyCapMin = it })

        // --- Задачи: опции математики ---
        root.addView(label("Задачи (математика):", 16f, bold = true))
        root.addView(mathOptionsView())
        root.addView(label(
            "Настройки прилетают из веб-кабинета при синхронизации. " +
            "Скоро: русский язык, английский язык.",
            12f, color = Color.GRAY
        ))

        // --- Статистика ---
        root.addView(label("Статистика:", 16f, bold = true))
        TaskEngine.rolloverDayIfNeeded(this)
        val total = totalCorrect + totalWrong
        val accuracy = if (total > 0) "${totalCorrect * 100 / total}%" else "—"
        root.addView(label(buildString {
            append("Сегодня заработано: ${earnedTodaySec / 60} мин, потрачено: ${spentTodaySec / 60} мин\n")
            append("Всего заработано: ${totalEarnedSec / 60} мин, потрачено: ${totalSpentSec / 60} мин\n")
            append("Ответов: $total (✅ $totalCorrect / ❌ $totalWrong), точность: $accuracy\n")
            append("Текущая серия: $streak")
        }, 14f))

        // --- Журнал ---
        root.addView(label("Журнал ответов (последние):", 16f, bold = true))
        val entries = journal().take(30)
        if (entries.isEmpty()) {
            root.addView(label("Пока пусто", 13f, color = Color.GRAY))
        } else {
            for (entry in entries) {
                val parts = entry.split("\t")
                root.addView(label(parts.joinToString("  "), 12f, color = Color.DKGRAY))
            }
        }

        // --- Блокируемые приложения ---
        root.addView(label("Блокируемые приложения:", 16f, bold = true))
        loadApps(root)

        val scroll = ScrollView(this).apply { addView(root) }
        setContentView(scroll)
        refreshUi()
    }

    /** Редактор опций математики: включение, операции и диапазоны галочками. */
    private fun mathOptionsView(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        box.addView(CheckBox(this).apply {
            text = TaskEngine.MATH_TITLE
            textSize = 15f
            isChecked = discEnabled(TaskEngine.MATH_ID, default = true)
            setOnCheckedChangeListener { _, checked ->
                setDiscEnabled(TaskEngine.MATH_ID, checked)
            }
        })

        val ops = mathOperations.toMutableSet()
        val ranges = mathRanges.toMutableSet()

        box.addView(label("Операции:", 13f, bold = true))
        for ((id, title) in TaskEngine.OPERATION_TITLES) {
            box.addView(CheckBox(this).apply {
                text = title
                textSize = 14f
                isChecked = id in ops
                setOnCheckedChangeListener { _, checked ->
                    if (checked) ops.add(id) else ops.remove(id)
                    mathOperations = ops
                }
            })
        }

        box.addView(label("Диапазоны чисел:", 13f, bold = true))
        for ((id, title) in TaskEngine.RANGE_TITLES) {
            box.addView(CheckBox(this).apply {
                text = title
                textSize = 14f
                isChecked = id in ranges
                setOnCheckedChangeListener { _, checked ->
                    if (checked) ranges.add(id) else ranges.remove(id)
                    mathRanges = ranges
                }
            })
        }
        return box
    }

    private fun numberRow(title: String, initial: Int, onChange: (Int) -> Unit): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(label(title, 14f),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f))
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(initial.toString())
            setEms(3)
        }
        row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        input.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                input.text.toString().toIntOrNull()?.let { onChange(it) }
            }
        }
        return row
    }

    private fun loadApps(container: LinearLayout) {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }
            .filter { it.first != packageName }
            .sortedBy { it.second.lowercase() }

        val selected = blockedPackages.toMutableSet()

        for ((pkg, labelText) in apps) {
            val cb = CheckBox(this).apply {
                text = "$labelText\n$pkg"
                textSize = 13f
                isChecked = pkg in selected
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selected.add(pkg) else selected.remove(pkg)
                    blockedPackages = selected
                }
            }
            container.addView(cb)
        }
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
        val sv = statusView ?: return
        val tb = toggleBtn ?: return

        val usage = hasUsageAccess()
        val overlay = Settings.canDrawOverlays(this)
        val a11y = hasAccessibility()
        val blocked = blockedPackages.size

        sv.text = buildString {
            append(if (usage) "✅ Статистика" else "⚠️ Статистика: НЕ разрешена")
            append("   ")
            append(if (overlay) "✅ Overlay" else "⚠️ Overlay: НЕ разрешён")
            append("\n")
            append(if (a11y) "✅ Спец. возможности" else "⚠️ Спец. возможности: выключены (задержка ~1 сек)")
            append("\n")
            append("Блокируется приложений: $blocked")
        }
        tb.text = if (serviceEnabled) "⏹ Остановить слежение" else "▶ Запустить слежение"

        syncStatusView?.text = if (SyncManager.isPaired(this)) {
            val last = if (lastSyncAt > 0)
                java.text.SimpleDateFormat("dd.MM HH:mm:ss", java.util.Locale.US)
                    .format(java.util.Date(lastSyncAt))
            else "ещё не было"
            buildString {
                append("✅ Привязано (ребёнок: ${childId.take(8)}…)\n")
                append("Последняя синхронизация: $last")
                if (SyncManager.syncing) append(" (идёт синхронизация…)")
                if (lastSyncError.isNotEmpty()) append("\n⚠️ $lastSyncError")
            }
        } else {
            "⚠️ Устройство не привязано. Создайте код привязки в веб-кабинете и введите его ниже."
        }

        updateStatusView?.text = run {
            val current = UpdateManager.currentVersionCode(this)
            val latest = latestVersionCode
            if (latest > current) "⬆️ Доступна новая версия: $latestVersionName (установлена: $current)"
            else "Версия: $current (последняя известная на сервере: ${if (latest > 0) latest else "—"})"
        }
    }

    private fun hasUsageAccess(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun hasAccessibility(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains(packageName, ignoreCase = true)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun label(text: String, size: Float, bold: Boolean = false, color: Int = Color.BLACK): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(color)
            setPadding(0, dp(6), 0, dp(2))
        }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
