package io.github.ryoko15.shukkinalarm.alarm

import android.app.AlarmManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm

/**
 * スマホの時計アプリなど、ほかのアプリのアラームと鳴る時刻が完全に重なっているかを、
 * 鳴るその瞬間に確かめる。
 *
 * セットした時点では判断しない。あとから時計アプリ側のアラームを消したり時刻を
 * 変えたりしても、鳴る瞬間の状態で決まるので、取りこぼしが起きない。
 *
 * 確かめ方は2つ。どちらも一瞬で終わる読み取りだけなので、鳴らす前にそのまま呼べる。
 * - まだ鳴っていない: システムの「次のアラーム」が、ほかのアプリの同じ分のアラームか
 * - もう鳴り始めた: ほかのアプリがアラーム用の音（USAGE_ALARM）を鳴らしているか
 */
internal object OtherAlarmCheck {

    /** ほかのアプリのアラームが、[alarm] と同じ「分」にこれから鳴る予定か。 */
    fun dueSameMinute(context: Context, alarm: ScheduledAlarm): Boolean {
        val next = context.getSystemService(AlarmManager::class.java).nextAlarmClock ?: return false
        // 表示用の PendingIntent を作ったアプリ＝そのアラームを持つアプリ。
        // このアプリのアラームも同じ仕組みで並ぶので、自分のものは除く。
        val owner = next.showIntent?.creatorPackage ?: return false
        if (owner == context.packageName) return false
        return minuteOf(next.triggerTime) == minuteOf(alarm.triggerAtEpochMillis)
    }

    /**
     * いまアラーム用の音を鳴らしているものの数から、このアプリのぶん [ownPlaying] を
     * 引いた数が1つ以上あるか。ほかのアプリの再生は誰のものかまでは分からないが、
     * 「アラーム用の音かどうか」は読めるので、それで十分に判断できる。
     */
    fun otherIsRinging(context: Context, ownPlaying: Int): Boolean {
        val audio = context.getSystemService(AudioManager::class.java)
        val alarms = runCatching {
            audio.activePlaybackConfigurations.count {
                it.audioAttributes.usage == AudioAttributes.USAGE_ALARM
            }
        }.getOrDefault(0)
        return alarms > ownPlaying
    }

    private fun minuteOf(epochMillis: Long): Long = Math.floorDiv(epochMillis, 60_000L)
}
