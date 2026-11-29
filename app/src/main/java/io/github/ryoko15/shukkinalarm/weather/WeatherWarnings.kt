package io.github.ryoko15.shukkinalarm.weather

import io.github.ryoko15.shukkinalarm.data.WeatherThresholds

enum class WarningKind { ROUGH, HOT, COLD, FREEZE }

data class Warning(val kind: WarningKind, val text: String)

object WeatherWarnings {

    fun evaluate(forecast: DailyForecast, thresholds: WeatherThresholds): List<Warning> {
        val warnings = mutableListOf<Warning>()

        if (thresholds.badWeatherEnabled) {
            val probability = forecast.precipitationProbability
            val rough = WeatherCodes.isRough(forecast.weatherCode)
            val likely = probability != null &&
                probability >= thresholds.precipitationProbabilityPercent
            if (rough || likely) {
                val reason = when {
                    rough && likely -> "${WeatherCodes.describe(forecast.weatherCode)}・降水確率${probability}%"
                    rough -> WeatherCodes.describe(forecast.weatherCode)
                    else -> "降水確率${probability}%"
                }
                warnings += Warning(WarningKind.ROUGH, "荒天（$reason）")
            }
        }

        if (thresholds.hotEnabled && forecast.maxCelsius >= thresholds.hotMaxCelsius) {
            warnings += Warning(
                WarningKind.HOT,
                "猛暑（最高${format(forecast.maxCelsius)}℃）水分を多めに",
            )
        }

        if (thresholds.coldEnabled && forecast.maxCelsius <= thresholds.coldMaxCelsius) {
            warnings += Warning(
                WarningKind.COLD,
                "厳しい寒さ（最高${format(forecast.maxCelsius)}℃）",
            )
        }

        if (thresholds.freezeEnabled && forecast.minCelsius <= thresholds.freezeMinCelsius) {
            warnings += Warning(
                WarningKind.FREEZE,
                "路面凍結のおそれ（最低${format(forecast.minCelsius)}℃）",
            )
        }

        return warnings
    }

    private fun format(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)
}
