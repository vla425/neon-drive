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
    val angleFlow = kotlinx.coroutines.flow.MutableStateFlow(0f)
    var angle: Float
        get() = angleFlow.value
        set(v) { angleFlow.value = v }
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
        val all = ("$title $text $big " + remoteTextOf(this, n)).replace('\n', ' ')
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
            lower.contains("поверните направо") || lower.contains("съезд направо") || lower.contains("перестро") && lower.contains("прав") -> "right"
            lower.contains("поверните налево") || lower.contains("съезд налево") || lower.contains("перестро") && lower.contains("лев") -> "left"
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
            ?: Regex("\\b(?:20|30|40|50|60|70|80|90|100|110|120|130)\\b(?!\\s*(?:м|км|мин|m))")
                .find(all)?.value?.toIntOrNull()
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


private fun remoteTextOf(ctx: android.content.Context, n: android.app.Notification): String {
    val views = n.bigContentView ?: n.contentView ?: return ""
    return try {
        val parent = android.widget.FrameLayout(ctx)
        val root = views.apply(ctx, parent)
        val sb = StringBuilder()
        fun walk(v: android.view.View?) {
            v?.contentDescription?.let { sb.append(' ').append(it) }
            when (v) {
                is android.widget.TextView -> sb.append(' ').append(v.text ?: "")
                is android.view.ViewGroup -> for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        (sb.toString() + " " + iconWords(ctx, n)).trim()
    } catch (e: Exception) {
        ""
    }
}

private fun iconWords(ctx: android.content.Context, n: android.app.Notification): String {
    val sb = StringBuilder()
    for (rv in listOfNotNull(n.bigContentView, n.contentView)) {
        try {
            val f = rv.javaClass.getDeclaredField("mActions")
            f.isAccessible = true
            val actions = f.get(rv) as? List<*> ?: continue
            for (a in actions) {
                val ac = a ?: continue
                val mf = ac.javaClass.getDeclaredField("methodName").apply { isAccessible = true }
                if ((mf.get(ac) as? String) != "setImageResource") continue
                val af = ac.javaClass.getDeclaredField("mArgs").apply { isAccessible = true }
                val args = af.get(ac) as? Array<*> ?: continue
                val id = args.getOrNull(1) as? Int ?: continue
                sb.append(' ').append(try {
                    ctx.resources.getResourceEntryName(id).replace('_', ' ')
                } catch (e: Exception) { "" })
            }
        } catch (e: Exception) {
        }
    }
    NavState.raw = "ICONS:" + sb.toString().trim()
    val low = sb.toString().lowercase()
    val a = when {
        low.contains("uturn") || low.contains("u turn") || low.contains("u_turn") ||
            low.contains("\u21ba") || low.contains("\u21b6") -> 180f
        low.contains("left") || low.contains("lev") || low.contains("\u2190") ||
            low.contains("\u2b05") || low.contains("\u21b0") || low.contains("\u21b2") -> -90f
        low.contains("right") || low.contains("prav") || low.contains("\u2192") ||
            low.contains("\u27a1") || low.contains("\u21b1") || low.contains("\u21b3") -> 90f
        low.contains("round") || low.contains("krug") -> 0f
        else -> null
    }
    if (a != null) {
        NavState.angle = a
        NavState.arrow = when {
            a < 0f -> "\u2190"
            a > 0f && a < 180f -> "\u2192"
            a >= 180f -> "\u21ba"
            else -> "\u2191"
        }
    }
    return when {
        low.contains("uturn") || low.contains("u turn") -> "разворот"
        low.contains("right") -> "направо"
        low.contains("left") -> "налево"
        low.contains("straight") || low.contains("continue") -> "прямо"
        else -> ""
    }
}
