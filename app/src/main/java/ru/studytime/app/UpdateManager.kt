package ru.studytime.app

import android.app.DownloadManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import org.json.JSONObject
import ru.studytime.app.Prefs.deviceToken
import ru.studytime.app.Prefs.lastUpdateCheck
import ru.studytime.app.Prefs.latestVersionCode
import ru.studytime.app.Prefs.latestVersionName
import ru.studytime.app.Prefs.serverUrl
import ru.studytime.app.Prefs.updateDownloadId
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Самообновление приложения.
 *
 * Полностью тихая установка без Google Play / Device Owner невозможна,
 * поэтому схема такая: проверка версии → скачивание APK через системный
 * DownloadManager → системный диалог установки (один тап «Установить»).
 *
 * Если установка из неизвестных источников для приложения не разрешена —
 * открываем соответствующий экран настроек.
 */
object UpdateManager {

    private const val TIMEOUT_MS = 15_000
    const val NOTIF_ID_UPDATE = 2

    data class ReleaseInfo(
        val versionCode: Int,
        val versionName: String,
        val notes: String,
        val size: Long,
        val sha256: String
    )

    fun currentVersionCode(ctx: Context): Int = try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt()
        else @Suppress("DEPRECATION") info.versionCode
    } catch (_: Exception) { 0 }

    /** Проверить наличие новой версии на сервере. Колбэк приходит из фонового потока. */
    fun checkNow(ctx: Context, callback: (info: ReleaseInfo?, hasUpdate: Boolean, error: String?) -> Unit) {
        val app = ctx.applicationContext
        Thread {
            try {
                val conn = (URL("${app.serverUrl}/api/v1/app/version").openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = TIMEOUT_MS
                    readTimeout = TIMEOUT_MS
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    val code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                    if (code !in 200..299) {
                        callback(null, false, "HTTP $code")
                        return@Thread
                    }
                    val data = JSONObject(text).getJSONObject("data")
                    val info = ReleaseInfo(
                        versionCode = data.getInt("versionCode"),
                        versionName = data.optString("versionName", ""),
                        notes = data.optString("notes", ""),
                        size = data.optLong("size", 0),
                        sha256 = data.optString("sha256", "")
                    )
                    app.lastUpdateCheck = System.currentTimeMillis()
                    app.latestVersionCode = info.versionCode
                    app.latestVersionName = info.versionName
                    callback(info, info.versionCode > currentVersionCode(app), null)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                callback(null, false, "Нет связи: ${e.javaClass.simpleName}")
            }
        }.start()
    }

    /** Запустить скачивание APK через системный DownloadManager. */
    fun startDownload(ctx: Context): Boolean {
        if (ctx.deviceToken.isEmpty()) return false
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse("${ctx.serverUrl}/api/v1/app/download"))
            .addRequestHeader("Authorization", "Bearer ${ctx.deviceToken}")
            .setTitle("StudyTime: обновление")
            .setDescription("Скачивание новой версии…")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(ctx, Environment.DIRECTORY_DOWNLOADS, "studytime-update.apk")
        ctx.updateDownloadId = dm.enqueue(req)
        return true
    }

    /** Завершение скачивания (вызывается ресивером из BlockerService). */
    fun onDownloadComplete(ctx: Context, downloadId: Long) {
        if (downloadId <= 0 || downloadId != ctx.updateDownloadId) return
        installDownloaded(ctx)
    }

    /** Показать системный диалог установки скачанного APK. */
    fun installDownloaded(ctx: Context) {
        val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = ctx.updateDownloadId
        if (id <= 0) return

        val cursor = dm.query(DownloadManager.Query().setFilterById(id))
        cursor?.use {
            if (!it.moveToFirst()) return
            val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            if (status != DownloadManager.STATUS_SUCCESSFUL) return
        } ?: return

        // Нет разрешения на установку из этого источника — открываем настройки
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }

        val uri = dm.getUriForDownloadedFile(id) ?: return
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    /** Уведомление «доступно обновление» (тап — открывает приложение). */
    fun showUpdateNotification(ctx: Context, versionName: String) {
        val intent = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = Notification.Builder(ctx, BlockerService.CHANNEL_ID)
            .setContentTitle("StudyTime: доступно обновление")
            .setContentText("Версия $versionName готова к установке")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
            .notify(NOTIF_ID_UPDATE, notif)
    }
}
