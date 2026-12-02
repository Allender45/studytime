package ru.studytime.app

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import ru.studytime.app.Prefs.balanceSec
import ru.studytime.app.Prefs.blockedPackages
import ru.studytime.app.Prefs.serviceEnabled

/**
 * Accessibility Service: мгновенно реагирует на открытие
 * заблокированного приложения (без задержки опроса) и подстраховывает
 * основной сервис, если тот остановился.
 */
class BlockerAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        if (pkg in blockedPackages) {
            // Подстраховка: если основной сервис умер — поднимаем
            if (!serviceEnabled) {
                try { BlockerService.start(this) } catch (_: Exception) {}
            }
            if (balanceSec <= 0) {
                Overlay.show(this)
            }
        }
    }

    override fun onInterrupt() {}
}
