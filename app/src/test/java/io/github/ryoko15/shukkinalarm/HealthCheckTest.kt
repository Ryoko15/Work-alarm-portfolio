package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.HealthCheckSettings
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.HealthSeverity
import io.github.ryoko15.shukkinalarm.health.HealthCheckScheduler
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class HealthCheckTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun report(
        probe: Boolean? = true,
        notificationsPermitted: Boolean = true,
        notificationsEnabled: Boolean = true,
        alarmChannelEnabled: Boolean = true,
        fullScreenIntent: Boolean = true,
        exactAlarm: Boolean = true,
        battery: Boolean = true,
        volume: AlarmVolumeLevel? = null,
    ) = HealthReport(
        checkedAtEpochMillis = 0L,
        notificationsPermitted = notificationsPermitted,
        notificationsEnabled = notificationsEnabled,
        alarmChannelEnabled = alarmChannelEnabled,
        fullScreenIntent = fullScreenIntent,
        exactAlarm = exactAlarm,
        ignoringBatteryOptimizations = battery,
        probeDelivered = probe,
        alarmVolume = volume,
    )

    @Test
    fun `alarm volume below half is low and the floor is the minimum`() {
        assertTrue(AlarmVolumeLevel(current = 3, min = 1, max = 7).isLow)
        assertFalse(AlarmVolumeLevel(current = 4, min = 1, max = 7).isLow)
        assertTrue(AlarmVolumeLevel(current = 1, min = 1, max = 7).isAtMinimum)
        assertTrue(AlarmVolumeLevel(current = 0, min = 0, max = 7).isAtMinimum)
        assertFalse(AlarmVolumeLevel(current = 7, min = 1, max = 7).needsAttention)
    }

    /** Ringing too quietly to wake anyone is the same outcome as not ringing. */
    @Test
    fun `alarm volume at the floor is a blocker`() {
        val r = report(volume = AlarmVolumeLevel(current = 1, min = 1, max = 7))
        assertFalse(r.isHealthy)
        assertTrue(r.blockers.any { it.title.contains("音量") })
    }

    @Test
    fun `a low alarm volume is an advisory`() {
        val r = report(volume = AlarmVolumeLevel(current = 3, min = 1, max = 7))
        assertTrue(r.isHealthy)
        assertEquals(1, r.advisories.size)
        assertTrue(r.advisories.first().title.contains("3/7"))
    }

    @Test
    fun `reports saved before the volume was recorded still load`() {
        val stored = """
            {"checkedAtEpochMillis":0,"notificationsPermitted":true,
             "notificationsEnabled":true,"alarmChannelEnabled":true,
             "fullScreenIntent":true,"exactAlarm":true,
             "ignoringBatteryOptimizations":true,"probeDelivered":true}
        """.trimIndent()
        val r = json.decodeFromString<HealthReport>(stored)

        assertNull(r.alarmVolume)
        assertTrue(r.isHealthy)
        assertTrue(r.findings.isEmpty())
    }

    @Test
    fun `everything granted and probe delivered is healthy`() {
        val r = report()
        assertTrue(r.isHealthy)
        assertTrue(r.findings.isEmpty())
    }

    @Test
    fun `a probe that never arrived is a blocker`() {
        val r = report(probe = false)
        assertFalse(r.isHealthy)
        assertEquals(HealthSeverity.BLOCKER, r.blockers.first().severity)
    }

    /** A pending probe must not read as success - that is the silent failure. */
    @Test
    fun `a pending probe is neither healthy nor failed`() {
        val r = report(probe = null)
        assertFalse(r.isHealthy)
        assertTrue(r.isPending)
    }

    @Test
    fun `battery optimisation is only an advisory`() {
        val r = report(battery = false)
        assertTrue(r.isHealthy)
        assertEquals(1, r.advisories.size)
        assertTrue(r.blockers.isEmpty())
    }

    @Test
    fun `revoked permissions are blockers`() {
        assertFalse(report(exactAlarm = false).isHealthy)
        assertFalse(report(notificationsEnabled = false).isHealthy)
        assertFalse(report(alarmChannelEnabled = false).isHealthy)
        assertFalse(report(fullScreenIntent = false).isHealthy)
    }

    @Test
    fun `next run is today when the time is still ahead`() {
        val at = HealthCheckScheduler.nextRunAt(
            LocalDateTime.of(2026, 9, 9, 9, 0),
            HealthCheckSettings(time = "15:00"),
        )
        assertEquals(LocalDateTime.of(2026, 9, 9, 15, 0), at)
    }

    @Test
    fun `next run rolls to tomorrow once the time has passed`() {
        val at = HealthCheckScheduler.nextRunAt(
            LocalDateTime.of(2026, 9, 9, 21, 30),
            HealthCheckSettings(time = "15:00"),
        )
        assertEquals(LocalDateTime.of(2026, 9, 10, 15, 0), at)
    }

    /** Exactly-now must move on, or the check would re-fire in a tight loop. */
    @Test
    fun `next run skips the current instant`() {
        val at = HealthCheckScheduler.nextRunAt(
            LocalDateTime.of(2026, 9, 9, 15, 0),
            HealthCheckSettings(time = "15:00"),
        )
        assertEquals(LocalDateTime.of(2026, 9, 10, 15, 0), at)
    }

    @Test
    fun `an unparseable time falls back to 3pm rather than failing`() {
        val at = HealthCheckScheduler.nextRunAt(
            LocalDateTime.of(2026, 9, 9, 9, 0),
            HealthCheckSettings(time = "not a time"),
        )
        assertEquals(LocalDateTime.of(2026, 9, 9, 15, 0), at)
    }
}
