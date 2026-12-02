package ru.studytime.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.blockedPackages
import ru.studytime.app.Prefs.lastUpdateCheck
import ru.studytime.app.Prefs.latestVersionName
import ru.studytime.app.Prefs.serviceEnabled
import ru.studytime.app.Prefs.spentTodaySec
import ru.studytime.app.Prefs.totalSpentSec

/**
 * Основной сервис: раз в секунду проверяет, какое приложение на экране.
 * Если оно в списке блокируемых:
 *  - баланс > 0 → время тратится (списываем секунды);
 *  - баланс = 0 → показываем overlay с задачей.
 * Мгновенную реакцию на открытие приложения даёт BlockerAccessibilityService,
 * здесь — надёжный таймер списания и подстраховка.
 */
class BlockerService : Service() {

    companion object {
        const val CHANNEL_ID = "studytime_channel"
        const val NOTIF_ID = 1
        const val TICK_MS = 1000L
        /** Период фоновой синхронизации с сервером — каждые 5 минут */
        const val SYNC_EVERY_TICKS = 300
        /** Проверка обновлений — каждые 6 часов */
        const val UPDATE_CHECK_MS = 6 * 3600_000L

        fun start(ctx: Context) {
            val intent = Intent(ctx, BlockerService::class.java)
            ctx.startForegroundService(intent)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BlockerService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var lastForeground: String? = null
    private var tickCount = 0
    private var downloadReceiver: android.content.BroadcastReceiver? = null

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, buildNotification("StudyTime активен"))
        handler.post(ticker)
        // Синхронизация при старте сервиса (настройки, бонусы)
        SyncManager.requestSync(this, force = true)
        // Приём завершения скачивания обновления
        downloadReceiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val id = intent.getLongExtra(android.app.DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                UpdateManager.onDownloadComplete(context, id)
            }
        }
        val filter = android.content.IntentFilter(android.app.DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(downloadReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(downloadReceiver, filter)
        }
        checkForUpdateIfDue()
    }

    /** Фоновая проверка обновлений: не чаще раза в 6 часов, с уведомлением. */
    private fun checkForUpdateIfDue(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheck < UPDATE_CHECK_MS) return
        UpdateManager.checkNow(this) { _, hasUpdate, _ ->
            if (hasUpdate) UpdateManager.showUpdateNotification(this, latestVersionName)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        serviceEnabled = true
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        Overlay.hide(this)
        downloadReceiver?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }
        serviceEnabled = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun tick() {
        tickCount++
        if (tickCount % SYNC_EVERY_TICKS == 0) {
            SyncManager.requestSync(this)
            checkForUpdateIfDue()
        }
        val blocked = blockedPackages
        if (blocked.isEmpty()) {
            Overlay.hide(this)
            return
        }

        // Экран выключен — время не тратим
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isInteractive) {
            if (Overlay.isShowing) Overlay.hide(this)
            updateNotification("Баланс: ${formatTime(balanceSec)}")
            return
        }

        // События отражают только СМЕНУ приложения. Если новых событий нет —
        // на экране остаётся то же приложение, что и раньше.
        val newForeground = getForegroundPackage()
        if (newForeground != null) {
            lastForeground = newForeground
        }
        val foreground = lastForeground

        if (foreground != null && foreground in blocked && foreground != packageName) {
            if (balanceSec > 0) {
                balanceSec = balanceSec - 1
                TaskEngine.rolloverDayIfNeeded(this)
                spentTodaySec = spentTodaySec + 1
                totalSpentSec = totalSpentSec + 1
                if (balanceSec <= 0) {
                    Overlay.show(this)
                }
            } else {
                Overlay.show(this)
            }
            updateNotification("Осталось: ${formatTime(balanceSec)}")
        } else {
            // Заблокированное приложение закрыто — прячем заглушку
            if (Overlay.isShowing) Overlay.hide(this)
            updateNotification("Баланс: ${formatTime(balanceSec)}")
        }
    }

    private fun getForegroundPackage(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val begin = end - 10_000
        val events = usm.queryEvents(begin, end)
        val event = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            ) {
                last = event.packageName
            }
        }
        return last
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification =
        Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(NOTIF_ID, buildNotification(text))
    }

    private fun formatTime(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)
}
