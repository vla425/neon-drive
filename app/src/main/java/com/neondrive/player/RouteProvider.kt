package com.neondrive.player

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LatLng(val lat: Double, val lng: Double)

data class Route(
    val points: List<LatLng>,
    val distanceMeters: Double,
    val durationSeconds: Double
)

object RouteProvider {
    fun fetch(from: LatLng, to: LatLng): Route? {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            "${from.lng},${from.lat};${to.lng},${to.lat}?overview=full&geometries=geojson"
        return runCatching {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val route = json.getJSONArray("routes").getJSONObject(0)
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = ArrayList<LatLng>(coords.length())
            for (i in 0 until coords.length()) {
                val c = coords.getJSONArray(i)
                pts.add(LatLng(c.getDouble(1), c.getDouble(0)))
            }
            Route(
                points = pts,
                distanceMeters = route.getDouble("distance"),
                durationSeconds = route.getDouble("duration")
            )
        }.getOrNull()
    }
}
