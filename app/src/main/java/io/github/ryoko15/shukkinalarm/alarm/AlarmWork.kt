package io.github.ryoko15.shukkinalarm.alarm

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * A process-lifetime scope for the writes that must finish even as the service
 * is shutting down.
 *
 * [AlarmService] stops itself the instant an alarm is dismissed or snoozed, and
 * its own scope dies with onDestroy. Snoozing from that scope would race the
 * teardown and could leave the alarm re-armed with nothing recorded, or not
 * re-armed at all.
 */
internal object AlarmWork {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }
}
