package com.neondrive.player

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object NavState {
    val maneuver = MutableStateFlow<String?>(null)
    val hint = MutableStateFlow<String?>(null)
    val street = MutableStateFlow<String?>(null)
    val distance = MutableStateFlow<String?>(null)
    val limit = MutableStateFlow<Int?>(null)
    val weakLimit = MutableStateFlow<Int?>(null)
    val icon = MutableStateFlow<Bitmap?>(null)
    val activeFlow = MutableStateFlow(false)
    var active: Boolean
        get() = activeFlow.value
        set(v) { activeFlow.value = v }
    @Volatile var updated: Long = 0L
    @Volatile var arrow: String = ""
    val angleFlow = MutableStateFlow(0f)
    var angle: Float
        get() = angleFlow.value
        set(v) { angleFlow.value = v }
    @Volatile var raw: String = ""
}

private data class UiCapture(val text: String, val iconWords: String, val icon: Bitmap?)

private data class IconStats(
    val transparent: Float,
    val coverage: Float,
    val saturation: Float,
    val aspect: Float,
    val w: Int,
    val h: Int
)

private class IconCandidate(
    val bitmap: Bitmap,
    val stats: IconStats,
    val source: String
)

class NavListenerService : NotificationListenerService() {

    private val navPackages = setOf(
        "ru.yandex.yandexnavi",
        "ru.yandex.yandexmaps",
        "com.google.android.apps.maps",
        "ru.dublgis.dgismobile",
        "com.waze"
    )

    private val activeKeys = HashSet<String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in navPackages) return
        handlePosted(sbn)
    }

    private fun handlePosted(sbn: StatusBarNotification) {
        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val info = extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString().orEmpty()
        val summary = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString().orEmpty()

        val pkgCtx = try {
            createPackageContext(sbn.packageName, Context.CONTEXT_IGNORE_SECURITY)
        } catch (e: Exception) {
            null
        }
        val ui = if (pkgCtx != null) captureUi(pkgCtx, n) else UiCapture("", "", null)
        val remote = ui.text
        val icons = ui.iconWords
        val extraText = extrasTextOf(n)
        val extraBody = cleanNav(listOf(sub, info, summary, big, remote).filter { it.isNotBlank() }.joinToString(" "))
        val all = cleanNav(listOf(title, text, sub, info, summary, big, remote, icons, extraText).filter { it.isNotBlank() }.joinToString(" "))
        if (all.isBlank()) return

        val dist = distanceOf(all)
        val dir = directionOf(all)
        val navHint = hintOf(all, dir)
        val fallbackSources = listOf(text, big, extraBody, remote).filter { it.isNotBlank() }
        val street = extractStreet(all, fallbackSources)

        val looksLikeNav = n.category == Notification.CATEGORY_NAVIGATION || sbn.isOngoing ||
            dir != null || navHint != null || street != null || ui.icon != null
        if (!looksLikeNav) return
        if (dist == null && dir == null && navHint == null && street == null && ui.icon == null) return

        NavState.raw = all
        NavState.distance.value = dist
        if (ui.icon != null) NavState.icon.value = ui.icon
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
        NavState.hint.value = navHint
        NavState.street.value = street
        NavState.limit.value = strictLimitOf(all)
        NavState.weakLimit.value = weakLimitOf(all)
        activeKeys.add(keyOf(sbn))
        NavState.active = true
        NavState.updated = System.currentTimeMillis()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName !in navPackages) return
        activeKeys.remove(keyOf(sbn))
        if (activeKeys.isEmpty()) clearNav()
    }

    override fun onListenerConnected() {
        activeKeys.clear()
        clearNav()
        val current = runCatching { activeNotifications }.getOrNull() ?: return
        for (sbn in current) {
            if (sbn.packageName in navPackages) handlePosted(sbn)
        }
    }

    override fun onListenerDisconnected() {
        activeKeys.clear()
        clearNav()
    }

    private fun clearNav() {
        NavState.active = false
        NavState.maneuver.value = null
        NavState.hint.value = null
        NavState.street.value = null
        NavState.distance.value = null
        NavState.limit.value = null
        NavState.weakLimit.value = null
        NavState.icon.value = null
        NavState.arrow = ""
        NavState.raw = ""
    }

    private fun keyOf(sbn: StatusBarNotification): String = sbn.key ?: (sbn.packageName + ":" + sbn.id)
}

private fun renderDrawable(d: Drawable?, maxDim: Int = 144): Bitmap? {
    if (d == null) return null
    val iw = d.intrinsicWidth
    val ih = d.intrinsicHeight
    val w = if (iw > 0) iw else 64
    val h = if (ih > 0) ih else 64
    if (w <= 0 || h <= 0) return null
    val scale = min(1f, maxDim.toFloat() / max(w, h).toFloat())
    val bw = max(1, (w * scale + 0.5f).toInt())
    val bh = max(1, (h * scale + 0.5f).toInt())
    return try {
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        d.setBounds(0, 0, bw, bh)
        d.draw(canvas)
        bmp
    } catch (e: Exception) {
        null
    }
}

private fun analyzeIcon(bmp: Bitmap): IconStats? {
    val w = bmp.width
    val h = bmp.height
    if (w < 12 || h < 12) return null
    val step = max(1, min(w, h) / 96)
    var samples = 0
    var opaque = 0
    var satSum = 0f
    var y = 0
    while (y < h) {
        var x = 0
        while (x < w) {
            val p = bmp.getPixel(x, y)
            samples++
            val a = Color.alpha(p)
            if (a > 40) {
                opaque++
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                if (mx > 0) satSum += (mx - mn).toFloat() / mx.toFloat()
            }
            x += step
        }
        y += step
    }
    if (samples == 0 || opaque == 0) return null
    val coverage = opaque.toFloat() / samples.toFloat()
    val saturation = satSum / opaque.toFloat()
    return IconStats(1f - coverage, coverage, saturation, w.toFloat() / h.toFloat(), w, h)
}

private fun IconStats.maneuverScore(): Float {
    if (transparent < 0.30f) return -1f
    if (coverage < 0.04f || coverage > 0.55f) return -1f
    if (saturation > 0.24f) return -1f
    if (w < 20 || h < 20) return -1f
    if (aspect < 0.5f || aspect > 2.2f) return -1f
    var score = min(w, h).toFloat()
    score -= abs(aspect - 1f) * 20f
    if (coverage in 0.10f..0.42f) score += 30f
    return score
}

private fun sourceBoost(source: String): Float {
    val l = source.lowercase()
    val keys = listOf(
        "maneuver", "turn", "arrow", "direction", "left", "right", "uturn", "u turn",
        "round", "next", "nav", "route", "поворот", "направлен", "стрел", "указател",
        "маршрут", "маневр"
    )
    return if (keys.any { l.contains(it) }) 400f else 0f
}

private fun idName(ctx: Context, id: Int): String {
    if (id == 0 || id == View.NO_ID) return ""
    return try {
        ctx.resources.getResourceEntryName(id)
    } catch (e: Exception) {
        ""
    }
}

private fun captureUi(ctx: Context, n: Notification): UiCapture {
    val texts = ArrayList<String>()
    val iconWords = StringBuilder()
    val candidates = ArrayList<IconCandidate>()

    fun addCandidate(bmp: Bitmap?, source: String) {
        if (bmp == null || bmp.isRecycled) return
        val stats = analyzeIcon(bmp) ?: return
        candidates.add(IconCandidate(bmp, stats, source))
    }

    fun scanActions(rv: RemoteViews) {
        val actions = try {
            val f = RemoteViews::class.java.getDeclaredField("mActions")
            f.isAccessible = true
            f.get(rv) as? List<*> ?: emptyList<Any?>()
        } catch (e: Throwable) {
            emptyList<Any?>()
        }
        fun handleValue(v: Any?, depth: Int, method: String) {
            if (v == null || depth > 3) return
            when (v) {
                is CharSequence -> {
                    val s = v.toString()
                    if (s.isNotBlank()) {
                        texts.add(s)
                        if (method.contains("Image", true) || method.contains("ContentDescription", true)) {
                            iconWords.append(' ').append(s)
                        }
                    }
                }
                is Int -> {
                    val name = idName(ctx, v)
                    if (name.isNotBlank()) iconWords.append(' ').append(name.replace('_', ' '))
                }
                is Bitmap -> addCandidate(v, "action:" + method)
                is Icon -> {
                    try {
                        addCandidate(renderDrawable(v.loadDrawable(ctx)), "actionIcon:" + method)
                    } catch (e: Exception) {
                    }
                }
                is Drawable -> addCandidate(renderDrawable(v), "actionDrawable:" + method)
                is Array<*> -> for (e in v) handleValue(e, depth + 1, method)
                is List<*> -> for (e in v) handleValue(e, depth + 1, method)
                else -> {}
            }
        }
        for (a in actions) {
            if (a == null) continue
            val cls = a.javaClass
            var method = ""
            try {
                val mf = cls.getDeclaredField("methodName")
                mf.isAccessible = true
                method = mf.get(a) as? String ?: ""
            } catch (e: Throwable) {
            }
            val seenFields = HashSet<String>()
            var c: Class<*>? = cls
            while (c != null && c != Any::class.java) {
                for (f in c.declaredFields) {
                    if (!seenFields.add(f.name)) continue
                    if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                    if (f.name == "methodName" || f.name == "mActions") continue
                    try {
                        f.isAccessible = true
                        handleValue(f.get(a), 0, method)
                    } catch (e: Throwable) {
                    }
                }
                c = c.superclass
            }
        }
    }

    for (views in listOfNotNull(n.bigContentView, n.contentView)) {
        scanActions(views)
        try {
            val parent = FrameLayout(ctx)
            val root = views.apply(ctx, parent)
            fun walk(v: View?) {
                if (v == null) return
                val desc = v.contentDescription?.toString().orEmpty()
                if (desc.isNotBlank()) texts.add(desc)
                when (v) {
                    is TextView -> {
                        val t = v.text?.toString().orEmpty()
                        if (t.isNotBlank()) texts.add(t)
                    }
                    is ImageView -> {
                        val src = (desc + " " + idName(ctx, v.id)).trim()
                        addCandidate(renderDrawable(v.drawable), src)
                    }
                    else -> {}
                }
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
            }
            walk(root)
        } catch (e: Throwable) {
        }
    }

    try {
        addCandidate(renderDrawable(n.getLargeIcon()?.loadDrawable(ctx)), "largeIcon")
    } catch (e: Throwable) {
    }

    val chosen = candidates
        .filter { it.stats.maneuverScore() > 0f }
        .maxByOrNull { it.stats.maneuverScore() + sourceBoost(it.source) }

    val textOut = cleanNav(texts.joinToString(" "))
    val wordsOut = cleanNav(iconWords.toString())
    return UiCapture(textOut, wordsOut, chosen?.bitmap)
}

private val DISTANCE_REGEX = Regex(
    """(\d+(?:[.,]\d+)?)\s*(км|м|km|m|метров|метра|метр|meters?|metres?)(?![а-яёa-z/])""",
    RegexOption.IGNORE_CASE
)

private fun distanceOf(all: String): String? {
    val matches = DISTANCE_REGEX.findAll(all).toList()
    if (matches.isEmpty()) return null
    fun meters(m: MatchResult): Double {
        val v = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0
        val u = m.groupValues[2].lowercase()
        return if (u.startsWith("к") || u.startsWith("k")) v * 1000.0 else v
    }
    val best = matches.filter { meters(it) > 0.0 }.minByOrNull { meters(it) } ?: matches.first()
    return best.value.replace(Regex("""\s+"""), " ").trim()
}

private fun plausibleLimit(v: Int?): Int? = v?.takeIf { it in 20..140 && it % 10 == 0 }

/** Лимит, рядом с которым есть явные слова или единицы скорости. */
private fun strictLimitOf(all: String): Int? {
    Regex("(?:ограничение|лимит|знак|макс\\w* скор\\w*|speed limit)\\D{0,14}(\\d{2,3})", RegexOption.IGNORE_CASE)
        .find(all)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { plausibleLimit(it) }?.let { return it }
    Regex("""(?<!\d)(20|30|40|50|60|70|80|90|100|110|120|130|140)\s*(?:км/ч|км/час|km/h|kph)""", RegexOption.IGNORE_CASE)
        .find(all)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { plausibleLimit(it) }?.let { return it }
    return null
}

/**
 * Слабый сигнал: голое число из ряда лимитов в тексте уведомления.
 * Может быть номером дома/расстоянием, поэтому используется только если
 * совпадает с OSM-значением.
 */
private fun weakLimitOf(all: String): Int? =
    Regex("""(?<![\d:./,-])(20|30|40|50|60|70|80|90|100|110|120|130|140)(?![\d:.,/-]|\s*(?:м|км|мин|m|km|ч))""", RegexOption.IGNORE_CASE)
        .findAll(all).mapNotNull { plausibleLimit(it.groupValues[1].toIntOrNull()) }.firstOrNull()

private fun directionOf(all: String): String? {
    val lower = all.lowercase()
    if (all.contains("\u21BA") || all.contains("\u27F2") || all.contains("\u21B6") || all.contains("\u21B7") ||
        lower.contains("uturn") || lower.contains("u-turn") || lower.contains("u_turn") || lower.contains("u turn") ||
        lower.contains("разворот") || lower.contains("развернит")
    ) return "uturn"
    if (lower.contains("кругов") || lower.contains("roundabout") || lower.contains("round_about")) return "round"
    if (lower.contains("прибы") || lower.contains("finish") || lower.contains("arrive") || lower.contains("destination")) return "finish"
    if (all.contains("\u21B0") || all.contains("\u2B05") || all.contains("\u2190") || all.contains("\u21D0")) return "left"
    if (all.contains("\u21B1") || all.contains("\u27A1") || all.contains("\u2192") || all.contains("\u21D2")) return "right"
    if (lower.contains("налево") || lower.contains("левый") || lower.contains("левее") ||
        lower.contains("влево") || lower.contains("держитесь левее") ||
        lower.contains("turn left") || lower.contains("keep left") || lower.contains("left") ||
        Regex("""(?<![а-яёa-z])lev(?![а-яёa-z])""").containsMatchIn(lower)
    ) return "left"
    if (lower.contains("направо") || lower.contains("правый") || lower.contains("правее") ||
        lower.contains("вправо") || lower.contains("держитесь правее") ||
        lower.contains("turn right") || lower.contains("keep right") || lower.contains("right") ||
        Regex("""(?<![а-яёa-z])prav(?![а-яёa-z])""").containsMatchIn(lower)
    ) return "right"
    if (lower.contains("прямо") || lower.contains("продолжайте") || lower.contains("straight") ||
        lower.contains("continue") || lower.contains("forward")
    ) return "straight"
    return null
}

private fun hintOf(all: String, dir: String?): String? {
    val lower = all.lowercase()
    val objectHint = when {
        Regex("""(?<![а-яёa-z])(?:ж/?д|жд|железнодорож\w*|переезд\w*|railway|railroad|crossing)(?![а-яёa-z])""").containsMatchIn(lower) -> "Ж/д переезд"
        Regex("""перекр[её]ст\w*|intersection|crossroad""").containsMatchIn(lower) -> "Перекрёсток"
        Regex("""(?<![а-яёa-z])съезд\w*(?![а-яёa-z])|(?<![а-яёa-z])exit(?![а-яёa-z])""").containsMatchIn(lower) -> "Съезд"
        Regex("""(?<![а-яёa-z])мост\w*(?![а-яёa-z])|(?<![а-яёa-z])bridge(?![а-яёa-z])""").containsMatchIn(lower) -> "Мост"
        else -> null
    }
    val moveHint = when (dir) {
        "left" -> "Налево"
        "right" -> "Направо"
        "uturn" -> "Разворот"
        "round" -> "Круговое движение"
        "finish" -> "Прибытие"
        "straight" -> "Прямо"
        else -> null
    }
    val parts = ArrayList<String>()
    if (objectHint != null) parts.add(objectHint)
    if (moveHint != null && moveHint != objectHint) parts.add(moveHint)
    return parts.joinToString(" · ").ifBlank { null }
}

private val STREET_RE = Regex(
    """(?<![а-яёa-z])(?:на|по|вдоль|возле|около|через|onto|on|to)\s+((?:ул\.?|улиц[ауы]?|проспект[а-я]*|пр-?т\.?|переул(?:ок|ка)|пер\.?|шоссе|бульвар[а-я]*|набережн[а-я]*|проезд[а-я]*|площад[а-я]*|тракт[а-я]*|street|st\.?|avenue|ave\.?|road|rd\.?)\s+[^,;•|]{2,60})""",
    RegexOption.IGNORE_CASE
)

private fun normalizeStreet(raw: String): String {
    var v = raw.replace(Regex("""\s+"""), " ").trim()
    v = v.replace(Regex("""[;•|].*$"""), "").trim()
    v = v.trim(',', ';', ':', '-', '.', '·', '|', '(', ')', ' ')
    v = v.replace(Regex("""^улиц[ауы]?(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "ул.")
    v = v.replace(Regex("""^проспект[а-я]*(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "проспект")
    v = v.replace(Regex("""^переул(?:ок|ка)(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "пер.")
    v = v.replace(Regex("""^площад[а-я]*(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "площадь")
    v = v.replace(Regex("""^бульвар[а-я]*(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "бульвар")
    v = v.replace(Regex("""^набережн[а-я]*(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "набережная")
    v = v.replace(Regex("""^проезд[а-я]*(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "проезд")
    v = v.replace(Regex("""^тракт[а-я]*(?![а-яёa-z])""", RegexOption.IGNORE_CASE), "тракт")
    return v.trim(' ', ',', ';', ':', '-', '.', '·', '|', '(', ')')
}

private fun fallbackStreet(raw: String): String? {
    if (raw.isBlank()) return null
    var v = raw.replace(DISTANCE_REGEX, " ")
    v = v.replace(Regex("""\d+(?:[.,]\d+)?\s*(?:мин|min|minutes?|ч|час[а-я]*|hours?)(?![а-яёa-z])""", RegexOption.IGNORE_CASE), " ")
    v = v.replace(Regex("""(?<![а-яёa-z])(?:через|поверните|сверните|держитесь|продолжайте|двигайтесь|следуйте|перестройтесь|приготовьтесь|направляйтесь|поезжайте|налево|направо|прямо|левее|правее|разворот|развернитесь|влево|вправо|поворот|маршрут[а-я]*|навигатор[а-я]*|осталось|прибудете|прибытие|перекр[её]ст[а-я]*|переезд[а-я]*|жд|ж/д|на|по|к|до|и|в|вы|вам|нужно|будете|едьте|минут[а-я]*|км)(?![а-яёa-z])""", RegexOption.IGNORE_CASE), " ")
    v = v.replace(Regex("""[←↑→↰↱↺⚑•|·]+"""), " ")
    v = v.replace(Regex("""(?<![а-яёa-z])[0-9]+(?:[.,][0-9]+)?(?![а-яёa-z])"""), " ")
    v = v.replace(Regex("""\s+"""), " ").trim()
    v = normalizeStreet(v)
    if (v.length !in 3..60) return null
    if (!Regex("""[А-Яа-яЁёA-Za-z]{3}""").containsMatchIn(v)) return null
    val lower = v.lowercase()
    val generic = setOf("навигатор", "маршрут", "пробки", "домой", "дом", "работа", "на работу", "в пути", "карты", "яндекс", "гугл", "2гис", "поехали", "движение", "время", "прибытие", "маршрут построен", "навигация", "поездка", "вы приб")
    if (generic.any { lower == it || (lower.startsWith(it + " ") && lower.length <= it.length + 3) }) return null
    return v
}

private fun extractStreet(all: String, fallbackSources: List<String>): String? {
    for (src in listOf(all) + fallbackSources) {
        val m = STREET_RE.find(src) ?: continue
        var cand = m.groupValues[1]
        cand = cand.replace(Regex("""\s+(?:через|поверните|сверните|держитесь|продолжайте|двигайтесь|следуйте|маршрут[а-я]*)(?![а-яёa-z]).*$""", RegexOption.IGNORE_CASE), "").trim()
        cand = normalizeStreet(cand)
        if (cand.length in 3..60) return cand
    }
    for (src in fallbackSources) {
        val c = fallbackStreet(src)
        if (c != null) return c
    }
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
