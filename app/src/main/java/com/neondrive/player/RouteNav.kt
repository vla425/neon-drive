package com.neondrive.player

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.*

data class RouteStep(
    val lat: Double,
    val lon: Double,
    val text: String,
    val distanceM: Int
)

data class SearchResult(val lat: Double, val lon: Double, val title: String)

object RouteNav {
    val points = MutableStateFlow<List<Pair<Double, Double>>>(emptyList())
    val steps = MutableStateFlow<List<RouteStep>>(emptyList())
    val nextStep = MutableStateFlow<RouteStep?>(null)
    val remainingM = MutableStateFlow<Int?>(null)
    val status = MutableStateFlow<String?>(null)
    val destination = MutableStateFlow<Pair<Double, Double>?>(null)
    val active = MutableStateFlow(false)
    val searchResults = MutableStateFlow<List<SearchResult>>(emptyList())

    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var lastSpoken: String? = null
    @Volatile private var lastSpeakAt: Long = 0L
    @Volatile private var lastStepIdx: Int = -1
    @Volatile private var announcedFar: Boolean = false
    @Volatile private var announcedNear: Boolean = false

    fun initTts(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale.forLanguageTag("ru-RU")
            }
        }
    }

    fun searchAddress(ctx: Context, query: String, fromLat: Double, fromLon: Double) {
        val q = query.trim()
        if (q.isBlank()) return
        status.value = "Ищу адрес…"
        Thread {
            try {
                val dLat = 0.45 // ~50km
                val dLon = 0.45 / kotlin.math.cos(Math.toRadians(fromLat)).coerceAtLeast(0.2)
                val viewbox = "${fromLon - dLon},${fromLat + dLat},${fromLon + dLon},${fromLat - dLat}"
                val url = "https://nominatim.openstreetmap.org/search?format=json&limit=6&addressdetails=0" +
                    "&accept-language=ru&viewbox=" + URLEncoder.encode(viewbox, "UTF-8") +
                    "&q=" + URLEncoder.encode(q, "UTF-8")
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "NeonDrive/15.08")
                    setRequestProperty("Accept-Language", "ru")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val arr = org.json.JSONArray(body)
                if (arr.length() == 0) {
                    searchResults.value = emptyList()
                    status.value = "Адрес не найден"
                    return@Thread
                }
                val list = ArrayList<SearchResult>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val la = o.getDouble("lat")
                    val lo = o.getDouble("lon")
                    val name = o.optString("display_name").ifBlank { "Точка ${i + 1}" }
                    list.add(SearchResult(la, lo, name))
                }
                // Сортируем по расстоянию от текущей позиции.
                val sorted = list.sortedBy { distM(fromLat, fromLon, it.lat, it.lon) }
                searchResults.value = sorted
                status.value = "Выберите адрес"
            } catch (e: Throwable) {
                searchResults.value = emptyList()
                status.value = "Ошибка поиска: ${e.message ?: "сеть"}"
            }
        }.start()
    }

    fun chooseSearchResult(ctx: Context, result: SearchResult, fromLat: Double, fromLon: Double) {
        searchResults.value = emptyList()
        setDestination(ctx, result.lat, result.lon, fromLat, fromLon)
    }

    fun clear() {
        points.value = emptyList()
        steps.value = emptyList()
        nextStep.value = null
        remainingM.value = null
        destination.value = null
        active.value = false
        searchResults.value = emptyList()
        status.value = "Маршрут очищен"
        lastSpoken = null
        lastStepIdx = -1
        announcedFar = false
        announcedNear = false
    }

    fun setDestination(ctx: Context, destLat: Double, destLon: Double, fromLat: Double, fromLon: Double) {
        destination.value = destLat to destLon
        active.value = true
        status.value = "Строю маршрут…"
        lastStepIdx = -1
        announcedFar = false
        announcedNear = false
        lastSpoken = null
        Thread {
            try {
                val urls = listOf(
                    "https://router.project-osrm.org/route/v1/driving/",
                    "https://routing.openstreetmap.de/routed-car/route/v1/driving/"
                )
                var body: String? = null
                var lastErr: String? = null
                for (base in urls) {
                    try {
                        val url = base +
                            "$fromLon,$fromLat;$destLon,$destLat?overview=full&geometries=geojson&steps=true"
                        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 12000
                            readTimeout = 15000
                            setRequestProperty("User-Agent", "NeonDrive/15.05")
                        }
                        val code = conn.responseCode
                        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                        conn.disconnect()
                        if (code in 200..299 && text.contains("\"code\"")) { body = text; break }
                        lastErr = "HTTP $code"
                    } catch (e: Throwable) {
                        lastErr = e.message ?: "сеть"
                    }
                }
                if (body == null) throw RuntimeException(lastErr ?: "роутер недоступен")
                val root = JSONObject(body)
                if (root.optString("code") != "Ok") {
                    status.value = "Нет маршрута: ${root.optString("code")}"
                    return@Thread
                }
                val route = root.getJSONArray("routes").getJSONObject(0)
                val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
                val pts = ArrayList<Pair<Double, Double>>(coords.length())
                for (i in 0 until coords.length()) {
                    val c = coords.getJSONArray(i)
                    pts.add(c.getDouble(1) to c.getDouble(0))
                }
                val stepList = ArrayList<RouteStep>()
                val legs = route.getJSONArray("legs")
                for (l in 0 until legs.length()) {
                    val st = legs.getJSONObject(l).getJSONArray("steps")
                    for (i in 0 until st.length()) {
                        val s = st.getJSONObject(i)
                        val man = s.getJSONObject("maneuver")
                        val loc = man.getJSONArray("location")
                        val type = man.optString("type")
                        val mod = man.optString("modifier")
                        val name = s.optString("name").takeIf { it.isNotBlank() && it != "null" }
                        val dist = s.optDouble("distance", 0.0).roundToInt()
                        val text = buildInstruction(type, mod, name)
                        stepList.add(RouteStep(loc.getDouble(1), loc.getDouble(0), text, dist))
                    }
                }
                saveRoute(ctx, pts, stepList, destLat, destLon)
                points.value = pts
                steps.value = stepList
                remainingM.value = route.optDouble("distance", 0.0).roundToInt()
                status.value = "Маршрут готов (${fmtDist(route.optDouble("distance", 0.0).roundToInt())})"
                speak(ctx, "Маршрут построен")
            } catch (e: Throwable) {
                // try cached
                val cached = loadRoute(ctx)
                if (cached != null) {
                    points.value = cached.first
                    steps.value = cached.second
                    destination.value = destLat to destLon
                    status.value = "Офлайн-маршрут (кэш)"
                } else {
                    status.value = "Ошибка маршрута: ${e.message ?: "сеть"}"
                }
            }
        }.start()
    }

    fun onLocation(ctx: Context, lat: Double, lon: Double) {
        val st = steps.value
        if (st.isEmpty()) return
        var bestIdx = 0
        var bestD = Double.MAX_VALUE
        for (i in st.indices) {
            val d = distM(lat, lon, st[i].lat, st[i].lon)
            if (d < bestD) { bestD = d; bestIdx = i }
        }
        // pick next step ahead
        val idx = if (bestD < 40.0 && bestIdx + 1 < st.size) bestIdx + 1 else bestIdx
        val ns = st[idx]
        if (idx != lastStepIdx) {
            lastStepIdx = idx
            announcedFar = false
            announcedNear = false
        }
        nextStep.value = ns
        val remain = distM(lat, lon, ns.lat, ns.lon).roundToInt()
        remainingM.value = remain
        when {
            remain in 250..400 && !announcedFar -> {
                announcedFar = true
                speak(ctx, "Через ${roundRemain(remain)} ${ns.text}")
            }
            remain in 60..150 && !announcedNear -> {
                announcedNear = true
                speak(ctx, "Через ${roundRemain(remain)} ${ns.text}")
            }
            remain <= 30 && announcedNear -> {
                // финальное напоминание один раз
                if (lastSpoken != ns.text) speak(ctx, ns.text)
            }
        }
    }

    private fun roundRemain(m: Int): String = when {
        m >= 1000 -> String.format(java.util.Locale.US, "%.1f километра", m / 1000.0)
        m >= 100 -> "${((m + 25) / 50) * 50} метров"
        else -> "$m метров"
    }

    private fun buildInstruction(type: String, modifier: String, name: String?): String {
        val mod = when (modifier) {
            "left" -> "налево"
            "right" -> "направо"
            "slight left" -> "плавно налево"
            "slight right" -> "плавно направо"
            "sharp left" -> "резко налево"
            "sharp right" -> "резко направо"
            "uturn" -> "разворот"
            "straight" -> "прямо"
            else -> ""
        }
        val base = when (type) {
            "depart" -> "Начните движение"
            "arrive" -> "Вы прибыли"
            "turn" -> if (mod.isNotBlank()) "Поворот $mod" else "Поворот"
            "merge" -> "Выезд"
            "roundabout", "rotary" -> "Кольцо $mod".trim()
            "end of road" -> if (mod.isNotBlank()) "В конце дороги $mod" else "В конце дороги"
            "fork" -> if (mod.isNotBlank()) "На развилке $mod" else "Развилка"
            else -> if (mod.isNotBlank()) mod.replaceFirstChar { it.uppercase() } else "Продолжайте движение"
        }
        return if (name != null) "$base на $name" else base
    }

    private fun speak(ctx: Context, text: String) {
        val now = System.currentTimeMillis()
        if (text == lastSpoken && now - lastSpeakAt < 15000) return
        if (now - lastSpeakAt < 4000) return
        lastSpoken = text
        lastSpeakAt = now
        initTts(ctx)
        Handler(Looper.getMainLooper()).post {
            runCatching { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "route") }
        }
    }

    private fun saveRoute(ctx: Context, pts: List<Pair<Double, Double>>, steps: List<RouteStep>, dLat: Double, dLon: Double) {
        runCatching {
            val root = JSONObject()
            root.put("destLat", dLat); root.put("destLon", dLon)
            val arr = org.json.JSONArray()
            pts.forEach { p -> arr.put(org.json.JSONArray().put(p.first).put(p.second)) }
            root.put("pts", arr)
            val sa = org.json.JSONArray()
            steps.forEach { s -> sa.put(JSONObject().put("lat", s.lat).put("lon", s.lon).put("t", s.text).put("d", s.distanceM)) }
            root.put("steps", sa)
            ctx.openFileOutput("route_cache.json", Context.MODE_PRIVATE).use { it.write(root.toString().toByteArray()) }
        }
    }

    private fun loadRoute(ctx: Context): Pair<List<Pair<Double, Double>>, List<RouteStep>>? = runCatching {
        val txt = ctx.openFileInput("route_cache.json").bufferedReader().use { it.readText() }
        val root = JSONObject(txt)
        val arr = root.getJSONArray("pts")
        val pts = ArrayList<Pair<Double, Double>>(arr.length())
        for (i in 0 until arr.length()) { val p = arr.getJSONArray(i); pts.add(p.getDouble(0) to p.getDouble(1)) }
        val sa = root.getJSONArray("steps")
        val steps = ArrayList<RouteStep>(sa.length())
        for (i in 0 until sa.length()) { val s = sa.getJSONObject(i); steps.add(RouteStep(s.getDouble("lat"), s.getDouble("lon"), s.optString("t"), s.optInt("d"))) }
        pts to steps
    }.getOrNull()

    private fun distM(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(bLat - aLat)
        val dLon = Math.toRadians(bLon - aLon)
        val x = sin(dLat / 2).pow(2.0) + cos(Math.toRadians(aLat)) * cos(Math.toRadians(bLat)) * sin(dLon / 2).pow(2.0)
        return 2 * r * asin(min(1.0, sqrt(x)))
    }

    private fun fmtDist(m: Int): String = if (m >= 1000) String.format(Locale.US, "%.1f км", m / 1000.0) else "$m м"
}
