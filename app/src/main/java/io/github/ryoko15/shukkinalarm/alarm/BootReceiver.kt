package io.github.ryoko15.shukkinalarm.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.ryoko15.shukkinalarm.health.HealthCheckScheduler
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The system drops every alarm on reboot, so re-arm the ones still in the future.
 * Also runs after the app is updated, which likewise clears them.
 *
 * An OS update arrives as exactly this broadcast, which makes it the right place
 * to put the daily self-test back - the update that breaks alarms is the same
 * event that would otherwise quietly cancel the check meant to catch it.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) {
            return
        }
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AlarmScheduler(appContext).restore()
                HealthCheckScheduler(appContext).scheduleNext()
                AlarmWidgetProvider.update(appContext)
            } catch (e: Exception) {
                Log.e("BootReceiver", "failed to restore alarms", e)
            } finally {
                pending.finish()
            }
        }
    }
}
