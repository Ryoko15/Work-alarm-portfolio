package io.github.ryoko15.shukkinalarm.health

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider

/**
 * Reads the current state of everything an alarm needs in order to ring.
 *
 * Everything here is a cheap synchronous read, so it is safe to call from a
 * broadcast receiver. The expensive half of the self-test - actually firing an
 * alarm - lives in [HealthCheckScheduler].
 */
object HealthChecker {

    /** Must match the channel [io.github.ryoko15.shukkinalarm.alarm.AlarmService] rings on. */
    const val ALARM_CHANNEL_ID = "alarm"

    fun inspect(context: Context): HealthReport {
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val powerManager = context.getSystemService(PowerManager::class.java)

        val channel = notificationManager.getNotificationChannel(ALARM_CHANNEL_ID)
        return HealthReport(
            checkedAtEpochMillis = System.currentTimeMillis(),
            notificationsPermitted = context.checkSelfPermission(
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED,
            notificationsEnabled = notificationManager.areNotificationsEnabled(),
            // A channel that does not exist yet has never been turned off, so it
            // is not a problem - the service creates it the first time it rings.
            alarmChannelEnabled = channel == null ||
                channel.importance != NotificationManager.IMPORTANCE_NONE,
            fullScreenIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                notificationManager.canUseFullScreenIntent()
            } else {
                true
            },
            exactAlarm = alarmManager.canScheduleExactAlarms(),
            ignoringBatteryOptimizations =
                powerManager.isIgnoringBatteryOptimizations(context.packageName),
            probeDelivered = null,
            alarmVolume = readAlarmVolume(context),
        )
    }

    /** Read only. The app never sets the system volume; see [AlarmVolumeLevel]. */
    fun readAlarmVolume(context: Context): AlarmVolumeLevel {
        val audio = context.getSystemService(AudioManager::class.java)
        return AlarmVolumeLevel(
            current = audio.getStreamVolume(AudioManager.STREAM_ALARM),
            min = audio.getStreamMinVolume(AudioManager.STREAM_ALARM),
            max = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM),
        )
    }

    suspend fun save(context: Context, report: HealthReport) {
        SettingsStore.get(context).setHealthReport(report)
        AlarmWidgetProvider.update(context)
    }

    suspend fun latest(context: Context): HealthReport? =
        SettingsStore.get(context).getHealthReport()
}
