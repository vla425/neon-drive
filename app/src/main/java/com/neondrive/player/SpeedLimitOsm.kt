package com.neondrive.player

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

object SpeedLimitOsm {
    private const val TILE_DEG = 0.005
    private const val FETCH_RADIUS_M = 500
    private const val CACHE_TTL_MS = 30L * 24 * 3600 * 1000
    private const val MATCH_RADIUS_M = 110.0

    val limit = MutableStateFlow<Int?>(null)
    val status = MutableStateFlow("osm: start")

    private data class Way(
        val pts: List<DoubleArray>,
        val highway: String,
        val max: Int?,
        val maxForward: Int?,
        val maxBackward: Int?
    )

    private data class TileData(
        val ways: List<Way>,
        val places: List<DoubleArray>,
        val residential: List<DoubleArray>
    )

    private val worker = Executors.newSingleThreadExecutor()
    private val fetcher = Executors.newSingleThreadExecutor()

    @Volatile private var started = false
    @Volatile private var ways: List<Way> = emptyList()
    @Volatile private var tilePlaces: List<DoubleArray> = emptyList()
    @Volatile private var tileResidential: List<DoubleArray> = emptyList()
    @Volatile private var loadedTile = ""
    @Volatile private var desiredTile = ""
    @Volatile private var fetchingTile = ""
    @Volatile private var failedTile = ""
    @Volatile private var failedAt = 0L
    @Volatile private var lastBearing: Float? = null
    @Volatile private var latestLat = Double.NaN
    @Volatile private var latestLon = Double.NaN
    @Volatile private var lastLat = Double.NaN
    @Volatile private var lastLon = Double.NaN
    @Volatile private var lastCallAt = 0L
    @Volatile private var prevFixLat = Double.NaN
    @Volatile private var prevFixLon = Double.NaN
    @Volatile private var prevFixAt = 0L

    fun begin(ctx: Context) {
        val app = ctx.applicationContext
        val fine = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            status.value = "no perm"
            return
        }
        if (started) return
        started = true
        try {
            val lm = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val lis = object : LocationListener {
                override fun onLocationChanged(loc: Location) {
                    onLocation(
                        app, loc.latitude, loc.longitude,
                        if (loc.hasBearing() && loc.hasSpeed() && loc.speed > 0.8f) loc.bearing else null
                    )
                }
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            for (pvd in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (runCatching { lm.isProviderEnabled(pvd) }.getOrDefault(false)) {
                    runCatching { lm.requestLocationUpdates(pvd, 500L, 0f, lis, Looper.getMainLooper()) }
                }
            }
            val last = runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
                ?: runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
            if (last != null) {
                onLocation(
                    app, last.latitude, last.longitude,
                    if (last.hasBearing() && last.hasSpeed() && last.speed > 0.8f) last.bearing else null
                )
            }
            status.value = "live"
        } catch (e: Exception) {
            Log.e("SpeedLimitOsm", "begin failed", e)
            status.value = "begin err " + e.message
        }
    }

    fun onLocation(ctx: Context, lat: Double, lon: Double, bearing: Float? = null) {
        val now = System.currentTimeMillis()
        synchronized(this) {
            if (lat == lastLat && lon == lastLon && now - lastCallAt < 200L) return
            lastLat = lat
            lastLon = lon
            lastCallAt = now
        }
        // Многие GPS-чипы не отдают курс: вычисляем его по двум последовательным точкам.
        val dt = (now - prevFixAt) / 1000.0
        val prevLat = prevFixLat
        val prevLon = prevFixLon
        prevFixLat = lat
        prevFixLon = lon
        prevFixAt = now
        val derived = if (bearing != null && !bearing.isNaN()) {
            bearing
        } else if (dt in 0.25..10.0 && prevLat.isFinite() && prevLon.isFinite()) {
            val dy = (lat - prevLat) * 111320.0
            val dx = (lon - prevLon) * 111320.0 * cos(Math.toRadians(lat))
            if (hypot(dx, dy) > 3.0) {
                val deg = Math.toDegrees(atan2(dx, dy)).toFloat()
                if (deg < 0f) deg + 360f else deg
            } else null
        } else null
        if (derived != null) lastBearing = derived
        latestLat = lat
        latestLon = lon
        val tile = tileKey(lat, lon)
        desiredTile = tile
        val app = ctx.applicationContext
        worker.execute {
            runCatching {
                val key = desiredTile
                if (key != loadedTile) {
                    if (!loadTile(app, key)) {
                        scheduleFetch(app, key)
                    }
                }
                val m = match(latestLat, latestLon, lastBearing)
                if (m != null) {
                    limit.value = m
                    status.value = "tile " + loadedTile + " ways=" + ways.size + " lim=" + m
                } else {
                    limit.value = null
                    status.value = "tile " + loadedTile + " ways=" + ways.size + " nomatch"
                }
            }.onFailure { status.value = "err " + it.message }
        }
    }

    private fun tileKey(lat: Double, lon: Double): String {
        val a = floor(lat / TILE_DEG).toInt()
        val b = floor(lon / TILE_DEG).toInt()
        return a.toString() + "_" + b.toString()
    }

    private fun tileCenter(key: String): Pair<Double, Double> {
        val p = key.split("_")
        val a = p[0].toInt()
        val b = p[1].toInt()
        return Pair((a + 0.5) * TILE_DEG, (b + 0.5) * TILE_DEG)
    }

    private fun tileFile(ctx: Context, key: String): File {
        // v3: в кэше v2 не было данных о населённых пунктах, из-за чего за городом тоже показывало 60.
        val dir = File(ctx.filesDir, "osm_limits_v3")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, key + ".json")
    }

    private fun loadTile(ctx: Context, key: String): Boolean {
        val f = tileFile(ctx, key)
        if (!f.exists()) return false
        if (System.currentTimeMillis() - f.lastModified() > CACHE_TTL_MS) return false
        val text = runCatching { f.readText() }.getOrNull() ?: return false
        if (!text.contains("\"elements\"")) return false
        val parsed = parse(text)
        if (parsed.ways.isEmpty()) return false
        ways = parsed.ways
        tilePlaces = parsed.places
        tileResidential = parsed.residential
        loadedTile = key
        return true
    }

    private fun scheduleFetch(ctx: Context, key: String) {
        synchronized(this) {
            if (fetchingTile == key) return
            val now = System.currentTimeMillis()
            if (failedTile == key && now - failedAt < 8_000L) return
            fetchingTile = key
        }
        val c = tileCenter(key)
        fetcher.execute {
            runCatching {
                val text = downloadTile(c.first, c.second)
                if (text != null) {
                    runCatching { tileFile(ctx, key).writeText(text) }
                    val parsed = parse(text)
                    if (parsed.ways.isNotEmpty()) {
                        synchronized(this@SpeedLimitOsm) {
                            if (desiredTile == key) {
                                ways = parsed.ways
                                tilePlaces = parsed.places
                                tileResidential = parsed.residential
                                loadedTile = key
                            }
                        }
                        failedTile = ""
                    } else {
                        failedTile = key
                        failedAt = System.currentTimeMillis()
                    }
                } else {
                    failedTile = key
                    failedAt = System.currentTimeMillis()
                }
            }.onFailure {
                failedTile = key
                failedAt = System.currentTimeMillis()
                status.value = "fetch err " + it.message
            }
            synchronized(this@SpeedLimitOsm) {
                if (fetchingTile == key) fetchingTile = ""
            }
        }
    }

    private fun downloadTile(lat: Double, lon: Double): String? {
        val roads = "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|road|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"
        val q = "[out:json][timeout:20];(" +
            "way(around:" + FETCH_RADIUS_M + "," + lat + "," + lon + ")[\"highway\"~\"" + roads + "\"];" +
            "way(around:" + FETCH_RADIUS_M + "," + lat + "," + lon + ")[\"landuse\"=\"residential\"];" +
            "node(around:1200," + lat + "," + lon + ")[\"place\"~\"^(city|town|village|suburb|hamlet)$\"];" +
            ");out tags geom;"
        val mirrors = listOf(
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass-api.de/api/interpreter",
            "https://overpass.nchc.org.tw/api/interpreter",
            "https://overpass.osm.ch/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
        )
        var lastErr = ""
        for (m in mirrors) {
            val body = runCatching {
                val c = URL(m).openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 25000
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.setRequestProperty("User-Agent", "NeonDrive/1.0 (github.com/vla425/neon-drive)")
                c.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
                val code = c.responseCode
                if (code != 200) {
                    val err = c.errorStream?.bufferedReader()?.readText()?.take(100) ?: ""
                    throw RuntimeException("HTTP " + code + " " + err)
                }
                c.inputStream.bufferedReader().use { it.readText() }
            }.onFailure { lastErr = it.javaClass.simpleName + ":" + (it.message ?: "") }.getOrNull()
            if (body != null && body.contains("\"elements\"")) {
                status.value = "fetched " + m.substringAfter("//").substringBefore("/") + " " + body.length
                return body
            }
        }
        status.value = "fetch failed " + lastErr
        return null
    }

    private fun parse(json: String): TileData {
        val arr = runCatching { JSONObject(json).optJSONArray("elements") }.getOrNull()
            ?: return TileData(emptyList(), emptyList(), emptyList())
        val rawWays = ArrayList<JSONObject>()
        val foundPlaces = ArrayList<DoubleArray>()
        val foundResidential = ArrayList<DoubleArray>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val tags = e.optJSONObject("tags") ?: continue
            val place = tags.optString("place")
            if (place.isNotEmpty()) {
                val plat = e.optDouble("lat", Double.NaN)
                val plon = e.optDouble("lon", Double.NaN)
                if (plat.isFinite() && plon.isFinite()) {
                    val radius = when (place) {
                        "city" -> 6000.0
                        "town" -> 3000.0
                        "village", "suburb" -> 1200.0
                        "hamlet" -> 600.0
                        else -> 800.0
                    }
                    foundPlaces.add(doubleArrayOf(plat, plon, radius))
                }
            }
            val landuse = tags.optString("landuse")
            val g = e.optJSONArray("geometry")
            if (g != null) {
                val pts = ArrayList<DoubleArray>()
                for (j in 0 until g.length()) {
                    val p = g.optJSONObject(j) ?: continue
                    val plat = p.optDouble("lat", Double.NaN)
                    val plon = p.optDouble("lon", Double.NaN)
                    if (plat.isFinite() && plon.isFinite()) pts.add(doubleArrayOf(plat, plon))
                }
                if (landuse == "residential" || place == "suburb") {
                    foundResidential.addAll(pts)
                }
                if (tags.optString("highway").isNotEmpty() && pts.size >= 2) {
                    rawWays.add(e)
                }
            }
        }
        val out = ArrayList<Way>()
        for (e in rawWays) {
            val tags = e.optJSONObject("tags") ?: continue
            val highway = tags.optString("highway")
            val explicitBase = parseMax(tags.optString("maxspeed"))
                ?: parseMax(tags.optString("source:maxspeed"))
                ?: parseMax(tags.optString("maxspeed:type"))
            val fwd = parseMax(tags.optString("maxspeed:forward"))
            val bwd = parseMax(tags.optString("maxspeed:backward"))
            val g = e.optJSONArray("geometry") ?: continue
            val pts = ArrayList<DoubleArray>()
            for (j in 0 until g.length()) {
                val p = g.optJSONObject(j) ?: continue
                pts.add(doubleArrayOf(p.optDouble("lat"), p.optDouble("lon")))
            }
            if (pts.size >= 2) {
                out.add(Way(pts, highway, explicitBase, fwd, bwd))
            }
        }
        return TileData(out, foundPlaces, foundResidential)
    }

    private fun isUrban(
        lat: Double, lon: Double, cs: Double,
        places: List<DoubleArray>, residential: List<DoubleArray>
    ): Boolean {
        for (p in places) {
            val dx = (p[1] - lon) * 111320.0 * cs
            val dy = (p[0] - lat) * 111320.0
            if (hypot(dx, dy) <= p[2]) return true
        }
        for (p in residential) {
            val dx = (p[1] - lon) * 111320.0 * cs
            val dy = (p[0] - lat) * 111320.0
            if (hypot(dx, dy) <= 250.0) return true
        }
        return false
    }

    private fun parseMax(s: String): Int? {
        if (s.isBlank()) return null
        val low = s.lowercase()
        if (low.contains("none")) return null
        if (low.contains("urban")) return 60
        if (low.contains("rural")) return 90
        if (low.contains("motorway")) return 110
        if (low.contains("living")) return 20
        val n = Regex("\\d+").find(s)?.value?.toIntOrNull() ?: return null
        return if (n in 10..150) n else null
    }

    // В России за пределами населённых пунктов на primary/secondary/tertiary действует 90,
    // а 60 — только в городе/посёлке. Раньше все эти дороги получали 60 по умолчанию.
    private fun highwayDefault(h: String, urban: Boolean): Int? = when (h) {
        "motorway" -> 110
        "motorway_link" -> 90
        "trunk", "trunk_link" -> if (urban) 60 else 90
        "primary", "primary_link", "secondary", "secondary_link",
        "tertiary", "tertiary_link" -> if (urban) 60 else 90
        "unclassified", "residential", "road", "service" -> 60
        "living_street" -> 20
        else -> null
    }

    private fun match(lat: Double, lon: Double, bearing: Float?): Int? {
        if (ways.isEmpty()) return null
        // Город/загородье определяем по текущей позиции, а не по центру тайла:
        // при въезде/выезде из населённого пункта лимит меняется сразу.
        val urban = isUrban(lat, lon, cos(Math.toRadians(lat)), tilePlaces, tileResidential)
        if (bearing != null) {
            val aligned = findMatch(lat, lon, bearing, urban)
            if (aligned != null) return aligned
        }
        return findMatch(lat, lon, null, urban)
    }

    private fun findMatch(lat: Double, lon: Double, bearing: Float?, urban: Boolean): Int? {
        val k = 111320.0
        val cs = cos(Math.toRadians(lat))
        val x = lon * k * cs
        val y = lat * k
        var bestScore = Double.MAX_VALUE
        var bestLimit: Int? = null
        for (w in ways) {
            for (i in 0 until w.pts.size - 1) {
                val a = w.pts[i]
                val b = w.pts[i + 1]
                val ax = a[1] * k * cs
                val ay = a[0] * k
                val bx = b[1] * k * cs
                val by = b[0] * k
                val dx = bx - ax
                val dy = by - ay
                val l2 = dx * dx + dy * dy
                val t = if (l2 == 0.0) 0.0 else (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0.0, 1.0)
                val d = hypot(x - (ax + t * dx), y - (ay + t * dy))
                if (d > MATCH_RADIUS_M) continue
                var align = 0.0
                var forward = true
                if (bearing != null && l2 > 1.0) {
                    val hr = Math.toRadians(bearing.toDouble())
                    val hx = sin(hr)
                    val hy = cos(hr)
                    val len = sqrt(l2)
                    val dot = (dx / len) * hx + (dy / len) * hy
                    forward = dot >= 0.0
                    val angle = Math.toDegrees(acos(abs(dot).coerceIn(0.0, 1.0)))
                    if (angle > 75.0) continue
                    align = angle
                }
                val base = w.max ?: highwayDefault(w.highway, urban)
                val lim = when {
                    forward && w.maxForward != null -> w.maxForward
                    !forward && w.maxBackward != null -> w.maxBackward
                    base != null -> base
                    else -> w.maxForward ?: w.maxBackward
                } ?: continue
                // Явно указанный maxspeed на OSM важнее предположения по типу дороги,
                // чтобы соседняя мелкая дорога с дефолтными 60 не перебивала нашу.
                val explicit = w.max != null || w.maxForward != null || w.maxBackward != null
                val score = d * 1.2 + align * 0.35 + (if (explicit) 0.0 else 45.0)
                if (score < bestScore) {
                    bestScore = score
                    bestLimit = lim
                }
            }
        }
        return bestLimit
    }
}
