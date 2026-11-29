package io.github.ryoko15.shukkinalarm.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.util.Log
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.weather.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The home-screen widget: the app's home screen, usable without opening it.
 *
 * Built on RemoteViews rather than Glance. Glance would run every tap through
 * its own session machinery; plain RemoteViews keep a chip tap to one broadcast
 * and one redraw, and add no dependency. Taps are handled by
 * [WidgetActionReceiver]; drawing is [WidgetRenderer].
 *
 * The armed-alarm list was briefly backed by a RemoteViewsService so it could
 * scroll to show every alarm; reverted after it froze the whole widget for
 * days on a device that rarely opens the app - the collection service's
 * connection could sit unfulfilled while the process was idle, and nothing
 * here ever hears about that, so a plain, self-contained RemoteViews stays
 * the design: nothing external to wait on, nothing to get stuck.
 */
class AlarmWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // The periodic update is the only thing that runs while the app stays
        // closed, so it also keeps the widget's forecast from going stale.
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                update(appContext)
                val location = SettingsStore.get(appContext).getSettings().weatherLocation
                WeatherRepository(appContext).refreshIfStale(location, WEATHER_MAX_AGE_MILLIS)
            } catch (e: Exception) {
                Log.e(TAG, "widget update failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AlarmWidget"
        private const val WEATHER_MAX_AGE_MILLIS = 60 * 60 * 1000L

        /**
         * Redraw every placed widget from what is stored. Call after changing
         * anything it shows; suspend so a receiver can finish the redraw before
         * it lets the process go. The launcher picks the full or compact
         * layout by size on its own (see WidgetRenderer.render).
         */
        suspend fun update(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, AlarmWidgetProvider::class.java),
            )
            if (ids.isEmpty()) return
            manager.updateAppWidget(ids, WidgetRenderer.render(appContext, WidgetSnapshot.load(appContext)))
        }
    }
}
