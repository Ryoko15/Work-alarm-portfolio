package io.github.ryoko15.shukkinalarm.domain

import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * The chosen shift, resolved to an absolute date-time, and the alarms that
 * follow from it - what the home screen and the widget both show.
 */
data class ShiftSelection(
    val shiftAt: LocalDateTime,
    val dayOffset: Int,
    val cargo: CargoType?,
    val plan: AlarmPlan,
)

/**
 * Reads and changes the selection stored in [AppSettings].
 *
 * The selection lives in the settings rather than in either screen so the two
 * can never disagree: picking 04:00 on the widget is picking it in the app.
 */
object ShiftPlanner {

    /** 前日 is allowed one step back, matching the app since it was first built. */
    const val MIN_DAY_OFFSET = -1
    const val MAX_DAY_OFFSET = 6

    private val DEFAULT_TIME: LocalTime = LocalTime.of(7, 0)

    fun resolve(now: LocalDateTime, settings: AppSettings): ShiftSelection {
        val base = baseShift(now, settings)
        val offset = effectiveOffset(settings, base.toLocalDate())
        val shiftAt = base.plusDays(offset.toLong())
        val cargo = settings.cargoOrFirst(settings.lastCargoId)
        return ShiftSelection(
            shiftAt = shiftAt,
            dayOffset = offset,
            cargo = cargo,
            plan = WakeTimeCalculator.plan(now, shiftAt, settings, cargo),
        )
    }

    /** Choosing a time starts over from its next occurrence, as the app always has. */
    fun selectTime(settings: AppSettings, time: LocalTime): AppSettings = settings.copy(
        lastShiftTime = WakeTimeCalculator.formatTime(time),
        shiftDayOffset = 0,
        shiftDayOffsetBase = "",
    )

    fun selectCargo(settings: AppSettings, id: Int): AppSettings = settings.copy(lastCargoId = id)

    /**
     * Select a shift on a known date - what a fetched roster gives. Expressed as the usual time plus a day offset from that time's next
     * occurrence, so the screens and [resolve] need nothing new. Null when the
     * date is outside what 前日/翌日 can reach.
     */
    fun selectShift(now: LocalDateTime, settings: AppSettings, date: LocalDate, time: LocalTime): AppSettings? {
        val base = WakeTimeCalculator.nextOccurrence(now, time).toLocalDate()
        val offset = ChronoUnit.DAYS.between(base, date)
        if (offset !in MIN_DAY_OFFSET..MAX_DAY_OFFSET) return null
        return settings.copy(
            lastShiftTime = WakeTimeCalculator.formatTime(time),
            shiftDayOffset = offset.toInt(),
            shiftDayOffsetBase = base.toString(),
        )
    }

    fun shiftDay(now: LocalDateTime, settings: AppSettings, delta: Int): AppSettings {
        val base = baseShift(now, settings).toLocalDate()
        val next = (effectiveOffset(settings, base) + delta).coerceIn(MIN_DAY_OFFSET, MAX_DAY_OFFSET)
        return settings.copy(shiftDayOffset = next, shiftDayOffsetBase = base.toString())
    }

    private fun baseShift(now: LocalDateTime, settings: AppSettings): LocalDateTime {
        val time = WakeTimeCalculator.parseTime(settings.lastShiftTime) ?: DEFAULT_TIME
        return WakeTimeCalculator.nextOccurrence(now, time)
    }

    /**
     * The stored offset only counts against the day it was chosen from. Once the
     * clock passes the shift time the next occurrence moves on, and replaying the
     * old offset from there would silently land a day later than was picked.
     */
    private fun effectiveOffset(settings: AppSettings, base: LocalDate): Int =
        if (settings.shiftDayOffsetBase == base.toString()) {
            settings.shiftDayOffset.coerceIn(MIN_DAY_OFFSET, MAX_DAY_OFFSET)
        } else {
            0
        }
}

/** What happened when the set button was pressed, in words fit for a toast. */
data class ArmResult(
    val armed: Int,
    val skipped: Int,
    val volume: AlarmVolumeLevel? = null,
) {
    val message: String
        get() = buildString {
            when {
                armed > 0 -> {
                    append("アラームを${armed}本セットしました")
                    if (skipped > 0) append("（過ぎている${skipped}本はスキップ）")
                }
                skipped > 0 -> append("セットできるアラームがありません（時刻がすべて過ぎています）")
                else -> append("有効なアラームがありません。設定で有効にしてください")
            }
            // Arming is the last moment anyone looks before sleeping, so this is
            // where a turned-down alarm volume has to be caught.
            if (volume?.needsAttention == true) {
                append("\n⚠ アラームの音量が小さくなっています（${volume.label}）")
            }
        }
}
