package com.neondrive.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.*

data class SpeedCam(val lat: Double, val lon: Double, val type: String, val speed: Int)

object SpeedCams {
    val alert = MutableStateFlow<String?>(null)
    val limit = MutableStateFlow<Int?>(null)
    val distance = MutableStateFlow<Int?>(null)
    val name = MutableStateFlow<String?>(null)
    val downloading = MutableStateFlow(false)
    val status = MutableStateFlow<String?>(null)
    val progress = MutableStateFlow<Int?>(null)
    val count = MutableStateFlow(0)

    private const val URL_PRIMARY =
        "https://raw.githubusercontent.com/meistertechnoid/SpeedCams/main/assets/database/cameras.txt"
    private const val URL_FALLBACK =
        "https://cdn.jsdelivr.net/gh/meistertechnoid/SpeedCams@main/assets/database/cameras.txt"

    @Volatile private var cams: List<SpeedCam> = emptyList()
    private val loading = AtomicBoolean(false)

    fun load(ctx: Context) {
        if (!loading.compareAndSet(false, true)) return
        Thread {
            try {
                loadNow(ctx)
                autoUpdateIfNeeded(ctx)
            } catch (_: Throwable) {
            } finally {
                loading.set(false)
            }
        }.start()
    }

    fun autoUpdateIfNeeded(ctx: Context) {
        val prefs = ctx.getSharedPreferences("speedcams", Context.MODE_PRIVATE)
        val last = prefs.getLong("last_download", 0L)
        val hasFile = File(ctx.filesDir, "speedcams.csv").exists()
        val age = System.currentTimeMillis() - last
        if (hasFile && age < 7L * 24 * 60 * 60 * 1000) return
        // Автообновление только по Wi-Fi, чтобы не тратить мобильный трафик.
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val wifi = runCatching {
            val net = cm?.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(net) ?: return@runCatching false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(false)
        if (!wifi && hasFile) return
        // Если базы нет вообще — пробуем скачать в любой сети.
        download(ctx)
    }

    private fun loadNow(ctx: Context): Int {
        val candidates = listOf(
            File(ctx.filesDir, "speedcams.csv"),
            File(ctx.getExternalFilesDir(null), "speedcams.csv")
        )
        var result: List<SpeedCam> = emptyList()
        for (f in candidates) {
            if (!f.exists() || f.length() == 0L) continue
            val parsed = runCatching { f.bufferedReader().use { parse(it.lineSequence()) } }.getOrDefault(emptyList())
            if (parsed.isNotEmpty()) { result = parsed; break }
        }
        if (result.isEmpty()) {
            result = runCatching {
                ctx.assets.open("speedcams.csv").bufferedReader().use { parse(it.lineSequence()) }
            }.getOrDefault(emptyList())
        }
        val sorted = result.sortedBy { it.lat }
        cams = sorted
        count.value = sorted.size
        return sorted.size
    }

    private fun parse(lines: Sequence<String>): List<SpeedCam> {
        val out = ArrayList<SpeedCam>(1024)
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("IDX", true)) continue
            val semi = line.indexOf(';')
            if (semi > 0) {
                val p = line.split(';', '\t')
                if (p.size < 2) continue
                val la = p[0].trim().toDoubleOrNull() ?: continue
                val lo = p[1].trim().toDoubleOrNull() ?: continue
                if (!valid(la, lo)) continue
                out.add(SpeedCam(la, lo,
                    p.getOrNull(2)?.trim()?.ifBlank { "камера" } ?: "камера",
                    p.getOrNull(3)?.trim()?.toIntOrNull() ?: 0))
                continue
            }
            // OpenSpeedcam: IDX,X,Y,TYPE,SPEED,DIRTYPE,DIRECTION
            val p = line.split(',')
            if (p.size < 5) continue
            p[0].trim().toIntOrNull() ?: continue
            val la = p[1].trim().toDoubleOrNull() ?: continue
            val lo = p[2].trim().toDoubleOrNull() ?: continue
            if (!valid(la, lo)) continue
            val code = p[3].trim().toIntOrNull() ?: continue
            val typeName = cameraType(code) ?: continue
            val speed = p[4].trim().toIntOrNull() ?: 0
            out.add(SpeedCam(la, lo, typeName, speed))
        }
        return out
    }

    private fun valid(lat: Double, lon: Double) =
        lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)

    private fun cameraType(code: Int): String? = when (code) {
        1 -> "Камера"
        2, 3 -> "Красный свет"
        4 -> "Секционная"
        5 -> "Мобильная"
        41, 42, 43 -> "Средняя скорость"
        else -> null
    }

    fun download(ctx: Context) {
        if (!downloading.compareAndSet(false, true)) return
        progress.value = 0
        status.value = "Скачиваю базу камер… 0%"
        Thread {
            var errMsg: String? = null
            var ok = false
            val tmp = File(ctx.filesDir, "speedcams.tmp")
            for (u in listOf(URL_PRIMARY, URL_FALLBACK)) {
                var conn: HttpURLConnection? = null
                try {
                    conn = (URL(u).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 90000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "NeonDrive/14.77")
                    }
                    val code = conn.responseCode
                    if (code !in 200..299) error("HTTP $code")
                    tmp.delete()
                    val total = conn.contentLengthLong
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    conn.inputStream.use { input ->
                        tmp.outputStream().use { out ->
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0L) {
                                    val pct = ((done * 100L) / total).toInt().coerceIn(0, 100)
                                    if (pct != progress.value) {
                                        progress.value = pct
                                        status.value = "Скачиваю базу камер… $pct% (${fmtMb(done)} из ${fmtMb(total)})"
                                    }
                                } else {
                                    status.value = "Скачиваю базу камер… ${fmtMb(done)}"
                                }
                            }
                        }
                    }
                    if (tmp.length() < 100_000L) error("файл слишком маленький")
                    status.value = "Обрабатываю базу камер…"
                    val dest = File(ctx.filesDir, "speedcams.csv")
                    if (dest.exists()) dest.delete()
                    if (!tmp.renameTo(dest)) {
                        tmp.copyTo(dest, overwrite = true)
                        tmp.delete()
                    }
                    val n = loadNow(ctx)
                    if (n <= 0) error("в базе не найдено камер")
                    progress.value = 100
                    status.value = "Готово: загружено $n камер"
                    ctx.getSharedPreferences("speedcams", Context.MODE_PRIVATE)
                        .edit().putLong("last_download", System.currentTimeMillis()).apply()
                    ok = true
                    break
                } catch (e: Throwable) {
                    errMsg = e.message ?: "ошибка сети"
                    tmp.delete()
                } finally {
                    conn?.disconnect()
                }
            }
            if (!ok) {
                progress.value = null
                status.value = "Не удалось скачать: ${errMsg ?: "сеть"}"
            }
            downloading.value = false
        }.start()
    }

    private fun fmtMb(bytes: Long): String = String.format(java.util.Locale.US, "%.1f МБ", bytes / 1048576.0)

    fun onLocation(lat: Double, lon: Double) {
        val list = cams
        if (list.isEmpty()) { clear(); return }
        // cams is sorted by latitude; look only in a ~2 km band around the car.
        val minLat = lat - 0.01
        val maxLat = lat + 0.01
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].lat < minLat) lo = mid + 1 else hi = mid
        }
        var best: SpeedCam? = null
        var bestD = Double.MAX_VALUE
        var i = lo
        while (i < list.size && list[i].lat <= maxLat) {
            val c = list[i]
            if (abs(c.lon - lon) <= 0.03) {
                val d = dist(lat, lon, c.lat, c.lon)
                if (d < bestD) { bestD = d; best = c }
            }
            i++
        }
        val c = best
        if (c != null && bestD < 700.0) {
            val d = bestD.roundToInt()
            val t = if (c.speed > 0) "${c.type} ${c.speed}" else c.type
            alert.value = "$t · $d м"
            limit.value = if (c.speed > 0) c.speed else null
            distance.value = d
            name.value = c.type
        } else {
            clear()
        }
    }

    private fun clear() {
        alert.value = null
        limit.value = null
        distance.value = null
        name.value = null
    }

    private fun dist(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(sqrt(a))
    }
}
