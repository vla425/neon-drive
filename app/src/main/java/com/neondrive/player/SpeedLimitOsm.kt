package com.neondrive.player

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

object SpeedLimitOsm {
    private var started = false
    val limit = MutableStateFlow<Int?>(null)
    val status = MutableStateFlow("osm: start")

    @Volatile private var ways: List<Way> = emptyList()
    @Volatile private var lastFetch = 0L
    private var lastLat = 0.0
    private var lastLon = 0.0

    data class Way(val pts: List<DoubleArray>, val max: Int)

    fun begin(ctx: Context) {
        if (ctx.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            status.value = "no perm"
            return
        }
        if (started) return
        started = true
        try {
            val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            val lis = object : android.location.LocationListener {
                override fun onLocationChanged(loc: android.location.Location) {
                    status.value = "gps " + loc.latitude
                    Thread { onLocation(ctx.applicationContext, loc.latitude, loc.longitude) }.start()
                }
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            }
            var any = false
            for (pvd in listOf(android.location.LocationManager.GPS_PROVIDER,
                               android.location.LocationManager.NETWORK_PROVIDER)) {
                if (runCatching { lm.isProviderEnabled(pvd) }.getOrDefault(false)) {
                    runCatching { lm.requestLocationUpdates(pvd, 1000L, 0f, lis, android.os.Looper.getMainLooper()) }
                    any = true
                }
            }
            val last = runCatching { lm.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER) }
                .getOrNull()
                ?: runCatching { lm.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER) }.getOrNull()
            if (last != null) {
                Thread { onLocation(ctx.applicationContext, last.latitude, last.longitude) }.start()
            }
            val provider = if (any) "live" else "off"
            Log.i("SpeedLimitOsm", "begin provider=" + provider)
        } catch (e: Exception) {
            Log.e("SpeedLimitOsm", "begin failed", e)
        }
    }

    fun onLocation(ctx: Context, lat: Double, lon: Double) {
        status.value = "got " + lat
        if (ways.isNotEmpty()) limit.value = match(lat, lon)
        status.value = "w=" + ways.size + " d=" + lastDist.toInt() + " l=" + limit.value + " " + netInfo
        if (System.currentTimeMillis() - lastFetch < 10 * 60_000L) return
        if (ways.isNotEmpty() && abs(lat - lastLat) < 0.01 && abs(lon - lastLon) < 0.01) return
        lastFetch = System.currentTimeMillis()
        lastLat = lat
        lastLon = lon
        Thread {
            runCatching { refresh(ctx, lat, lon) }.onFailure { netInfo = "err " + it.message }
        }.start()
    }

    @Volatile private var netInfo = ""

    private fun refresh(ctx: Context, lat: Double, lon: Double) {
        val cellLat = floor(lat * 20).toInt()
        val cellLon = floor(lon * 20).toInt()
        val cache = File(ctx.filesDir, "osm_limits_" + cellLat + "_" + cellLon + ".json")
        status.value = "cache? " + cache.exists()
        val cached = if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 30L * 24 * 3600 * 1000) cache.readText() else ""
        val text: String = if (cached.contains("elements")) {
            cached
        } else {
            val q = "[out:json][timeout:10];way(around:60," + lat + "," + lon + ")[\"highway\"];out tags geom;"
            val mirrors = listOf(
                "https://overpass.kumi.systems/api/interpreter",
                "https://overpass.private.coffee/api/interpreter",
                "https://overpass-api.de/api/interpreter"
            )
            var body: String? = null
            for (m in mirrors) {
                body = runCatching {
                    val c = URL(m).openConnection() as HttpURLConnection
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 15000
                    c.readTimeout = 30000
                    c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                    c.setRequestProperty("User-Agent", "NeonDrive/1.0")
                    c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
                    val code = c.responseCode
                    if (code != 200) {
                        val err = c.errorStream?.bufferedReader()?.readText()?.take(160) ?: ""
                        throw RuntimeException("HTTP " + code + " " + err)
                    }
                    c.inputStream.bufferedReader().readText()
                }.onFailure { netInfo = it.javaClass.simpleName + ":" + (it.message ?: "") }.getOrNull()
                if (body != null) netInfo = m.substringAfter("//").substringBefore("/") + "=" + body.length
                if (body != null && body.contains("elements")) break
            }
            val text = body ?: return
            if (text.contains("elements")) runCatching { cache.writeText(text) }
            text
        }
        ways = parse(text)
        limit.value = match(lat, lon)
        status.value = "got " + text.length + "b ways=" + ways.size + " lim=" + limit.value
    }

    private fun parse(json: String): List<Way> {
        val arr = runCatching { JSONObject(json).optJSONArray("elements") }.getOrNull() ?: return emptyList()
        val out = ArrayList<Way>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val m = parseMax(tags.optString("maxspeed")) ?: highwayDefault(tags.optString("highway")) ?: continue
            val g = e.optJSONArray("geometry") ?: continue
            val pts = ArrayList<DoubleArray>()
            for (j in 0 until g.length()) {
                val p = g.optJSONObject(j) ?: continue
                pts.add(doubleArrayOf(p.optDouble("lat"), p.optDouble("lon")))
            }
            if (pts.size >= 2) out.add(Way(pts, m))
        }
        return out
    }

    private fun highwayDefault(h: String): Int? = when (h) {
        "motorway" -> 110
        "trunk" -> 90
        "primary" -> 60
        "secondary" -> 60
        "tertiary" -> 60
        "unclassified" -> 60
        "residential" -> 20
        "living_street" -> 20
        "service" -> 20
        else -> null
    }

    private fun parseMax(s: String): Int? {
        if (s.isBlank()) return null
        val low = s.lowercase()
        if (low.contains("urban")) return 60
        if (low.contains("rural")) return 90
        if (low.contains("motorway")) return 110
        if (low.contains("living")) return 20
        val n = Regex("\\d+").find(s)?.value?.toIntOrNull() ?: return null
        return if (n in 10..150) n else null
    }

    private var lastDist = -1.0

    private fun match(lat: Double, lon: Double): Int? {
        var best = Double.MAX_VALUE
        var v: Int? = null
        lastDist = -1.0
        for (w in ways) {
            for (i in 0 until w.pts.size - 1) {
                val d = segDist(lat, lon, w.pts[i], w.pts[i + 1])
                if (d < best) {
                    best = d
                    v = w.max
                }
            }
        }
        lastDist = best
        return if (best <= 150.0) v else null
    }

    private fun segDist(la: Double, lo: Double, a: DoubleArray, b: DoubleArray): Double {
        val k = 111320.0
        val cs = cos(Math.toRadians(la))
        val x = lo * k * cs
        val y = la * k
        val ax = a[1] * k * cs
        val ay = a[0] * k
        val bx = b[1] * k * cs
        val by = b[0] * k
        val dx = bx - ax
        val dy = by - ay
        val l2 = dx * dx + dy * dy
        val t = if (l2 == 0.0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0.0, 1.0)
        return hypot(x - (ax + t * dx), y - (ay + t * dy))
    }
}
