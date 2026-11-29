package io.github.ryoko15.shukkinalarm.alarm

import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Which alarm is ringing right now, if any.
 *
 * [AlarmService] and [AlarmActivity] live in the same process, so this is all the
 * coupling they need: the service owns the sound, the activity just watches this
 * and closes itself when the value goes back to null.
 */
object RingingState {

    private val _current = MutableStateFlow<ScheduledAlarm?>(null)
    val current: StateFlow<ScheduledAlarm?> = _current

    fun set(alarm: ScheduledAlarm?) {
        _current.value = alarm
    }
}
