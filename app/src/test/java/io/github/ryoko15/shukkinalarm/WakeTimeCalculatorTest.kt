package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.data.AlarmBase
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import io.github.ryoko15.shukkinalarm.domain.WakeTimeCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class WakeTimeCalculatorTest {

    private val settings = AppSettings()
    private val whiteOil = CargoType(id = 1, name = "白油", extraPrepMinutes = 10)

    private fun at(month: Int, day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(2026, month, day, hour, minute)

    @Test
    fun `works backwards from the clock-in time`() {
        val schedule = WakeTimeCalculator.schedule(
            shiftAt = at(9, 10, 7, 0),
            settings = settings,
            cargo = whiteOil,
        )

        assertEquals(at(9, 10, 6, 40), schedule.arriveAt) // 10 min buffer + 10 min cargo
        assertEquals(at(9, 10, 6, 0), schedule.departAt) // 40 min commute
        assertEquals(at(9, 10, 5, 30), schedule.wakeAt) // 30 min prep
        assertEquals(at(9, 9, 22, 30), schedule.bedtimeAt) // 7 hours before waking
    }

    @Test
    fun `cargo extra time moves the arrival and departure, not the morning at home`() {
        val gas = CargoType(id = 2, name = "高圧ガス", extraPrepMinutes = 20)
        val light = WakeTimeCalculator.schedule(at(9, 10, 7, 0), settings, whiteOil)
        val heavy = WakeTimeCalculator.schedule(at(9, 10, 7, 0), settings, gas)

        // The heavier cargo needs 10 more minutes at the depot, so both the
        // arrival and the departure come 10 minutes earlier.
        assertEquals(Duration.ofMinutes(10), Duration.between(heavy.arriveAt, light.arriveAt))
        assertEquals(Duration.ofMinutes(10), Duration.between(heavy.departAt, light.departAt))
        assertEquals(at(9, 10, 6, 30), heavy.arriveAt)
        assertEquals(at(9, 10, 5, 50), heavy.departAt)

        // Waking moves with the departure, but the wake -> depart gap does not.
        assertEquals(at(9, 10, 5, 20), heavy.wakeAt)
        assertEquals(
            Duration.ofMinutes(settings.prepMinutes.toLong()),
            Duration.between(heavy.wakeAt, heavy.departAt),
        )
        assertEquals(
            Duration.between(light.wakeAt, light.departAt),
            Duration.between(heavy.wakeAt, heavy.departAt),
        )
    }

    @Test
    fun `an early shift pushes waking and bedtime onto the previous day`() {
        // Clock in at 03:00 means waking at 01:30 and going to bed at 18:30 the
        // day before. This is the case where counting in your head goes wrong.
        val schedule = WakeTimeCalculator.schedule(at(9, 10, 3, 0), settings, whiteOil)

        assertEquals(at(9, 10, 1, 30), schedule.wakeAt)
        assertEquals(at(9, 9, 18, 30), schedule.bedtimeAt)
    }

    @Test
    fun `next occurrence is today when the time is still ahead`() {
        val now = at(9, 9, 20, 0)
        assertEquals(at(9, 9, 23, 0), WakeTimeCalculator.nextOccurrence(now, LocalTime.of(23, 0)))
    }

    @Test
    fun `next occurrence rolls to tomorrow once the time has passed`() {
        val now = at(9, 9, 20, 0)
        assertEquals(at(9, 10, 7, 0), WakeTimeCalculator.nextOccurrence(now, LocalTime.of(7, 0)))
    }

    @Test
    fun `next occurrence rolls over when now is exactly the time`() {
        val now = at(9, 9, 7, 0)
        assertEquals(at(9, 10, 7, 0), WakeTimeCalculator.nextOccurrence(now, LocalTime.of(7, 0)))
    }

    @Test
    fun `planning the night before arms every alarm`() {
        val now = at(9, 9, 21, 0)
        val plan = WakeTimeCalculator.plan(now, at(9, 10, 7, 0), settings, whiteOil)

        assertEquals(5, plan.alarms.size)
        assertEquals(5, plan.armable.size)
        assertTrue(plan.skipped.isEmpty())
        assertNull(plan.skippedBedtime)

        // Sorted, and the four anchors land where the schedule says.
        assertEquals(
            listOf(
                at(9, 9, 22, 30), // bedtime
                at(9, 10, 5, 30), // wake
                at(9, 10, 5, 40), // wake +10
                at(9, 10, 5, 50), // depart -10
                at(9, 10, 6, 0), // depart
            ),
            plan.alarms.map { it.at },
        )
    }

    @Test
    fun `a bedtime already gone is skipped and only it is skipped`() {
        // Planning at 00:16 for a 07:00 shift: bedtime was 22:30 last night.
        val now = at(9, 10, 0, 16)
        val plan = WakeTimeCalculator.plan(now, at(9, 10, 7, 0), settings, whiteOil)

        val skipped = plan.skippedBedtime
        assertNotNull(skipped)
        assertEquals(AlarmBase.BEDTIME, skipped!!.spec.base)
        assertEquals(at(9, 9, 22, 30), skipped.at)

        assertEquals(1, plan.skipped.size)
        assertEquals(4, plan.armable.size)
        assertTrue(plan.armable.none { it.spec.base == AlarmBase.BEDTIME })
    }

    @Test
    fun `sleep left over reports the time until waking, not the planned sleep`() {
        val now = at(9, 10, 0, 16)
        val plan = WakeTimeCalculator.plan(now, at(9, 10, 7, 0), settings, whiteOil)

        // Wake is 05:30, so 5h14m remains rather than the configured 7 hours.
        assertEquals(Duration.ofMinutes(5 * 60 + 14), plan.sleepIfSleepingNow)
        assertEquals("5時間14分", WakeTimeCalculator.formatDuration(plan.sleepIfSleepingNow))
    }

    @Test
    fun `a disabled alarm is left out of the plan entirely`() {
        val trimmed = settings.copy(
            alarms = settings.alarms.map {
                if (it.base == AlarmBase.BEDTIME) it.copy(enabled = false) else it
            },
        )
        val plan = WakeTimeCalculator.plan(at(9, 9, 21, 0), at(9, 10, 7, 0), trimmed, whiteOil)

        assertEquals(4, plan.alarms.size)
        assertTrue(plan.alarms.none { it.spec.base == AlarmBase.BEDTIME })
    }

    @Test
    fun `no cargo selected simply adds no extra time at the depot`() {
        val schedule = WakeTimeCalculator.schedule(at(9, 10, 7, 0), settings, cargo = null)
        assertEquals(at(9, 10, 6, 50), schedule.arriveAt)
        assertEquals(at(9, 10, 6, 10), schedule.departAt)
        assertEquals(at(9, 10, 5, 40), schedule.wakeAt)
        assertEquals(0, schedule.cargoExtraMinutes)
    }

    @Test
    fun `day labels are relative for the next few days and dated after that`() {
        val today = LocalDate.of(2026, 9, 9) // Wednesday
        assertEquals("本日 9/9(水)", WakeTimeCalculator.formatDay(today, today))
        assertEquals("明日 9/10(木)", WakeTimeCalculator.formatDay(today.plusDays(1), today))
        assertEquals("明後日 9/11(金)", WakeTimeCalculator.formatDay(today.plusDays(2), today))
        assertEquals("9/12(土)", WakeTimeCalculator.formatDay(today.plusDays(3), today))
    }

    @Test
    fun `time parsing accepts the stored format and rejects junk`() {
        assertEquals(LocalTime.of(7, 0), WakeTimeCalculator.parseTime("07:00"))
        assertEquals(LocalTime.of(23, 45), WakeTimeCalculator.parseTime("23:45"))
        assertNull(WakeTimeCalculator.parseTime(""))
        assertNull(WakeTimeCalculator.parseTime("25:00"))
        assertNull(WakeTimeCalculator.parseTime("なし"))
    }

    @Test
    fun `durations read naturally in Japanese`() {
        assertEquals("7時間0分", WakeTimeCalculator.formatMinutes(420))
        assertEquals("45分", WakeTimeCalculator.formatMinutes(45))
        assertEquals("0分", WakeTimeCalculator.formatDuration(Duration.ofMinutes(-30)))
    }

    @Test
    fun `an alarm exactly at now counts as past`() {
        val now = at(9, 10, 5, 30)
        val plan = WakeTimeCalculator.plan(now, at(9, 10, 7, 0), settings, whiteOil)
        val wake = plan.alarms.first { it.spec.base == AlarmBase.WAKE && it.spec.offsetMinutes == 0 }
        assertTrue(wake.isPast)
        assertFalse(plan.armable.contains(wake))
    }
}
