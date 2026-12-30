package com.neondrive.player.player

data class RadioStation(
    val freq: String,
    val name: String,
    val logoUrl: String,
    val short: String,
    val color1: Long,
    val color2: Long
)

object RadioStations {
    val list = listOf(
        RadioStation(
            "87.50", "Европа Плюс",
            "https://www.google.com/s2/favicons?domain=europaplus.ru&sz=128",
            "ЕП", 0xFF3B6BFF, 0xFF7B3BFF
        ),
        RadioStation(
            "88.30", "Ретро FM",
            "https://www.google.com/s2/favicons?domain=retrofm.ru&sz=128",
            "РФ", 0xFFB01B4A, 0xFFFF5C7A
        ),
        RadioStation(
            "100.90", "DFM",
            "https://dfm.ru/apple-icon.png",
            "DFM", 0xFF00B8D4, 0xFF0050FF
        ),
        RadioStation(
            "103.70", "Русское Радио",
            "https://rusradio.ru/apple-icon.png",
            "РР", 0xFFCC1F2F, 0xFFFF6A3D
        ),
        RadioStation(
            "105.70", "Авторадио",
            "https://www.avtoradio.ru/design/images/icons/touch-icon-iphone-retina.png",
            "АР", 0xFF1F7A4D, 0xFF39C77A
        ),
        RadioStation(
            "107.40", "Наше Радио",
            "https://www.nashe.ru/favicons/apple-touch-icon.png",
            "НР", 0xFF8A1FFF, 0xFFE03BFF
        )
    )
}
