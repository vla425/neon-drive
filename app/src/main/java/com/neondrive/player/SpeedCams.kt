package com.neondrive.player

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import kotlin.math.*

data class SpeedCam(val lat: Double, val lon: Double, val type: String, val speed: Int)

object SpeedCams {
    val alert = MutableStateFlow<String?>(null)
    val limit = MutableStateFlow<Int?>(null)
    val distance = MutableStateFlow<Int?>(null)
    val name = MutableStateFlow<String?>(null)
    private var cams: List<SpeedCam> = emptyList()

    fun load(ctx: Context) {
        val candidates = listOf(
            File(ctx.filesDir, "speedcams.csv"),
            File(ctx.getExternalFilesDir(null), "speedcams.csv")
        )
        val lines: List<String> = candidates.firstOrNull { it.exists() }?.readLines()
            ?: runCatching { ctx.assets.open("speedcams.csv").bufferedReader().readLines() }.getOrDefault(emptyList())
        if (lines.isEmpty()) return
        cams = lines.mapNotNull { line ->
            val p = line.split(';', ',', '\t')
            if (p.size < 2) return@mapNotNull null
            val la = p[0].trim().toDoubleOrNull() ?: return@mapNotNull null
            val lo = p[1].trim().toDoubleOrNull() ?: return@mapNotNull null
            SpeedCam(la, lo, p.getOrNull(2)?.trim()?.ifBlank { "камера" } ?: "камера",
                p.getOrNull(3)?.trim()?.toIntOrNull() ?: 0)
        }
    }

    fun onLocation(lat: Double, lon: Double) {
        if (cams.isEmpty()) { clear(); return }
        var best: SpeedCam? = null
        var bestD = Double.MAX_VALUE
        for (c in cams) {
            val d = dist(lat, lon, c.lat, c.lon)
            if (d < bestD) { bestD = d; best = c }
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
