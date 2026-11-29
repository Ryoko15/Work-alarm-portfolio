package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.data.WeatherThresholds
import io.github.ryoko15.shukkinalarm.weather.DailyForecast
import io.github.ryoko15.shukkinalarm.weather.WarningKind
import io.github.ryoko15.shukkinalarm.weather.WeatherCodes
import io.github.ryoko15.shukkinalarm.weather.WeatherWarnings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class WeatherWarningsTest {

    private val thresholds = WeatherThresholds()

    private fun forecast(
        code: Int = 0,
        max: Double = 20.0,
        min: Double = 10.0,
        probability: Int? = 0,
    ) = DailyForecast(
        date = "2026-09-10",
        weatherCode = code,
        maxCelsius = max,
        minCelsius = min,
        precipitationProbability = probability,
    )

    private fun kinds(forecast: DailyForecast, t: WeatherThresholds = thresholds) =
        WeatherWarnings.evaluate(forecast, t).map { it.kind }

    @Test
    fun `a mild clear day warns about nothing`() {
        assertTrue(kinds(forecast()).isEmpty())
    }

    @Test
    fun `rain in the forecast code is enough on its own`() {
        assertEquals(listOf(WarningKind.ROUGH), kinds(forecast(code = 63, probability = 0)))
    }

    @Test
    fun `a high chance of rain counts even under a clear code`() {
        assertEquals(listOf(WarningKind.ROUGH), kinds(forecast(code = 1, probability = 60)))
    }

    @Test
    fun `the precipitation threshold is inclusive at its edge`() {
        assertTrue(kinds(forecast(code = 1, probability = 50)).contains(WarningKind.ROUGH))
        assertFalse(kinds(forecast(code = 1, probability = 49)).contains(WarningKind.ROUGH))
    }

    @Test
    fun `heat warns at 35 degrees and not below`() {
        assertTrue(kinds(forecast(max = 35.0)).contains(WarningKind.HOT))
        assertFalse(kinds(forecast(max = 34.9)).contains(WarningKind.HOT))
    }

    @Test
    fun `cold warns when the daily high stays at 5 degrees or under`() {
        assertTrue(kinds(forecast(max = 5.0, min = 3.0)).contains(WarningKind.COLD))
        assertFalse(kinds(forecast(max = 5.1, min = 3.0)).contains(WarningKind.COLD))
    }

    @Test
    fun `a freezing night is caught even when the day warms up`() {
        // The requirement only asks about the daily high, which would miss this:
        // a clear radiative-cooling morning at -2 with a high of 12.
        val warnings = kinds(forecast(max = 12.0, min = -2.0))
        assertTrue(warnings.contains(WarningKind.FREEZE))
        assertFalse(warnings.contains(WarningKind.COLD))
    }

    @Test
    fun `a hard winter day raises both cold and freeze`() {
        val warnings = kinds(forecast(max = 2.0, min = -5.0))
        assertTrue(warnings.contains(WarningKind.COLD))
        assertTrue(warnings.contains(WarningKind.FREEZE))
    }

    @Test
    fun `switching a threshold off silences only that warning`() {
        val muted = thresholds.copy(freezeEnabled = false)
        val warnings = kinds(forecast(max = 2.0, min = -5.0), muted)
        assertTrue(warnings.contains(WarningKind.COLD))
        assertFalse(warnings.contains(WarningKind.FREEZE))
    }

    @Test
    fun `a missing probability does not trigger rough weather by itself`() {
        assertTrue(kinds(forecast(code = 1, probability = null)).isEmpty())
    }

    @Test
    fun `the warning text names the reason`() {
        val warning = WeatherWarnings.evaluate(forecast(code = 63, probability = 80), thresholds)
            .first { it.kind == WarningKind.ROUGH }
        assertTrue(warning.text.contains("雨"))
        assertTrue(warning.text.contains("80%"))
    }

    @Test
    fun `fog counts as rough weather because it costs visibility`() {
        assertTrue(WeatherCodes.isRough(45))
        assertTrue(kinds(forecast(code = 45, probability = 0)).contains(WarningKind.ROUGH))
    }

    @Test
    fun `clear and cloudy codes are not rough`() {
        listOf(0, 1, 2, 3).forEach { code ->
            assertFalse("code $code should not be rough", WeatherCodes.isRough(code))
        }
    }

    @Test
    fun `the forecast date parses back to a real date`() {
        assertEquals(LocalDate.of(2026, 9, 10), forecast().localDate)
    }
}
