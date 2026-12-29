package com.neondrive.player

import com.yandex.mapkit.geometry.Point
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class RouteResult(
    val points: List<Point>,
    val distanceMeters: Double,
    val durationSeconds: Double
)

object RouteProvider {
    fun fetch(from: Point, to: Point): RouteResult? = try {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            "${from.longitude},${from.latitude};${to.longitude},${to.latitude}" +
            "?overview=full&geometries=geojson"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        val body = conn.inputStream.bufferedReader().readText()
        val json = JSONObject(body)
        if (json.optString("code") != "Ok") null else {
            val route = json.getJSONArray("routes").getJSONObject(0)
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = ArrayList<Point>(coords.length())
            for (i in 0 until coords.length()) {
                val p = coords.getJSONArray(i)
                pts.add(Point(p.getDouble(1), p.getDouble(0)))
            }
            RouteResult(pts, route.getDouble("distance"), route.getDouble("duration"))
        }
    } catch (e: Exception) {
        null
    }
}
