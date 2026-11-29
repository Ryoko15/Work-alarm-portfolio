package io.github.ryoko15.shukkinalarm.home

import android.content.Context
import io.github.ryoko15.shukkinalarm.alarm.AlarmScheduler
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.domain.ArmResult
import io.github.ryoko15.shukkinalarm.domain.ShiftPlanner
import io.github.ryoko15.shukkinalarm.health.HealthChecker
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * The home screen's operations, shared by the app and the widget.
 *
 * Both are views over [SettingsStore], and every change goes through here, so
 * tapping a chip on the widget and tapping it in the app are the same act with
 * the same side effects: the stored selection changes and the widget redraws.
 */
class HomeActions(context: Context) {

    private val context = context.applicationContext
    private val store = SettingsStore.get(this.context)
    private val scheduler = AlarmScheduler(this.context)

    suspend fun selectTime(time: LocalTime) =
        updateSettings { ShiftPlanner.selectTime(it, time) }

    suspend fun selectCargo(id: Int) =
        updateSettings { ShiftPlanner.selectCargo(it, id) }

    suspend fun shiftDay(delta: Int) =
        updateSettings { ShiftPlanner.shiftDay(LocalDateTime.now(), it, delta) }

    /**
     * Cancel whatever is armed and arm the current selection instead.
     *
     * Replacing rather than adding is the whole reason alarms cannot pile up.
     * The plan is worked out again here rather than taken from whatever a screen
     * last drew - a widget can be half an hour stale by the time it is tapped.
     * When nothing is armable the armed list is left alone: an empty replace
     * would cancel tomorrow's alarms on a mistaken tap.
     */
    suspend fun arm(): ArmResult {
        val plan = ShiftPlanner.resolve(LocalDateTime.now(), store.getSettings()).plan
        val armable = plan.armable.map(AlarmScheduler::toScheduled)
        if (armable.isNotEmpty()) scheduler.replaceAll(armable)
        return ArmResult(
            armed = armable.size,
            skipped = plan.skipped.size,
            volume = HealthChecker.readAlarmVolume(context),
        )
    }

    suspend fun cancelAll() = scheduler.cancelAll()

    suspend fun cancelOne(id: Int) = scheduler.cancel(id)

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        store.updateSettings(transform)
        AlarmWidgetProvider.update(context)
    }
}
