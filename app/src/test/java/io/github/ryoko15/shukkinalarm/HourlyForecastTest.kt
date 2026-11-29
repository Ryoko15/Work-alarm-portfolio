package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.weather.DailyForecast
import io.github.ryoko15.shukkinalarm.weather.ForecastResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Open-Meteo の時刻別の予報から、各日の 7時・12時・17時 を拾えるかを確かめる。 */
class HourlyForecastTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun picksSevenNoonAndFiveForEachDay() {
        // 2日分のうち、必要な時刻とそうでない時刻を混ぜておく
        val raw = """
            {
              "daily": {
                "time": ["2026-11-01", "2026-11-02"],
                "weather_code": [3, 61],
                "temperature_2m_max": [20.0, 18.0],
                "temperature_2m_min": [12.0, 11.0],
                "precipitation_probability_max": [30, 80]
              },
              "hourly": {
                "time": ["2026-11-01T06:00", "2026-11-01T07:00", "2026-11-01T12:00",
                         "2026-11-01T17:00", "2026-11-02T07:00", "2026-11-02T12:00"],
                "weather_code": [0, 1, 2, 3, 61, 63],
                "temperature_2m": [10.0, 11.4, 18.6, 15.0, 12.0, null],
                "precipitation_probability": [0, 10, 20, 30, 70, 80]
              }
            }
        """.trimIndent()

        val days = json.decodeFromString<ForecastResponse>(raw).toDaily()

        val first = days[0].slots
        assertEquals(listOf(7, 12, 17), first.map { it.hour })
        assertEquals("☀ 11℃  10%", first[0].conditionLabel)
        assertEquals("🌤 19℃  20%", first[1].conditionLabel)

        // 気温が欠けている 12時 は捨て、残った 7時 だけ
        assertEquals(listOf(7), days[1].slots.map { it.hour })
    }

    @Test
    fun oldCacheWithoutSlotsStillReads() {
        // 時刻別が入る前に保存されたキャッシュも読めること
        val old = """{"date":"2026-11-01","weatherCode":3,"maxCelsius":20.0,"minCelsius":12.0,"precipitationProbability":null}"""
        val day = json.decodeFromString<DailyForecast>(old)
        assertTrue(day.slots.isEmpty())
        assertNull(day.precipitationProbability)
    }
}
