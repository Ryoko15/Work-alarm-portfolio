package io.github.ryoko15.shukkinalarm.alarm

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock

/**
 * The "show" action every `setAlarmClock()` call in this app hands to the system.
 *
 * `AlarmManager` tracks one "next alarm clock" for the whole device - whichever
 * app's `setAlarmClock()` fires soonest - and that app's PendingIntent is what
 * the status bar icon, the lock screen's next-alarm line, and launchers'
 * "next alarm" widgets all open when tapped. This app's bedtime and wake
 * alarms are routinely the earliest of the day, so if that PendingIntent
 * pointed at this app, it would take over those system-wide indicators and
 * open this app instead of the user's actual clock app the moment an alarm is
 * armed.
 *
 * Pointing at the standard `ACTION_SHOW_ALARMS` intent instead keeps the alarm
 * itself exactly as reliable - still `setAlarmClock`, still Doze-exempt, still
 * visible in those indicators - while leaving the tap target as whatever app
 * the system resolves that action to, which is never this app since it does
 * not declare a handler for it.
 */
internal fun stockClockShowIntent(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(AlarmClock.ACTION_SHOW_ALARMS),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)
