package io.github.ryoko15.shukkinalarm.health

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import io.github.ryoko15.shukkinalarm.MainActivity
import io.github.ryoko15.shukkinalarm.R
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.SettingsStore

/**
 * Reports the self-test result.
 *
 * Two channels, because the two outcomes deserve very different treatment: the
 * daily "it works" is a quiet reassurance the user can swipe away without
 * thinking, while "it will not ring" needs to interrupt. Splitting them also
 * lets the user silence the reassurance without losing the warning.
 */
object HealthNotifier {

    private const val CHANNEL_OK = "health_ok"
    private const val CHANNEL_WARN = "health_warning"
    private const val NOTIFICATION_ID = 4801

    suspend fun publish(context: Context, report: HealthReport) {
        val settings = SettingsStore.get(context).getSettings().healthCheck
        if (report.isHealthy && !settings.notifyWhenHealthy) return
        notify(context, report)
    }

    fun notify(context: Context, report: HealthReport) {
        val manager = context.getSystemService(NotificationManager::class.java)
        ensureChannels(manager)

        val healthy = report.isHealthy
        val body = if (healthy) {
            buildString {
                append("テストアラームが正常に発火しました。")
                report.advisories.forEach { append("\n注意: ${it.title}") }
            }
        } else {
            report.blockers.joinToString("\n") { "・${it.title}" }
                .ifBlank { "原因を特定できませんでした。アプリを開いて確認してください。" }
        }

        val notification = Notification.Builder(
            context,
            if (healthy) CHANNEL_OK else CHANNEL_WARN,
        )
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(if (healthy) "✅ ${report.summary}" else "⚠ ${report.summary}")
            .setContentText(body.lineSequence().first())
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()

        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannels(manager: NotificationManager) {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_OK,
                "動作確認（正常）",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "毎日の自己診断で問題がなかったときの通知" },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_WARN,
                "動作確認（警告）",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "アラームが鳴らない状態を検知したときの警告" },
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
