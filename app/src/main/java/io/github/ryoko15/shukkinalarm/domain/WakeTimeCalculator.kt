package io.github.ryoko15.shukkinalarm.domain

import io.github.ryoko15.shukkinalarm.data.AlarmBase
import io.github.ryoko15.shukkinalarm.data.AlarmSpec
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** The four anchor times of one working day, all as absolute date-times. */
data class Schedule(
    val shiftAt: LocalDateTime,
    val arriveAt: LocalDateTime,
    val departAt: LocalDateTime,
    val wakeAt: LocalDateTime,
    val bedtimeAt: LocalDateTime,
    val cargo: CargoType?,
    val prepMinutes: Int,
    val cargoExtraMinutes: Int,
    val commuteMinutes: Int,
    val bufferMinutes: Int,
    val sleepMinutes: Int,
) {
    fun anchor(base: AlarmBase): LocalDateTime = when (base) {
        AlarmBase.BEDTIME -> bedtimeAt
        AlarmBase.WAKE -> wakeAt
        AlarmBase.DEPART -> departAt
    }
}

data class PlannedAlarm(
    val spec: AlarmSpec,
    val at: LocalDateTime,
    /** Already in the past at planning time, so it cannot be armed. */
    val isPast: Boolean,
)

data class AlarmPlan(
    val schedule: Schedule,
    val alarms: List<PlannedAlarm>,
    val now: LocalDateTime,
) {
    val armable: List<PlannedAlarm> get() = alarms.filter { !it.isPast }
    val skipped: List<PlannedAlarm> get() = alarms.filter { it.isPast }

    /**
     * The bedtime alarm gets its own callout because skipping it is the one case
     * the driver needs to react to: it means there is less sleep available than
     * planned, right now.
     */
    val skippedBedtime: PlannedAlarm?
        get() = skipped.firstOrNull { it.spec.base == AlarmBase.BEDTIME }

    /** How much sleep is left if they go to bed this instant. */
    val sleepIfSleepingNow: Duration get() = Duration.between(now, schedule.wakeAt)
}

object WakeTimeCalculator {

    /**
     * The next time the clock reads [time], strictly after [now].
     *
     * This is only the default the home screen starts from - once picked, the
     * date is fixed and every alarm is computed from it as an absolute instant.
     * That is what removes the "which day does this alarm mean" ambiguity.
     */
    fun nextOccurrence(now: LocalDateTime, time: LocalTime): LocalDateTime {
        val today = LocalDateTime.of(now.toLocalDate(), time)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    /**
     * Work backwards from the clock-in time to bedtime.
     *
     * The cargo's extra time is work done at the depot, so it lengthens the
     * arrive -> clock-in segment rather than the wake -> leave-home one: a
     * heavier cargo makes the driver set off earlier, it does not give them a
     * longer morning at home.
     */
    fun schedule(
        shiftAt: LocalDateTime,
        settings: AppSettings,
        cargo: CargoType?,
    ): Schedule {
        val cargoExtra = cargo?.extraPrepMinutes ?: 0
        val arriveAt = shiftAt.minusMinutes((settings.bufferMinutes + cargoExtra).toLong())
        val departAt = arriveAt.minusMinutes(settings.commuteMinutes.toLong())
        val wakeAt = departAt.minusMinutes(settings.prepMinutes.toLong())
        val bedtimeAt = wakeAt.minusMinutes(settings.sleepMinutes.toLong())
        return Schedule(
            shiftAt = shiftAt,
            arriveAt = arriveAt,
            departAt = departAt,
            wakeAt = wakeAt,
            bedtimeAt = bedtimeAt,
            cargo = cargo,
            prepMinutes = settings.prepMinutes,
            cargoExtraMinutes = cargoExtra,
            commuteMinutes = settings.commuteMinutes,
            bufferMinutes = settings.bufferMinutes,
            sleepMinutes = settings.sleepMinutes,
        )
    }

    fun plan(
        now: LocalDateTime,
        shiftAt: LocalDateTime,
        settings: AppSettings,
        cargo: CargoType?,
    ): AlarmPlan {
        val schedule = schedule(shiftAt, settings, cargo)
        val alarms = settings.alarms
            .filter { it.enabled }
            .map { spec ->
                val at = schedule.anchor(spec.base).plusMinutes(spec.offsetMinutes.toLong())
                PlannedAlarm(spec = spec, at = at, isPast = !at.isAfter(now))
            }
            .sortedBy { it.at }
        return AlarmPlan(schedule = schedule, alarms = alarms, now = now)
    }

    fun parseTime(text: String): LocalTime? = runCatching {
        val parts = text.split(":")
        LocalTime.of(parts[0].trim().toInt(), parts[1].trim().toInt())
    }.getOrNull()

    fun formatTime(time: LocalTime): String = "%02d:%02d".format(time.hour, time.minute)

    fun formatTime(at: LocalDateTime): String = formatTime(at.toLocalTime())

    /** "本日 9/9(火)" / "明日 9/10(水)" / "9/12(金)" relative to [today]. */
    fun formatDay(date: LocalDate, today: LocalDate): String {
        val dow = when (date.dayOfWeek.value) {
            1 -> "月"; 2 -> "火"; 3 -> "水"; 4 -> "木"
            5 -> "金"; 6 -> "土"; else -> "日"
        }
        val prefix = when (date.toEpochDay() - today.toEpochDay()) {
            0L -> "本日 "
            1L -> "明日 "
            2L -> "明後日 "
            else -> ""
        }
        return "$prefix${date.monthValue}/${date.dayOfMonth}($dow)"
    }

    /** "7時間0分" */
    fun formatDuration(duration: Duration): String {
        if (duration.isNegative) return "0分"
        val hours = duration.toHours()
        val minutes = duration.toMinutes() % 60
        return if (hours > 0) "${hours}時間${minutes}分" else "${minutes}分"
    }

    fun formatMinutes(minutes: Int): String = formatDuration(Duration.ofMinutes(minutes.toLong()))
}
