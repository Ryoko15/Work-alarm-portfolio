package io.github.ryoko15.shukkinalarm.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import io.github.ryoko15.shukkinalarm.R
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.data.SoundSpec
import java.time.Instant
import java.time.ZoneId

/**
 * Rings one alarm and keeps ringing until it is stopped, snoozed, or reaches its
 * own auto-stop.
 *
 * A foreground service, because that is the only thing the system lets keep
 * playing audio indefinitely from the background. Audio goes out as USAGE_ALARM,
 * so it plays through silent mode and follows the device alarm volume;
 * [SoundSpec.volumePercent] scales underneath that rather than rewriting the
 * system volume setting.
 */
class AlarmService : Service() {

    private val handler = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var current: ScheduledAlarm? = null
    private var fadeTick: Runnable? = null
    private var autoStop: Runnable? = null
    private var clashWatch: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val alarm = intent.getStringExtra(ScheduledAlarm.EXTRA_PAYLOAD)?.let { raw ->
                    runCatching {
                        SettingsStore.json.decodeFromString<ScheduledAlarm>(raw)
                    }.getOrNull()
                }
                when {
                    alarm == null -> stopSelf()
                    // 鳴るその瞬間に、スマホのアラームと重なっていないか確かめる
                    otherAlarmAtSameTime(alarm) -> skip(alarm)
                    else -> start(alarm)
                }
            }

            ACTION_STOP -> finish()

            ACTION_SNOOZE -> snooze(intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 0))

            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start(alarm: ScheduledAlarm) {
        current = alarm
        RingingState.set(alarm)
        // Go foreground immediately; the system allows only a few seconds.
        startForeground(
            NOTIFICATION_ID,
            buildNotification(alarm),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        acquireWakeLock(alarm.sound)
        startSound(alarm.sound)
        startVibration(alarm.sound)
        scheduleAutoStop(alarm.sound)
        postWatchNotification(alarm)
        watchForOtherAlarm(alarm)
    }

    /**
     * ほかのアプリ（スマホの時計アプリなど）のアラームが同じ分に鳴る予定か、もう鳴っているか。
     * 判断はアラームをセットしたときではなく、鳴る瞬間のここで行う。
     */
    private fun otherAlarmAtSameTime(alarm: ScheduledAlarm): Boolean =
        OtherAlarmCheck.dueSameMinute(this, alarm) ||
            OtherAlarmCheck.otherIsRinging(this, ownPlayingCount())

    /** このアプリ自身が鳴らしている音の数（0 か 1）。ほかのアプリの音と見分けるのに使う。 */
    private fun ownPlayingCount(): Int =
        if (runCatching { player?.isPlaying == true }.getOrDefault(false)) 1 else 0

    /**
     * スマホのアラームと重なったので、このアラームは鳴らさずに終わる。
     *
     * startForegroundService で起こされた以上、startForeground は必ず呼ぶ決まりがある
     * （呼ばないとアプリが落とされる）。そこで「鳴らさなかった」お知らせを前面通知として
     * 出し、すぐに前面をやめてお知らせだけを残す。
     */
    private fun skip(alarm: ScheduledAlarm) {
        Log.i(TAG, "another app's alarm rings at the same time; skipping id=${alarm.id}")
        AlarmWork.launch { AlarmScheduler(applicationContext).cancel(alarm.id) }
        val notice = buildSkippedNotification(alarm)
        if (current != null) {
            // 別のアラームを鳴らしている最中。そちらは止めずに、お知らせだけ出す。
            getSystemService(NotificationManager::class.java).notify(SKIPPED_NOTIFICATION_ID, notice)
            return
        }
        startForeground(
            SKIPPED_NOTIFICATION_ID,
            notice,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    /**
     * 鳴り始めてから少しのあいだ、ほかのアプリのアラームが鳴り始めないか見張る。
     * 同じ分のアラームは、どちらが先に届くかがそのときどきで変わるため、
     * こちらが一瞬先に鳴り始めた場合もここで譲る。
     */
    private fun watchForOtherAlarm(alarm: ScheduledAlarm) {
        var checks = 0
        val task = object : Runnable {
            override fun run() {
                if (current?.id != alarm.id) return
                if (OtherAlarmCheck.otherIsRinging(this@AlarmService, ownPlayingCount())) {
                    Log.i(TAG, "another app's alarm started ringing; yielding id=${alarm.id}")
                    getSystemService(NotificationManager::class.java)
                        .notify(SKIPPED_NOTIFICATION_ID, buildSkippedNotification(alarm))
                    finish()
                    return
                }
                checks++
                if (checks < CLASH_WATCH_CHECKS) handler.postDelayed(this, CLASH_WATCH_STEP_MS)
            }
        }
        clashWatch = task
        handler.postDelayed(task, CLASH_WATCH_STEP_MS)
    }

    /** Stop ringing and drop the alarm from the armed list. It is done. */
    private fun finish() {
        val id = current?.id
        stopEverything()
        if (id != null) {
            AlarmWork.launch { AlarmScheduler(applicationContext).cancel(id) }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * [overrideMinutes] はウォッチから押されたときだけ入る。設定でスヌーズが「なし」の
     * アラームも、ウォッチからは止めるか後で鳴らし直すかを選べるようにしている。
     */
    private fun snooze(overrideMinutes: Int = 0) {
        val alarm = current
        val minutes = if (overrideMinutes > 0) overrideMinutes else alarm?.snoozeMinutes ?: 0
        if (alarm == null || minutes <= 0) {
            finish()
            return
        }
        // Snooze re-arms the same id, so the alarm stays on the armed list.
        AlarmWork.launch { AlarmScheduler(applicationContext).snooze(alarm, minutes) }
        stopEverything()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopEverything() {
        fadeTick?.let(handler::removeCallbacks)
        autoStop?.let(handler::removeCallbacks)
        clashWatch?.let(handler::removeCallbacks)
        fadeTick = null
        autoStop = null
        clashWatch = null
        getSystemService(NotificationManager::class.java).cancel(WATCH_NOTIFICATION_ID)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator()?.cancel() }
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        current = null
        RingingState.set(null)
    }

    private fun startSound(spec: SoundSpec) {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        // Never let a deleted file or a revoked URI permission turn into a silent
        // alarm: fall back to the device default, which is always readable.
        val candidates = listOfNotNull(
            spec.uri?.let(Uri::parse),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        )
        for (uri in candidates) {
            val created = runCatching {
                MediaPlayer().apply {
                    setAudioAttributes(attributes)
                    setDataSource(this@AlarmService, uri)
                    isLooping = true
                    prepare()
                }
            }.getOrNull()
            if (created != null) {
                player = created
                applyVolume(created, spec)
                runCatching { created.start() }
                return
            }
            Log.w(TAG, "could not play $uri; trying the next source")
        }
        Log.e(TAG, "no playable alarm sound; vibration only")
    }

    private fun applyVolume(target: MediaPlayer, spec: SoundSpec) {
        val peak = spec.volumePercent.coerceIn(0, 100) / 100f
        if (spec.fadeInSeconds <= 0) {
            runCatching { target.setVolume(peak, peak) }
            return
        }
        val steps = (spec.fadeInSeconds * 1000 / FADE_STEP_MS).coerceAtLeast(1)
        var step = 0
        runCatching { target.setVolume(0f, 0f) }
        val tick = object : Runnable {
            override fun run() {
                if (player !== target) return
                step++
                val level = peak * step / steps
                runCatching { target.setVolume(level, level) }
                if (step < steps) handler.postDelayed(this, FADE_STEP_MS.toLong())
            }
        }
        fadeTick = tick
        handler.postDelayed(tick, FADE_STEP_MS.toLong())
    }

    private fun startVibration(spec: SoundSpec) {
        if (!spec.vibrate) return
        runCatching {
            vibrator()?.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, 0))
        }
    }

    private fun scheduleAutoStop(spec: SoundSpec) {
        if (spec.autoStopSeconds <= 0) return
        val task = Runnable { finish() }
        autoStop = task
        handler.postDelayed(task, spec.autoStopSeconds * 1000L)
    }

    private fun acquireWakeLock(spec: SoundSpec) {
        val timeout = if (spec.autoStopSeconds > 0) {
            spec.autoStopSeconds * 1000L + 5_000L
        } else {
            MAX_RING_MILLIS
        }
        val power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG).apply {
            setReferenceCounted(false)
            acquire(timeout)
        }
    }

    private fun vibrator() = getSystemService(VibratorManager::class.java)?.defaultVibrator

    private fun buildNotification(alarm: ScheduledAlarm): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "アラーム",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "就寝・起床・出発のアラーム"
                // The service plays the sound itself, so the channel stays silent.
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            },
        )

        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(alarm.label)
            .setContentText("タップして止める")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            // This is what puts the stop screen over the lock screen.
            .setFullScreenIntent(AlarmActivity.pendingIntent(this), true)
            .setContentIntent(AlarmActivity.pendingIntent(this))
            .addAction(
                Notification.Action.Builder(
                    null as android.graphics.drawable.Icon?,
                    "停止",
                    servicePendingIntent(ACTION_STOP, 1),
                ).build(),
            )

        if (alarm.snoozeMinutes > 0) {
            builder.addAction(
                Notification.Action.Builder(
                    null as android.graphics.drawable.Icon?,
                    "スヌーズ ${alarm.snoozeMinutes}分",
                    servicePendingIntent(ACTION_SNOOZE, 2),
                ).build(),
            )
        }
        return builder.build()
    }

    /**
     * Pixel Watch などのスマートウォッチに出すための、もう1つの通知。
     *
     * 鳴っている間の前面サービスの通知は「消せない通知（ongoing）」で、スマホから
     * ウォッチへは転送されない。そこで、消せる普通の通知を別に出し、同じ「停止」
     * 「スヌーズ」ボタンを付ける。ウォッチでボタンを押すと、スマホ側で同じ操作が動く。
     * スヌーズは設定で「なし」のアラームにも付ける（そのときは [WATCH_SNOOZE_MINUTES] 分）。
     * 腕の上で止めるしかないと、まだ起き上がれないときに困るため。
     * アラームが止まったら [stopEverything] で消す。
     */
    private fun postWatchNotification(alarm: ScheduledAlarm) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                WATCH_CHANNEL_ID,
                "アラーム（ウォッチ用）",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "スマートウォッチから停止・スヌーズするための通知"
                // 音はサービスが鳴らすので、通知自体は鳴らさない。ウォッチは振動で知らせる。
                setSound(null, null)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            },
        )

        val snoozeMinutes = alarm.snoozeMinutes.takeIf { it > 0 } ?: WATCH_SNOOZE_MINUTES
        val builder = Notification.Builder(this, WATCH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("⏰ ${alarm.label}")
            .setContentText("停止またはスヌーズ")
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setLocalOnly(false)
            .addAction(
                Notification.Action.Builder(
                    null as android.graphics.drawable.Icon?,
                    "停止",
                    servicePendingIntent(ACTION_STOP, 1),
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    null as android.graphics.drawable.Icon?,
                    "スヌーズ ${snoozeMinutes}分",
                    PendingIntent.getService(
                        this,
                        3,
                        Intent(this, AlarmService::class.java)
                            .setAction(ACTION_SNOOZE)
                            .putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    ),
                ).build(),
            )
        runCatching { manager.notify(WATCH_NOTIFICATION_ID, builder.build()) }
    }

    /** スマホのアラームと重なったので鳴らさなかった、というお知らせ。 */
    private fun buildSkippedNotification(alarm: ScheduledAlarm): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                SKIPPED_CHANNEL_ID,
                "鳴らさなかったアラーム",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "スマホのアラームと同じ時刻だったため鳴らさなかったときのお知らせ"
            },
        )
        val time = Instant.ofEpochMilli(alarm.triggerAtEpochMillis).atZone(ZoneId.systemDefault())
        return Notification.Builder(this, SKIPPED_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("「${alarm.label}」は鳴らしませんでした")
            .setContentText(
                "%02d:%02d はスマホのアラームと同じ時刻だったため".format(time.hour, time.minute),
            )
            .setAutoCancel(true)
            .build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent =
        PendingIntent.getService(
            this,
            requestCode,
            Intent(this, AlarmService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "io.github.ryoko15.shukkinalarm.RING"
        const val ACTION_STOP = "io.github.ryoko15.shukkinalarm.RING_STOP"
        const val ACTION_SNOOZE = "io.github.ryoko15.shukkinalarm.RING_SNOOZE"
        private const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"

        /** 設定でスヌーズが「なし」のアラームを、ウォッチからスヌーズしたときの分数。 */
        private const val WATCH_SNOOZE_MINUTES = 5

        private const val TAG = "AlarmService"
        private const val CHANNEL_ID = "alarm"
        private const val NOTIFICATION_ID = 1001
        private const val WATCH_CHANNEL_ID = "alarm_watch"
        private const val WATCH_NOTIFICATION_ID = 1002
        private const val SKIPPED_CHANNEL_ID = "alarm_skipped"
        private const val SKIPPED_NOTIFICATION_ID = 1003

        // 鳴り始めてから 0.5秒ごとに 20回（10秒間）、ほかのアラームが鳴り始めないか見る
        private const val CLASH_WATCH_STEP_MS = 500L
        private const val CLASH_WATCH_CHECKS = 20
        private const val FADE_STEP_MS = 100
        private const val MAX_RING_MILLIS = 15 * 60 * 1000L
        private const val WAKE_LOCK_TAG = "ShukkinAlarm:ringing"
        private val VIBRATION_PATTERN = longArrayOf(0, 800, 600)

        fun stop(context: Context) {
            context.startService(Intent(context, AlarmService::class.java).setAction(ACTION_STOP))
        }

        fun snooze(context: Context) {
            context.startService(Intent(context, AlarmService::class.java).setAction(ACTION_SNOOZE))
        }
    }
}
