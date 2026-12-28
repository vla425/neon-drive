package com.neondrive.player

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.flow.MutableStateFlow

object NavState {
    val maneuver = MutableStateFlow<String?>(null)
    val street = MutableStateFlow<String?>(null)
    val distance = MutableStateFlow<String?>(null)
    val limit = MutableStateFlow<Int?>(null)
    @Volatile var active: Boolean = false
    @Volatile var updated: Long = 0L
    @Volatile var arrow: String = ""
    @Volatile var angle: Float = 0f
    @Volatile var raw: String = ""
}

class NavListenerService : NotificationListenerService() {

    private val navPackages = setOf(
        "ru.yandex.yandexnavi",
        "ru.yandex.yandexmaps",
        "com.google.android.apps.maps",
        "com.waze"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in navPackages) return
        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val all = "$title $text $big".replace('\n', ' ')
        if (all.isBlank()) return
        NavState.raw = all

        val dist = Regex("(\\d+[.,]?\\d*\\s*(?:м|км))", RegexOption.IGNORE_CASE)
            .find(all)?.value
        NavState.distance.value = dist

        val lower = all.lowercase()
        val glyphDir = when {
            all.contains("\u21B0") || all.contains("\u2B05") || all.contains("\u2190") -> "left"
            all.contains("\u21B1") || all.contains("\u27A1") || all.contains("\u2192") -> "right"
            all.contains("\u21BA") || all.contains("\u27F2") -> "uturn"
            else -> null
        }
        val dir = glyphDir ?: when {
            lower.contains("разворот") -> "uturn"
            lower.contains("налево") || lower.contains("левый") || lower.contains("левее") || lower.contains("держитесь левее") -> "left"
            lower.contains("направо") || lower.contains("правый") || lower.contains("правее") || lower.contains("держитесь правее") -> "right"
            lower.contains("turn right") -> "right"
            lower.contains("turn left") -> "left"
            lower.contains("u-turn") -> "uturn"
            lower.contains("кругов") -> "round"
            lower.contains("прямо") || lower.contains("продолжайте") -> "straight"
            lower.contains("прибы") -> "finish"
            else -> null
        }
        NavState.maneuver.value = dir ?: NavState.maneuver.value
        if (dir != null) {
            NavState.angle = when (dir) {
                "left" -> -90f
                "right" -> 90f
                "uturn", "finish" -> 180f
                else -> 0f
            }
        }
        NavState.arrow = when (dir) {
            "left" -> "←"
            "right" -> "→"
            "uturn" -> "↺"
            "finish" -> "⚑"
            else -> "↑"
        }
        NavState.active = true
        NavState.updated = System.currentTimeMillis()

        val street = text.replace(Regex("\\d+[.,]?\\d*\\s*(?:м|км)", RegexOption.IGNORE_CASE), "").trim()
        NavState.street.value = street.ifBlank { null }

        val lim = Regex("(?:ограничение|лимит|знак)\\D{0,12}(\\d{2,3})", RegexOption.IGNORE_CASE)
            .find(all)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (lim != null) NavState.limit.value = lim
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in navPackages) return
        NavState.active = false
        NavState.maneuver.value = null
        NavState.street.value = null
        NavState.distance.value = null
        NavState.limit.value = null
        NavState.arrow = ""
    }

    override fun onListenerConnected() {
        NavState.active = false
    }
}
