package ru.studytime.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ru.studytime.app.Prefs.serviceEnabled

/** Автозапуск сервиса после перезагрузки, если он был включён. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && context.serviceEnabled) {
            try {
                BlockerService.start(context)
            } catch (_: Exception) {
                // На новых версиях Android запуск FGS из boot-ресивера может быть
                // ограничен — в прототипе просто игнорируем.
            }
        }
    }
}
