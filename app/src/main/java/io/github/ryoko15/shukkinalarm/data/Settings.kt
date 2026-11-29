package io.github.ryoko15.shukkinalarm.data

import kotlinx.serialization.Serializable

/**
 * Which anchor an alarm's offset is measured from.
 *
 * The three anchors are derived from one another: bedtime = wake - sleepMinutes,
 * wake = depart - prep, depart = shift - buffer - cargo extra - commute.
 * Keeping sleep time as an anchor (rather than as one alarm's offset) means the
 * "how long do I want to sleep" number lives in exactly one place.
 */
@Serializable
enum class AlarmBase {
    BEDTIME,
    WAKE,
    DEPART,
    ;

    val displayName: String
        get() = when (this) {
            BEDTIME -> "就寝"
            WAKE -> "起床"
            DEPART -> "出発"
        }
}

/**
 * How one alarm should sound.
 *
 * [uri] is a content:// URI from either the system ringtone picker or the
 * document picker (SAF). null means the device's default alarm sound, which is
 * always available and never needs a permission.
 *
 * [volumePercent] scales the player, not the system alarm volume - the device's
 * own alarm volume still applies on top of it.
 */
@Serializable
data class SoundSpec(
    val uri: String? = null,
    val title: String = "端末の既定のアラーム音",
    val volumePercent: Int = 100,
    val fadeInSeconds: Int = 0,
    /** 0 = ring until it is stopped by hand. */
    val autoStopSeconds: Int = 0,
    val vibrate: Boolean = true,
)

@Serializable
data class AlarmSpec(
    val id: Int,
    val label: String,
    val base: AlarmBase,
    val offsetMinutes: Int,
    val enabled: Boolean = true,
    /** 0 = no snooze button on the ringing screen. */
    val snoozeMinutes: Int = 5,
    val sound: SoundSpec = SoundSpec(),
)

@Serializable
data class CargoType(
    val id: Int,
    val name: String,
    /**
     * Extra time this cargo needs at the depot, on top of [AppSettings.bufferMinutes]
     * - the work between arriving and clocking in. It moves the arrival and
     * departure times earlier; the morning at home keeps its usual length.
     */
    val extraPrepMinutes: Int,
    /**
     * Words that, found in the roster's shipper name, mean this cargo - how a
     * fetched shift picks its cargo before arming on its own. null means never
     * edited: settings saved before this field existed decode to null and get
     * [DEFAULT_SHIPPER_KEYWORDS] for their id, so an upgrade works without a
     * trip to the settings screen. An empty list means "match nothing".
     */
    val shipperKeywords: List<String>? = null,
) {
    val effectiveShipperKeywords: List<String>
        get() = shipperKeywords ?: DEFAULT_SHIPPER_KEYWORDS[id].orEmpty()

    companion object {
        /**
         * Keyed by the ids of [AppSettings.DEFAULT_CARGO_TYPES]. 公開版では、見本の配車
         * （SampleDutySource）の架空の荷主に当たる語を入れてある。実際の荷主名は
         * コードに書かず、各自が設定画面で入力する前提。
         */
        val DEFAULT_SHIPPER_KEYWORDS: Map<Int, List<String>> = mapOf(
            1 to listOf("サンプル石油"),
            2 to listOf("サンプルガス"),
            3 to listOf("サンプル食品"),
        )
    }
}

@Serializable
data class WeatherLocation(
    val name: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
) {
    val isConfigured: Boolean get() = name.isNotBlank()
}

@Serializable
data class WeatherThresholds(
    val badWeatherEnabled: Boolean = true,
    val precipitationProbabilityPercent: Int = 50,
    val hotEnabled: Boolean = true,
    val hotMaxCelsius: Int = 35,
    val coldEnabled: Boolean = true,
    val coldMaxCelsius: Int = 5,
    val freezeEnabled: Boolean = true,
    val freezeMinCelsius: Int = 0,
)

/**
 * The daily self-test that answers "can this phone still ring an alarm?".
 *
 * It exists because the thing most likely to break this app is not this app: an
 * OS update can revoke a permission, disable a notification channel, or change
 * how background alarms are treated, and none of that announces itself. The
 * failure mode is silent and only shows up on the morning it matters.
 */
@Serializable
data class HealthCheckSettings(
    val enabled: Boolean = true,
    /** HH:mm, in local time. */
    val time: String = "15:00",
    /** Post a notification even when everything is fine. */
    val notifyWhenHealthy: Boolean = true,
)

@Serializable
data class AppSettings(
    /** Wake -> leave the house. */
    val prepMinutes: Int = 30,
    /** Leave the house -> arrive at the depot. */
    val commuteMinutes: Int = 40,
    /** Arrive at the depot -> clock in, before the cargo's own extra time. */
    val bufferMinutes: Int = 10,
    /** Bedtime -> wake. */
    val sleepMinutes: Int = 7 * 60,
    val shiftPresets: List<String> =
        listOf("03:00", "04:00", "05:00", "06:00", "07:00", "08:00"),
    val cargoTypes: List<CargoType> = DEFAULT_CARGO_TYPES,
    val alarms: List<AlarmSpec> = DEFAULT_ALARMS,
    val weatherLocation: WeatherLocation = WeatherLocation(),
    val thresholds: WeatherThresholds = WeatherThresholds(),
    val healthCheck: HealthCheckSettings = HealthCheckSettings(),
    /**
     * The current selection, shared by the home screen and the widget so the two
     * always agree. It persists, so a same-as-yesterday day is one tap.
     * Read and change it through [io.github.ryoko15.shukkinalarm.domain.ShiftPlanner].
     */
    val lastShiftTime: String = "07:00",
    val lastCargoId: Int = 1,
    /** Days moved with 前日/翌日 from the next time the clock reads [lastShiftTime]. */
    val shiftDayOffset: Int = 0,
    /** ISO date that next occurrence fell on when the offset was chosen. */
    val shiftDayOffsetBase: String = "",
) {
    fun cargoOrFirst(id: Int): CargoType? =
        cargoTypes.firstOrNull { it.id == id } ?: cargoTypes.firstOrNull()

    companion object {
        val DEFAULT_CARGO_TYPES = listOf(
            CargoType(id = 1, name = "白油", extraPrepMinutes = 10),
            CargoType(id = 2, name = "高圧ガス", extraPrepMinutes = 20),
            CargoType(id = 3, name = "化学品・食品ほか", extraPrepMinutes = 15),
        )

        /**
         * Bedtime is gentle on purpose: quiet, fading in, and it gives up on its
         * own. The wake and departure alarms are the opposite - full volume and
         * they keep going until they are stopped by hand.
         */
        val DEFAULT_ALARMS = listOf(
            AlarmSpec(
                id = 1,
                label = "就寝",
                base = AlarmBase.BEDTIME,
                offsetMinutes = 0,
                snoozeMinutes = 0,
                sound = SoundSpec(
                    volumePercent = 40,
                    fadeInSeconds = 20,
                    autoStopSeconds = 60,
                    vibrate = false,
                ),
            ),
            AlarmSpec(
                id = 2,
                label = "起床",
                base = AlarmBase.WAKE,
                offsetMinutes = 0,
                sound = SoundSpec(volumePercent = 100),
            ),
            AlarmSpec(
                id = 3,
                label = "二度寝防止",
                base = AlarmBase.WAKE,
                offsetMinutes = 10,
                sound = SoundSpec(volumePercent = 100),
            ),
            AlarmSpec(
                id = 4,
                label = "出発10分前",
                base = AlarmBase.DEPART,
                offsetMinutes = -10,
                snoozeMinutes = 0,
                sound = SoundSpec(volumePercent = 70),
            ),
            AlarmSpec(
                id = 5,
                label = "出発！",
                base = AlarmBase.DEPART,
                offsetMinutes = 0,
                snoozeMinutes = 0,
                sound = SoundSpec(volumePercent = 100),
            ),
        )
    }
}
