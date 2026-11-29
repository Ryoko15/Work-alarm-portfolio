package io.github.ryoko15.shukkinalarm.weather

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Open-Meteo. No API key, no sign-up, no quota to babysit.
 *
 * Two endpoints do not justify pulling in an HTTP client library, so this is
 * HttpURLConnection on the IO dispatcher.
 */
object OpenMeteoClient {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun search(query: String): Result<List<GeoPlace>> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://geocoding-api.open-meteo.com/v1/search" +
                "?name=${encode(query)}&count=10&language=ja&format=json"
            json.decodeFromString<GeocodingResponse>(fetch(url)).results
        }
    }

    suspend fun forecast(latitude: Double, longitude: Double): Result<List<DailyForecast>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://api.open-meteo.com/v1/forecast" +
                    "?latitude=$latitude&longitude=$longitude" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min," +
                    "precipitation_probability_max" +
                    "&hourly=weather_code,temperature_2m,precipitation_probability" +
                    "&timezone=${encode("Asia/Tokyo")}&forecast_days=4"
                json.decodeFromString<ForecastResponse>(fetch(url)).toDaily()
            }
        }

    private fun fetch(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("HTTP $code")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
