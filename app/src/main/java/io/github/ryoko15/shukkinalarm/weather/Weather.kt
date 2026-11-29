package io.github.ryoko15.shukkinalarm.weather

import io.github.ryoko15.shukkinalarm.data.WeatherLocation
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** One day of forecast, already reduced to the fields the warnings care about. */
@Serializable
data class DailyForecast(
    val date: String,
    val weatherCode: Int,
    val maxCelsius: Double,
    val minCelsius: Double,
    val precipitationProbability: Int?,
    // 7時・12時・17時の予報。古いキャッシュには無いので、既定は空。
    val slots: List<HourlySlot> = emptyList(),
) {
    val localDate: LocalDate? get() = runCatching { LocalDate.parse(date) }.getOrNull()
}

/** その日の決まった時刻（[HourlySlot.HOURS]）の天気。 */
@Serializable
data class HourlySlot(
    val hour: Int,
    val weatherCode: Int,
    val celsius: Double,
    val precipitationProbability: Int?,
) {
    /**
     * ウィジェットの時刻別の枠の下の段（上の段は "7時"）。"☀ 18℃  10%"。最後の数字は降水確率で、☂ の印は付けない
     * （印の説明より、余白で見やすくする方を取った）。
     */
    val conditionLabel: String
        get() = buildString {
            append("${WeatherCodes.emoji(weatherCode)} ${celsius.roundToInt()}℃")
            precipitationProbability?.let { append("  $it%") }
        }

    companion object {
        /** 出勤前・昼・帰り道の3つ。 */
        val HOURS = listOf(7, 12, 17)
    }
}

/**
 * The last successful forecast, kept so the home screen has something to show
 * the instant it opens - and so a truck stop with no signal still shows
 * yesterday's answer rather than a blank card.
 */
@Serializable
data class WeatherCache(
    val locationName: String,
    val latitude: Double,
    val longitude: Double,
    val fetchedAtEpochMillis: Long,
    val days: List<DailyForecast>,
) {
    fun forDate(date: LocalDate): DailyForecast? = days.firstOrNull { it.localDate == date }

    fun matches(latitude: Double, longitude: Double): Boolean =
        kotlin.math.abs(this.latitude - latitude) < 0.0001 &&
            kotlin.math.abs(this.longitude - longitude) < 0.0001

    /** The forecast for [date] at [location]; null if this cache is for somewhere else. */
    fun forecastFor(location: WeatherLocation, date: LocalDate): DailyForecast? =
        if (matches(location.latitude, location.longitude)) forDate(date) else null
}

@Serializable
data class GeoPlace(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val admin1: String? = null,
    val country: String? = null,
) {
    /** "静岡県 富士市" */
    val displayName: String
        get() = listOfNotNull(admin1?.takeIf { it != name }, name).joinToString(" ")
}

@Serializable
internal data class GeocodingResponse(
    val results: List<GeoPlace> = emptyList(),
)

@Serializable
internal data class ForecastResponse(
    val daily: DailyBlock,
    val hourly: HourlyBlock = HourlyBlock(),
) {
    /** 日ごとの予報に、その日の 7時・12時・17時 の予報を添える。 */
    fun toDaily(): List<DailyForecast> {
        val slotsByDate = hourly.toSlots().groupBy({ it.first }, { it.second })
        return daily.toDaily().map { day ->
            day.copy(slots = slotsByDate[day.date].orEmpty().sortedBy { it.hour })
        }
    }
}

@Serializable
internal data class HourlyBlock(
    // "2026-10-31T07:00" の形（timezone を指定しているので現地時刻）
    val time: List<String> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("temperature_2m") val temperature: List<Double?> = emptyList(),
    @SerialName("precipitation_probability") val precipitationProbability: List<Int?> = emptyList(),
) {
    /** (日付 "yyyy-MM-dd", その時刻の予報) の組。必要な時刻だけを拾う。 */
    fun toSlots(): List<Pair<String, HourlySlot>> = time.indices.mapNotNull { i ->
        val at = runCatching { LocalDateTime.parse(time[i]) }.getOrNull() ?: return@mapNotNull null
        if (at.minute != 0 || at.hour !in HourlySlot.HOURS) return@mapNotNull null
        val code = weatherCode.getOrNull(i) ?: return@mapNotNull null
        val celsius = temperature.getOrNull(i) ?: return@mapNotNull null
        at.toLocalDate().toString() to HourlySlot(
            hour = at.hour,
            weatherCode = code,
            celsius = celsius,
            precipitationProbability = precipitationProbability.getOrNull(i),
        )
    }
}

@Serializable
internal data class DailyBlock(
    val time: List<String> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int> = emptyList(),
    @SerialName("temperature_2m_max") val temperatureMax: List<Double?> = emptyList(),
    @SerialName("temperature_2m_min") val temperatureMin: List<Double?> = emptyList(),
    @SerialName("precipitation_probability_max") val precipitationProbability: List<Int?> = emptyList(),
) {
    fun toDaily(): List<DailyForecast> = time.indices.mapNotNull { i ->
        val max = temperatureMax.getOrNull(i)
        val min = temperatureMin.getOrNull(i)
        if (max == null || min == null) {
            null
        } else {
            DailyForecast(
                date = time[i],
                weatherCode = weatherCode.getOrNull(i) ?: 0,
                maxCelsius = max,
                minCelsius = min,
                precipitationProbability = precipitationProbability.getOrNull(i),
            )
        }
    }
}
