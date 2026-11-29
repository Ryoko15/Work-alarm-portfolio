package io.github.ryoko15.shukkinalarm.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import io.github.ryoko15.shukkinalarm.weather.WeatherCache
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "shukkin_alarm")

/**
 * Everything persistent lives here: the user's settings and the list of alarms
 * currently armed with the system.
 *
 * Both are stored as a single JSON blob rather than as loose preference keys, so
 * lists (cargo types, alarm specs) stay ordered and adding a field later is a
 * non-event - [json] ignores unknown keys and writes defaults for missing ones.
 */
class SettingsStore private constructor(private val context: Context) {

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        decode(prefs[KEY_SETTINGS], AppSettings())
    }

    val scheduled: Flow<List<ScheduledAlarm>> = context.dataStore.data.map { prefs ->
        decode(prefs[KEY_SCHEDULED], emptyList())
    }

    val weatherCache: Flow<WeatherCache?> = context.dataStore.data.map { prefs ->
        decode<WeatherCache?>(prefs[KEY_WEATHER], null)
    }

    val healthReport: Flow<HealthReport?> = context.dataStore.data.map { prefs ->
        decode<HealthReport?>(prefs[KEY_HEALTH], null)
    }

    suspend fun getSettings(): AppSettings = settings.first()

    suspend fun getScheduled(): List<ScheduledAlarm> = scheduled.first()

    suspend fun getHealthReport(): HealthReport? = healthReport.first()

    suspend fun setHealthReport(report: HealthReport) {
        context.dataStore.edit { prefs ->
            prefs[KEY_HEALTH] = json.encodeToString(report)
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val current = decode(prefs[KEY_SETTINGS], AppSettings())
            prefs[KEY_SETTINGS] = json.encodeToString(transform(current))
        }
    }

    suspend fun setScheduled(alarms: List<ScheduledAlarm>) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SCHEDULED] = json.encodeToString(alarms)
        }
    }

    suspend fun setWeatherCache(cache: WeatherCache) {
        context.dataStore.edit { prefs ->
            prefs[KEY_WEATHER] = json.encodeToString(cache)
        }
    }

    suspend fun updateScheduled(transform: (List<ScheduledAlarm>) -> List<ScheduledAlarm>) {
        context.dataStore.edit { prefs ->
            val current = decode(prefs[KEY_SCHEDULED], emptyList<ScheduledAlarm>())
            prefs[KEY_SCHEDULED] = json.encodeToString(transform(current))
        }
    }

    private inline fun <reified T> decode(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { json.decodeFromString<T>(raw) }.getOrDefault(fallback)
    }

    companion object {
        private val KEY_SETTINGS = stringPreferencesKey("settings")
        private val KEY_SCHEDULED = stringPreferencesKey("scheduled")
        private val KEY_WEATHER = stringPreferencesKey("weather_cache")
        private val KEY_HEALTH = stringPreferencesKey("health_report")

        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context.applicationContext).also { instance = it }
            }
    }
}
