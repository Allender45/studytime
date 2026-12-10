package ru.studytime.app

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import ru.studytime.app.Prefs.fcmToken

/**
 * Push-поддержка (Firebase Cloud Messaging).
 *
 * Push — это только сигнал "sync": данных в нём нет, приложение по сигналу
 * само забирает настройки и бонусы через обычную синхронизацию.
 * Если FCM недоступен (нет google-services.json, нет Google Play Services),
 * приложение продолжает работать на периодическом опросе.
 */

/** Инициализация: получить FCM-токен и отправить на сервер ближайшей синхронизацией. */
object PushManager {
    fun init(ctx: Context) {
        val app = ctx.applicationContext
        try {
            // Без google-services.json Firebase не инициализирован — просто выходим
            if (FirebaseApp.getApps(app).isEmpty()) return
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                val token = if (task.isSuccessful) task.result else null
                if (!token.isNullOrEmpty() && token != app.fcmToken) {
                    app.fcmToken = token
                    SyncManager.requestSync(app, force = true)
                }
            }
        } catch (_: Exception) { /* push на этом устройстве недоступен */ }
    }
}

/** Приём push: обновление токена и входящие сигналы синхронизации. */
class FcmService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        fcmToken = token
        SyncManager.requestSync(this, force = true)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data["action"] == "sync") {
            SyncManager.requestSync(this, force = true)
        }
    }
}
