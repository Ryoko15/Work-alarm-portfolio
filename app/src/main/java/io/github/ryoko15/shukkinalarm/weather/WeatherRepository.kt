package io.github.ryoko15.shukkinalarm.weather

import android.content.Context
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.data.WeatherLocation
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Forecast for the configured location, cached.
 *
 * The cache is what the home screen paints immediately on open; a refresh runs
 * behind it. If the refresh fails the cached answer stays on screen with a note,
 * because a stale forecast beats an empty card.
 */
class WeatherRepository(private val context: Context) {

    private val store = SettingsStore.get(context)

    val cache: Flow<WeatherCache?> = store.weatherCache

    suspend fun refresh(location: WeatherLocation): Result<WeatherCache> {
        if (!location.isConfigured) {
            return Result.failure(IllegalStateException("地点が未設定です"))
        }
        return OpenMeteoClient.forecast(location.latitude, location.longitude).mapCatching { days ->
            WeatherCache(
                locationName = location.name,
                latitude = location.latitude,
                longitude = location.longitude,
                fetchedAtEpochMillis = System.currentTimeMillis(),
                days = days,
            ).also {
                store.setWeatherCache(it)
                AlarmWidgetProvider.update(context)
            }
        }
    }

    /**
     * Refresh only when the cache is missing, for another place, or older than
     * [maxAgeMillis]. For the widget, whose timer fires whether or not anything
     * changed. Returns null when nothing needed fetching.
     */
    suspend fun refreshIfStale(location: WeatherLocation, maxAgeMillis: Long): Result<WeatherCache>? {
        if (!location.isConfigured) return null
        val cached = store.weatherCache.first()
        val fresh = cached != null &&
            cached.matches(location.latitude, location.longitude) &&
            System.currentTimeMillis() - cached.fetchedAtEpochMillis < maxAgeMillis
        return if (fresh) null else refresh(location)
    }
}
