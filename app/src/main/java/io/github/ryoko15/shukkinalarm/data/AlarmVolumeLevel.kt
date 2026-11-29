package io.github.ryoko15.shukkinalarm.data

import kotlinx.serialization.Serializable

/**
 * The device's alarm volume at one moment.
 *
 * The app never writes this setting - [SoundSpec.volumePercent] only scales
 * underneath it - so a low value here always comes from outside the app. The
 * usual culprit is the volume keys: pressed while an alarm or a sound preview is
 * playing, they move the alarm slider rather than the media one, and it stays
 * where they left it. Nothing announces that, so it is read and shown instead.
 */
@Serializable
data class AlarmVolumeLevel(
    val current: Int,
    val min: Int,
    val max: Int,
) {
    /** At the floor: silent, or so quiet it will not wake anyone. */
    val isAtMinimum: Boolean get() = current <= min

    /** Below half. Audible when awake, not something to trust to wake you. */
    val isLow: Boolean get() = max > 0 && current * 2 < max

    val needsAttention: Boolean get() = isAtMinimum || isLow

    /** "3/7", the way the step count reads on the device's own slider. */
    val label: String get() = "$current/$max"
}
