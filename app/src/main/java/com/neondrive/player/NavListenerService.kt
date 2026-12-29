package com.neondrive.player

import android.app.Notification
import android.content.Context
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
    val angleFlow = MutableStateFlow80f)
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

        val pkgCtx = try {
            createPackageContext(sbn.packageName, Context.CONTEXT_IGNORE_SECURITY)
        } catch (e: Exception) {
            this
        }
        val remote = remoteTextOf(pkgCtx, n)
        val icons = iconResourceNames(pkgCtx, n)
        val extraText = extrasTextOf(n)
        val all = cleanNav("$title $text $big $remote $icons $extraText")
        if (all.isBlank()) return
        NavState.raw = all

        val dist = Regex("(\\d+[.,]?\\d*\\s*(?:м|км))", RegexOption.IGNORE_CASE)
            .find(all)?.value
        NavState.distance.value = dist

        val dir = directionOf(all)
        if (dir != null) {
            NavState.maneuver.value = dir
            NavState.angle = when (dir) {
                "left" -> -90f
                "right" -> 90f
                "uturn", "finish" -> 180f
                else -> 0f
            }
            NavState.arrow = when (dir) {
                "left" -> "←"
                "right" -> "→"
                "uturn" -> "↺"
                "finish" -> "⚑"
                else -> "↑"
            }
        } else if (NavState.arrow.isEmpty()) {
            NavState.arrow = "↑"
        }
        NavState.active = true
        NavState.updated = System.currentTimeMillis()

        val street = text.replace(Regex("\\d+[.,]?\\d*\\s*(?:м|км)", RegexOption.IGNORE_CASE), "")
            .trim().trim(',', ';', '-', '•', '|').trim()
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

private fun directionOf(all: String): String? {
    val lower = all.lowercase()
    if (all.contains("\u21BA") || all.contains("\u27F2") || all.contains("\u21B6") || all.contains("\u21B7") ||
        lower.contains("uturn") || lower.contains("u-turn") || lower.contains("u_turn") || lower.contains("u turn")
    ) return "uturn"
    if (all.contains("\u21B0") || all.contains("\u2B05") || all.contains("\u2190") || all.contains("\u21D0")) return "left"
    if (all.contains("\u21B1") || all.contains("\u27A1") || all.contains("\u2192") || all.contains("\u21D2")) return "right"
    if (lower.contains("разворот")) return "uturn"
    if (lower.contains("кругов") || lower.contains("roundabout")) return "round"
    if (lower.contains("прибы") || lower.contains("finish") || lower.contains("arrive")) return "finish"
    if (lower.contains("налево") || lower.contains("левый") || lower.contains("левее") ||
        lower.contains("держитесь левее") || lower.contains("turn left") || lower.contains("keep left") ||
        lower.contains("left") || Regex("\\blev\\b").containsMatchIn(lower)
    ) return "left"
    if (lower.contains("направо") || lower.contains("правый") || lower.contains("правее") ||
        lower.contains("держитесь правее") || lower.contains("turn right") || lower.contains("keep right") ||
        lower.contains("right") || Regex("\\bprav\\b").containsMatchIn(lower)
    ) return "right"
    if (lower.contains("прямо") || lower.contains("продолжайте") || lower.contains("straight") ||
        lower.contains("continue") || lower.contains("forward")
    ) return "straight"
    return null
}

private fun remoteTextOf(ctx: Context, n: Notification): String {
    val sb = StringBuilder()
    for (views in listOfNotNull(n.bigContentView, n.contentView)) {
        try {
            val parent = android.widget.FrameLayout(ctx)
            val root = views.apply(ctx, parent)
            fun walk(v: android.view.View?) {
                if (v == null) return
                v.contentDescription?.let { if (it.isNotBlank()) sb.append(' ').append(it) }
                when (v) {
                    is android.widget.TextView -> if (v.text?.isNotBlank() == true) sb.append(' ').append(v.text)
                    is android.view.ViewGroup -> for (i in 0 until v.childCount) walk(v.getChildAt(i))
                    else -> {}
                }
            }
            walk(root)
        } catch (e: Exception) {
        }
    }
    return sb.toString().trim()
}

private fun iconResourceNames(ctx: Context, n: Notification): String {
    val sb = StringBuilder()
    for (rv in listOfNotNull(n.bigContentView, n.contentView)) {
        try {
            val f = rv.javaClass.getDeclaredField("mActions")
            f.isAccessible = true
            val actions = f.get(rv) as? List<*> ?: continue
            for (a in actions) {
                val ac = a ?: continue
                val mf = ac.javaClass.getDeclaredField("methodName").apply { isAccessible = true }
                val method = mf.get(ac) as? String ?: continue
                val af = ac.javaClass.getDeclaredField("mArgs").apply { isAccessible = true }
                val args = af.get(ac) as? Array<*> ?: continue
                when (method) {
                    "setImageResource", "setImageViewResource" -> {
                        val id = args.getOrNull(1) as? Int
                        if (id != null) {
                            try {
                                sb.append(' ').append(ctx.resources.getResourceEntryName(id).replace('_', ' '))
                            } catch (e: Exception) {
                            }
                        }
                    }
                    "setContentDescription", "setTextViewText", "setContentTitle", "setContentText" -> {
                        val t = args.getOrNull(1)?.toString()
                        if (!t.isNullOrBlank()) sb.append(' ').append(t)
                    }
                }
            }
        } catch (e: Exception) {
        }
    }
    return sb.toString().trim()
}

private fun extrasTextOf(n: Notification): String {
    val sb = StringBuilder()
    val ex = n.extras ?: return ""
    for (key in ex.keySet()) {
        val v = ex.get(key)
        if (v is CharSequence) sb.append(' ').append(v.toString())
        if (v is Array<*>) for (e in v) if (e is CharSequence) sb.append(' ').append(e.toString())
    }
    for (a in n.actions ?: emptyArray()) {
        val t = a.title
        if (t != null) sb.append(' ').append(t.toString())
    }
    val ticker = n.tickerText
    if (ticker != null) sb.append(' ').append(ticker.toString())
    return sb.toString()
}

private fun cleanNav(raw: String): String {
    val parts = raw
        .replace('\u00A0', ' ')
        .replace('\n', ' ')
        .split("•", "|", "  ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    val out = ArrayList<String>()
    for (p in parts) {
        if (out.none { it.equals(p, ignoreCase = true) }) out.add(p)
    }
    return out.joinToString(" ").take(400)
}
