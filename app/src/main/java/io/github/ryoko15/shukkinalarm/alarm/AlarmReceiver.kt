package io.github.ryoko15.shukkinalarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm

/**
 * Hands the alarm straight to [AlarmService] and does nothing else.
 *
 * A receiver gets about ten seconds before the system kills it, which is far
 * short of an alarm that rings until someone stops it. No I/O here either - the
 * whole alarm travels in the PendingIntent's extras.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return
        val payload = intent.getStringExtra(ScheduledAlarm.EXTRA_PAYLOAD) ?: return
        context.startForegroundService(
            Intent(context, AlarmService::class.java)
                .setAction(AlarmService.ACTION_START)
                .putExtra(ScheduledAlarm.EXTRA_PAYLOAD, payload),
        )
    }

    companion object {
        const val ACTION_FIRE = "io.github.ryoko15.shukkinalarm.FIRE"
    }
}
