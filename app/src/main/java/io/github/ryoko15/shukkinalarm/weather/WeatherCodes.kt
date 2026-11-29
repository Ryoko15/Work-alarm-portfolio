package io.github.ryoko15.shukkinalarm.weather

/** WMO weather interpretation codes, as returned by Open-Meteo. */
object WeatherCodes {

    fun describe(code: Int): String = when (code) {
        0 -> "快晴"
        1 -> "晴れ"
        2 -> "晴れ時々曇り"
        3 -> "曇り"
        45, 48 -> "濃霧"
        51, 53, 55 -> "霧雨"
        56, 57 -> "着氷性の霧雨"
        61 -> "小雨"
        63 -> "雨"
        65 -> "強い雨"
        66, 67 -> "着氷性の雨"
        71 -> "小雪"
        73 -> "雪"
        75 -> "大雪"
        77 -> "霧雪"
        80, 81 -> "にわか雨"
        82 -> "激しいにわか雨"
        85, 86 -> "にわか雪"
        95 -> "雷雨"
        96, 99 -> "雷雨（ひょう）"
        else -> "不明"
    }

    fun emoji(code: Int): String = when (code) {
        0, 1 -> "☀"
        2 -> "🌤"
        3 -> "☁"
        45, 48 -> "🌫"
        in 51..57 -> "🌦"
        in 61..67 -> "🌧"
        in 71..77 -> "❄"
        in 80..82 -> "🌧"
        85, 86 -> "🌨"
        in 95..99 -> "⛈"
        else -> "…"
    }

    /**
     * Codes that count as rough weather for a driver.
     *
     * Fog is in here alongside rain and snow: it does not read as "bad weather"
     * in a forecast, but it is the one that costs a tanker driver visibility.
     */
    fun isRough(code: Int): Boolean = code in 45..48 || code >= 51
}
