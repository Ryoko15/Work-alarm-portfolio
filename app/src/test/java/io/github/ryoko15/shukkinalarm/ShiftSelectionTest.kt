package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.domain.ArmResult
import io.github.ryoko15.shukkinalarm.domain.ShiftPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class ShiftSelectionTest {

    private val settings = AppSettings(lastShiftTime = "07:00", lastCargoId = 2)

    private fun at(month: Int, day: Int, hour: Int, minute: Int) =
        LocalDateTime.of(2026, month, day, hour, minute)

    @Test
    fun `the stored selection resolves to the next time the clock reads it`() {
        val selection = ShiftPlanner.resolve(at(9, 9, 21, 0), settings)

        assertEquals(at(9, 10, 7, 0), selection.shiftAt)
        assertEquals(0, selection.dayOffset)
        assertEquals(2, selection.cargo?.id)
        // 高圧ガス adds 20 minutes at the depot: 07:00 - (10 + 20) - 40 - 30 = 05:20.
        assertEquals(at(9, 10, 5, 20), selection.plan.schedule.wakeAt)
        assertEquals(at(9, 10, 5, 50), selection.plan.schedule.departAt)
    }

    @Test
    fun `a moved day holds until the clock passes the shift time`() {
        val moved = ShiftPlanner.shiftDay(at(9, 9, 21, 0), settings, 1)
        val later = ShiftPlanner.resolve(at(9, 10, 6, 59), moved)

        assertEquals(1, later.dayOffset)
        assertEquals(at(9, 11, 7, 0), later.shiftAt)
    }

    /**
     * Two days on from the 10th is the 12th. Once 07:00 on the 10th has passed,
     * replaying "+2" from the new next occurrence would mean the 13th - a day
     * nobody picked - so the offset resets instead.
     */
    @Test
    fun `a moved day goes stale rather than drifting a further day out`() {
        val once = ShiftPlanner.shiftDay(at(9, 9, 21, 0), settings, 1)
        val twice = ShiftPlanner.shiftDay(at(9, 9, 21, 0), once, 1)
        assertEquals(at(9, 12, 7, 0), ShiftPlanner.resolve(at(9, 9, 21, 0), twice).shiftAt)

        val nextMorning = ShiftPlanner.resolve(at(9, 10, 7, 30), twice)
        assertEquals(0, nextMorning.dayOffset)
        assertEquals(at(9, 11, 7, 0), nextMorning.shiftAt)
    }

    @Test
    fun `choosing a time starts over from its next occurrence`() {
        val moved = ShiftPlanner.shiftDay(at(9, 9, 21, 0), settings, 3)
        val picked = ShiftPlanner.selectTime(moved, LocalTime.of(4, 0))
        val selection = ShiftPlanner.resolve(at(9, 9, 21, 0), picked)

        assertEquals("04:00", picked.lastShiftTime)
        assertEquals(0, selection.dayOffset)
        assertEquals(at(9, 10, 4, 0), selection.shiftAt)
    }

    @Test
    fun `the day stays inside the range the buttons allow`() {
        val now = at(9, 9, 21, 0)
        var s = settings
        repeat(10) { s = ShiftPlanner.shiftDay(now, s, 1) }
        assertEquals(ShiftPlanner.MAX_DAY_OFFSET, ShiftPlanner.resolve(now, s).dayOffset)

        repeat(20) { s = ShiftPlanner.shiftDay(now, s, -1) }
        assertEquals(ShiftPlanner.MIN_DAY_OFFSET, ShiftPlanner.resolve(now, s).dayOffset)
    }

    @Test
    fun `a deleted cargo falls back to the first one`() {
        val selection = ShiftPlanner.resolve(at(9, 9, 21, 0), ShiftPlanner.selectCargo(settings, 99))
        assertEquals(AppSettings.DEFAULT_CARGO_TYPES.first().id, selection.cargo?.id)
    }

    @Test
    fun `an unreadable stored time falls back to 7am`() {
        val selection = ShiftPlanner.resolve(at(9, 9, 21, 0), settings.copy(lastShiftTime = "なし"))
        assertEquals(at(9, 10, 7, 0), selection.shiftAt)
    }

    @Test
    fun `arming reports the alarms it skipped`() {
        assertEquals(
            "アラームを4本セットしました（過ぎている1本はスキップ）",
            ArmResult(armed = 4, skipped = 1).message,
        )
    }

    @Test
    fun `nothing to arm says why`() {
        assertEquals(
            "セットできるアラームがありません（時刻がすべて過ぎています）",
            ArmResult(armed = 0, skipped = 5).message,
        )
        assertEquals(
            "有効なアラームがありません。設定で有効にしてください",
            ArmResult(armed = 0, skipped = 0).message,
        )
    }

    @Test
    fun `a turned-down alarm volume is flagged at the moment of arming`() {
        val quiet = ArmResult(5, 0, AlarmVolumeLevel(current = 2, min = 1, max = 7)).message
        assertTrue(quiet.contains("アラームの音量が小さくなっています（2/7）"))

        val loud = ArmResult(5, 0, AlarmVolumeLevel(current = 6, min = 1, max = 7)).message
        assertFalse(loud.contains("音量"))
    }
}
