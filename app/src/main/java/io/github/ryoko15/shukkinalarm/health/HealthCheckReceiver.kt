package io.github.ryoko15.shukkinalarm.health

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Drives the three stages of the daily self-test.
 *
 * The stages are separate broadcasts rather than one long-running task because a
 * receiver gets roughly ten seconds before the system kills it, and the probe
 * deliberately takes longer than that - waiting inline would test nothing except
 * our own ability to sleep.
 */
class HealthCheckReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    HealthCheckScheduler.ACTION_RUN -> run(appContext)
                    HealthCheckScheduler.ACTION_PROBE -> onProbeDelivered(appContext)
                    HealthCheckScheduler.ACTION_TIMEOUT -> onProbeTimedOut(appContext)
                }
            } catch (e: Exception) {
                Log.e(TAG, "health check stage $action failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    /** Stage 1: read the static state, then fire a real alarm at ourselves. */
    private suspend fun run(context: Context) {
        val scheduler = HealthCheckScheduler(context)
        // Tomorrow's run is armed first, so a crash later in the check cannot
        // silently end the daily cycle.
        scheduler.scheduleNext()

        if (!SettingsStore.get(context).getSettings().healthCheck.enabled) return

        HealthChecker.save(context, HealthChecker.inspect(context))
        scheduler.startProbe()
    }

    /** Stage 2: the probe arrived, so the delivery path works. */
    private suspend fun onProbeDelivered(context: Context) {
        HealthCheckScheduler(context).cancelProbeTimeout()
        val report = HealthChecker.latest(context) ?: HealthChecker.inspect(context)
        val settled = report.copy(probeDelivered = true)
        HealthChecker.save(context, settled)
        HealthNotifier.publish(context, settled)
    }

    /** Stage 3: it never arrived. That is the failure this whole thing exists for. */
    private suspend fun onProbeTimedOut(context: Context) {
        val report = HealthChecker.latest(context) ?: return
        if (report.probeDelivered != null) return // already settled by the probe
        val settled = report.copy(probeDelivered = false)
        HealthChecker.save(context, settled)
        HealthNotifier.publish(context, settled)
    }

    companion object {
        private const val TAG = "HealthCheck"
    }
}
