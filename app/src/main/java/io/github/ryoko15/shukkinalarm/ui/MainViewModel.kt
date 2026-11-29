package io.github.ryoko15.shukkinalarm.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.ryoko15.shukkinalarm.alarm.AlarmScheduler
import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.data.WeatherLocation
import io.github.ryoko15.shukkinalarm.domain.AlarmPlan
import io.github.ryoko15.shukkinalarm.domain.ShiftPlanner
import io.github.ryoko15.shukkinalarm.health.HealthCheckScheduler
import io.github.ryoko15.shukkinalarm.health.HealthChecker
import io.github.ryoko15.shukkinalarm.home.HomeActions
import io.github.ryoko15.shukkinalarm.portal.DutyResult
import io.github.ryoko15.shukkinalarm.portal.FetchShiftWorker
import io.github.ryoko15.shukkinalarm.portal.ResultCache
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import io.github.ryoko15.shukkinalarm.weather.DailyForecast
import io.github.ryoko15.shukkinalarm.weather.GeoPlace
import io.github.ryoko15.shukkinalarm.weather.OpenMeteoClient
import io.github.ryoko15.shukkinalarm.weather.Warning
import io.github.ryoko15.shukkinalarm.weather.WeatherCache
import io.github.ryoko15.shukkinalarm.weather.WeatherRepository
import io.github.ryoko15.shukkinalarm.weather.WeatherWarnings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.LocalTime

data class WeatherUiState(
    val cache: WeatherCache? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

data class HomeUiState(
    val settings: AppSettings,
    val shiftAt: LocalDateTime,
    val dayOffset: Int,
    val cargo: CargoType?,
    val plan: AlarmPlan,
    val scheduled: List<ScheduledAlarm>,
    val weather: WeatherUiState,
    val forecast: DailyForecast?,
    val warnings: List<Warning>,
    val health: HealthReport?,
    val alarmVolume: AlarmVolumeLevel?,
    val now: LocalDateTime,
)

/** The last roster fetch, as the home screen's 明日の配車 card shows it. */
data class DutyUiState(
    val result: DutyResult? = null,
    val fetching: Boolean = false,
    val configured: Boolean = false,
)

private data class Checks(
    val health: HealthReport?,
    val alarmVolume: AlarmVolumeLevel?,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore.get(app)
    private val scheduler = AlarmScheduler(app)
    private val actions = HomeActions(app)
    private val weather = WeatherRepository(app)
    private val healthScheduler = HealthCheckScheduler(app)
    private val resultCache = ResultCache(app)

    private val _duty = MutableStateFlow(DutyUiState())
    val duty: StateFlow<DutyUiState> = _duty

    private var fetchWatch: Job? = null

    private val now = MutableStateFlow(LocalDateTime.now())

    // Polled on the clock's tick: the volume keys change it without any
    // callback an app can listen for.
    private val alarmVolume = MutableStateFlow<AlarmVolumeLevel?>(null)

    private val weatherLoading = MutableStateFlow(false)
    private val weatherError = MutableStateFlow<String?>(null)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    private val _placeResults = MutableStateFlow<List<GeoPlace>>(emptyList())
    val placeResults: StateFlow<List<GeoPlace>> = _placeResults

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching

    val health: StateFlow<HealthReport?> = store.healthReport
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val weatherState = combine(
        weather.cache,
        weatherLoading,
        weatherError,
    ) { cache, loading, error -> WeatherUiState(cache, loading, error) }

    private val checks = combine(store.healthReport, alarmVolume, ::Checks)

    // The selection (time, day, cargo) is part of the stored settings, not state
    // held here, so the widget and this screen always show the same one.
    val uiState: StateFlow<HomeUiState?> = combine(
        store.settings,
        store.scheduled,
        weatherState,
        checks,
        now,
    ) { settings, scheduled, weatherUi, latestChecks, clock ->
        val selection = ShiftPlanner.resolve(clock, settings)

        // The forecast that matters is for the day the wake alarm rings, which is
        // not always "tomorrow" on the calendar.
        val forecast = weatherUi.cache?.forecastFor(
            settings.weatherLocation,
            selection.plan.schedule.wakeAt.toLocalDate(),
        )

        HomeUiState(
            settings = settings,
            shiftAt = selection.shiftAt,
            dayOffset = selection.dayOffset,
            cargo = selection.cargo,
            plan = selection.plan,
            scheduled = scheduled.sortedBy { it.triggerAtEpochMillis },
            weather = weatherUi,
            forecast = forecast,
            warnings = forecast?.let { WeatherWarnings.evaluate(it, settings.thresholds) }.orEmpty(),
            health = latestChecks.health,
            alarmVolume = latestChecks.alarmVolume,
            now = clock,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            while (true) {
                tick()
                delay(TICK_MILLIS)
            }
        }
    }

    private fun tick() {
        now.value = LocalDateTime.now()
        alarmVolume.value = HealthChecker.readAlarmVolume(getApplication<Application>())
        viewModelScope.launch { refreshDuty() }
    }

    private suspend fun refreshDuty() {
        // 公開版は見本データで動くので、取得のための設定の入力を待たない
        val configured = true
        _duty.value = DutyUiState(
            result = resultCache.load(),
            fetching = FetchShiftWorker.isFetching(resultCache.fetchingSince()),
            configured = configured,
        )
    }

    /**
     * Fetch tomorrow's roster - the same work the widget's ↻ 配車 button
     * queues, including arming from it. The work reports nothing back
     * directly, so watch the stored result until the fetching mark clears.
     */
    fun fetchShift() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            FetchShiftWorker.enqueue(app, toast = false)
            AlarmWidgetProvider.update(app)
            refreshDuty()
            fetchWatch?.cancel()
            fetchWatch = viewModelScope.launch {
                repeat(FETCH_WATCH_SECONDS) {
                    delay(1_000)
                    refreshDuty()
                    if (!_duty.value.fetching) {
                        _duty.value.result?.let { _message.value = it.armNote ?: it.message }
                        return@launch
                    }
                }
            }
        }
    }

    /** Called when the app comes to the foreground. */
    fun onResume() {
        viewModelScope.launch {
            tick()
            // Make the armed list match reality, so the home screen never claims
            // an alarm that will not ring.
            scheduler.reconcile()
            // Cheap and idempotent. Re-arming here means the daily check survives
            // anything that silently drops alarms without a boot broadcast.
            healthScheduler.scheduleNext()
            refreshWeather()
        }
    }

    /**
     * Run the self-test now instead of waiting for the daily slot, so the result
     * can be seen while the phone is in hand.
     */
    fun runHealthCheckNow() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            HealthChecker.save(app, HealthChecker.inspect(app))
            healthScheduler.startProbe()
            _message.value = "動作確認中… 結果は数十秒後に出ます"
        }
    }

    fun selectTime(time: LocalTime) {
        viewModelScope.launch { actions.selectTime(time) }
    }

    fun selectCargo(id: Int) {
        viewModelScope.launch { actions.selectCargo(id) }
    }

    fun shiftDay(delta: Int) {
        viewModelScope.launch { actions.shiftDay(delta) }
    }

    /** Cancel whatever is armed and arm the current selection instead. */
    fun armAlarms() {
        viewModelScope.launch {
            _message.value = actions.arm().message
        }
    }

    fun cancelAll() {
        viewModelScope.launch {
            actions.cancelAll()
            _message.value = "セット中のアラームをすべて取り消しました"
        }
    }

    /** Cancel just this one; the rest of the armed set is left alone. */
    fun cancelOne(id: Int) {
        viewModelScope.launch {
            val label = uiState.value?.scheduled?.firstOrNull { it.id == id }?.label
            actions.cancelOne(id)
            _message.value = if (label != null) "「$label」を取り消しました" else "取り消しました"
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun refreshWeather() {
        viewModelScope.launch {
            val location = store.settings.first().weatherLocation
            if (!location.isConfigured) {
                weatherError.value = null
                return@launch
            }
            weatherLoading.value = true
            val result = weather.refresh(location)
            weatherLoading.value = false
            weatherError.value = if (result.isFailure) "天気を取得できませんでした" else null
        }
    }

    fun searchPlaces(query: String) {
        if (query.isBlank()) {
            _placeResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            _searching.value = true
            val result = OpenMeteoClient.search(query)
            _searching.value = false
            _placeResults.value = result.getOrDefault(emptyList())
            if (result.isFailure) _message.value = "地点を検索できませんでした"
        }
    }

    fun clearPlaceResults() {
        _placeResults.value = emptyList()
    }

    fun selectPlace(place: GeoPlace) {
        viewModelScope.launch {
            actions.updateSettings { current ->
                current.copy(
                    weatherLocation = WeatherLocation(
                        name = place.displayName,
                        latitude = place.latitude,
                        longitude = place.longitude,
                    ),
                )
            }
            _placeResults.value = emptyList()
            refreshWeather()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { actions.updateSettings(transform) }
    }

    companion object {
        private const val TICK_MILLIS = 30_000L
        /** Longer than a fetch can take, with a margin. */
        private const val FETCH_WATCH_SECONDS = 180
    }
}
