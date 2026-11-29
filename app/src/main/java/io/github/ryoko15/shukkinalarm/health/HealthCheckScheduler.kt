package io.github.ryoko15.shukkinalarm.health

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.ryoko15.shukkinalarm.alarm.stockClockShowIntent
import io.github.ryoko15.shukkinalarm.data.HealthCheckSettings
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Runs the daily self-test and keeps itself scheduled.
 *
 * Three alarms are involved and they do different jobs:
 *
 *  - the **daily** one wakes the check up. It uses `setExactAndAllowWhileIdle`
 *    rather than `setAlarmClock` on purpose: `setAlarmClock` owns the system's
 *    "next alarm" slot, and a housekeeping task has no business taking that
 *    away from the wake alarm the user actually depends on.
 *  - the **probe** is armed with `setAlarmClock`, exactly like a real alarm, and
 *    proves the delivery path still works end to end.
 *  - the **timeout** catches the case that matters most: the probe never
 *    arriving. Without it, a broken phone would simply go quiet, which reads the
 *    same as a healthy one.
 */
class HealthCheckScheduler(private val context: Context) {

    private val alarmManager: AlarmManager = context.getSystemService(AlarmManager::class.java)
    private val store = SettingsStore.get(context)

    /** Arm (or re-arm) the next daily run. Safe to call repeatedly. */
    suspend fun scheduleNext() {
        val config = store.getSettings().healthCheck
        if (!config.enabled) {
            cancel()
            return
        }
        val at = nextRunAt(LocalDateTime.now(), config)
        // FLAG_UPDATE_CURRENT always creates, so this cannot be null here; only
        // the FLAG_NO_CREATE lookups in cancel() can be.
        val operation = dailyIntent(PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            operation,
        )
        Log.i(TAG, "next health check at $at")
    }

    fun cancel() {
        dailyIntent(PendingIntent.FLAG_NO_CREATE)?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    /**
     * Fire a real alarm at ourselves a few seconds out, through the same API the
     * wake alarms use, and arm the timeout that will notice if it never lands.
     */
    fun startProbe() {
        val now = System.currentTimeMillis()
        val operation = PendingIntent.getBroadcast(
            context,
            REQUEST_PROBE,
            Intent(context, HealthCheckReceiver::class.java).setAction(ACTION_PROBE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // Same show-intent as a real alarm: the probe must not make itself the
        // tap target for the status bar's "next alarm" icon either.
        val info = AlarmManager.AlarmClockInfo(now + PROBE_DELAY_MILLIS, stockClockShowIntent(context))
        alarmManager.setAlarmClock(info, operation)

        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            now + TIMEOUT_MILLIS,
            PendingIntent.getBroadcast(
                context,
                REQUEST_TIMEOUT,
                Intent(context, HealthCheckReceiver::class.java).setAction(ACTION_TIMEOUT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    fun cancelProbeTimeout() {
        PendingIntent.getBroadcast(
            context,
            REQUEST_TIMEOUT,
            Intent(context, HealthCheckReceiver::class.java).setAction(ACTION_TIMEOUT),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    private fun dailyIntent(flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        REQUEST_DAILY,
        Intent(context, HealthCheckReceiver::class.java).setAction(ACTION_RUN),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val TAG = "HealthCheck"

        const val ACTION_RUN = "io.github.ryoko15.shukkinalarm.HEALTH_RUN"
        const val ACTION_PROBE = "io.github.ryoko15.shukkinalarm.HEALTH_PROBE"
        const val ACTION_TIMEOUT = "io.github.ryoko15.shukkinalarm.HEALTH_TIMEOUT"

        private const val REQUEST_DAILY = 90_001
        private const val REQUEST_PROBE = 90_002
        private const val REQUEST_TIMEOUT = 90_003

        private const val PROBE_DELAY_MILLIS = 10_000L
        private const val TIMEOUT_MILLIS = 120_000L

        private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

        /** The next occurrence of the configured time, strictly in the future. */
        fun nextRunAt(now: LocalDateTime, config: HealthCheckSettings): LocalDateTime {
            val time = parseTime(config.time) ?: LocalTime.of(15, 0)
            val today = now.toLocalDate().atTime(time)
            return if (today.isAfter(now)) today else today.plusDays(1)
        }

        fun parseTime(value: String): LocalTime? =
            runCatching { LocalTime.parse(value, FORMATTER) }.getOrNull()

        fun formatTime(time: LocalTime): String = time.format(FORMATTER)
    }
}
