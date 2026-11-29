package io.github.ryoko15.shukkinalarm.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.domain.PlannedAlarm
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Owns every alarm this app has armed with the system.
 *
 * The rule that keeps alarms from piling up is here and nowhere else: arming a
 * new set always cancels the previous one first ([replaceAll]), so at most one
 * day's worth of alarms exists at any moment. The persisted list in
 * [SettingsStore] is the record of what is armed, and it is what [cancelAll],
 * [restore] and [pruneExpired] work from.
 */
class AlarmScheduler(private val context: Context) {

    private val alarmManager: AlarmManager =
        context.getSystemService(AlarmManager::class.java)
    private val store = SettingsStore.get(context)

    /** Cancel whatever is armed, then arm [alarms]. The only way to add alarms. */
    suspend fun replaceAll(alarms: List<ScheduledAlarm>) {
        cancelAll()
        val sorted = alarms.sortedBy { it.triggerAtEpochMillis }
        sorted.forEach { arm(it) }
        store.setScheduled(sorted)
        AlarmWidgetProvider.update(context)
    }

    suspend fun cancelAll() {
        store.getScheduled().forEach { disarm(it.id) }
        store.setScheduled(emptyList())
        AlarmWidgetProvider.update(context)
    }

    suspend fun cancel(id: Int) {
        disarm(id)
        store.updateScheduled { list -> list.filterNot { it.id == id } }
        AlarmWidgetProvider.update(context)
    }

    /**
     * Re-arm after a reboot. The system forgets alarms across a restart, but our
     * own list survives, so anything still in the future goes back in.
     */
    suspend fun restore() {
        val now = System.currentTimeMillis()
        val (future, past) = store.getScheduled().partition { it.triggerAtEpochMillis > now }
        future.forEach { arm(it) }
        if (past.isNotEmpty()) store.setScheduled(future)
    }

    /**
     * Make the stored list and the system agree, and report the truth.
     *
     * Drops alarms whose time came and went without them ringing (the phone was
     * off), and re-arms any future alarm the system does not actually hold - a
     * restored backup or a missed boot broadcast would otherwise leave the home
     * screen claiming alarms that will never sound.
     */
    suspend fun reconcile() {
        val now = System.currentTimeMillis()
        val future = store.getScheduled().filter { it.triggerAtEpochMillis > now }
        future.filterNot { isArmed(it.id) }.forEach { arm(it) }
        store.setScheduled(future)
        AlarmWidgetProvider.update(context)
    }

    private fun isArmed(id: Int): Boolean = PendingIntent.getBroadcast(
        context,
        id,
        Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE),
        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) != null

    /** Re-arm one alarm a few minutes out, replacing its current entry. */
    suspend fun snooze(alarm: ScheduledAlarm, minutes: Int) {
        val next = alarm.copy(
            triggerAtEpochMillis = System.currentTimeMillis() + minutes * 60_000L,
        )
        arm(next)
        store.updateScheduled { list -> list.map { if (it.id == next.id) next else it } }
    }

    private fun arm(alarm: ScheduledAlarm) {
        val operation = broadcastIntent(alarm, PendingIntent.FLAG_UPDATE_CURRENT)
        val info = AlarmManager.AlarmClockInfo(alarm.triggerAtEpochMillis, stockClockShowIntent(context))
        // setAlarmClock, not setExact: it is exempt from Doze and App Standby and
        // the system surfaces it as a real alarm (status bar icon). This is the
        // API the platform intends for wake-up alarms. The icon's tap target is
        // deliberately not this app - see stockClockShowIntent.
        if (alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAlarmClock(info, operation)
        } else {
            // USE_EXACT_ALARM should make this unreachable on API 33+, but never
            // silently drop an alarm someone's job depends on.
            Log.w(TAG, "exact alarms unavailable; falling back to inexact for id=${alarm.id}")
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                alarm.triggerAtEpochMillis,
                operation,
            )
        }
    }

    private fun disarm(id: Int) {
        // Extras are not part of PendingIntent equality, so the request code plus
        // the same action and component is enough to find and cancel it.
        val existing = PendingIntent.getBroadcast(
            context,
            id,
            Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
    }

    private fun broadcastIntent(alarm: ScheduledAlarm, extraFlags: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmReceiver.ACTION_FIRE)
            .putExtra(ScheduledAlarm.EXTRA_PAYLOAD, SettingsStore.json.encodeToString(alarm))
        return PendingIntent.getBroadcast(
            context,
            alarm.id,
            intent,
            extraFlags or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "AlarmScheduler"

        fun toScheduled(planned: PlannedAlarm): ScheduledAlarm = ScheduledAlarm(
            id = planned.spec.id,
            label = planned.spec.label,
            triggerAtEpochMillis = planned.at.toEpochMillis(),
            sound = planned.spec.sound,
            snoozeMinutes = planned.spec.snoozeMinutes,
        )

        fun LocalDateTime.toEpochMillis(): Long =
            atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}
