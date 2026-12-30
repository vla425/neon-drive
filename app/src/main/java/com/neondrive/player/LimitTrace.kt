package com.neondrive.player

/**
 * Кольцевой буфер последних решений о показываемом ограничении скорости.
 * Нужен для диагностики «вечных 60»: откуда именно пришло значение
 * (камера / навигатор / OSM-тег / дефолт по классу дороги).
 */
object LimitTrace {
    data class Entry(
        val time: Long,
        val lat: Double?,
        val lon: Double?,
        val speed: Int?,
        val source: String,
        val value: Int?,
        val detail: String
    )

    private const val MAX = 100
    private val entries = ArrayDeque<Entry>(MAX)

    @Synchronized
    fun add(lat: Double?, lon: Double?, speed: Int?, source: String, value: Int?, detail: String) {
        if (entries.size >= MAX) entries.removeFirst()
        entries.addLast(Entry(System.currentTimeMillis(), lat, lon, speed, source, value, detail))
    }

    @Synchronized
    fun report(): String {
        val sb = StringBuilder()
        val fmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        for (e in entries) {
            val coord = if (e.lat != null && e.lon != null)
                String.format(java.util.Locale.US, " %.5f,%.5f", e.lat, e.lon) else ""
            sb.append(fmt.format(java.util.Date(e.time)))
                .append(coord)
                .append(" spd=").append(e.speed ?: "-")
                .append(" [").append(e.source).append("] ")
                .append(e.value ?: "-")
                .append("  ").append(e.detail)
                .append('\n')
        }
        return sb.toString()
    }
}
