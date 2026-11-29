package io.github.ryoko15.shukkinalarm.data

import kotlinx.serialization.Serializable

/**
 * An alarm that is currently armed with the system.
 *
 * Deliberately self-contained: everything needed to ring it is carried here and
 * in the PendingIntent, so firing never has to recompute a schedule or re-read
 * settings. A broadcast receiver has ~10 seconds and no business doing I/O.
 */
@Serializable
data class ScheduledAlarm(
    val id: Int,
    val label: String,
    val triggerAtEpochMillis: Long,
    val sound: SoundSpec,
    val snoozeMinutes: Int,
) {
    companion object {
        const val EXTRA_PAYLOAD = "io.github.ryoko15.shukkinalarm.PAYLOAD"
    }
}
