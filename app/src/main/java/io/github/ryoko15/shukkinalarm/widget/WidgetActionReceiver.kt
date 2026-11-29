package io.github.ryoko15.shukkinalarm.widget

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.home.HomeActions
import io.github.ryoko15.shukkinalarm.portal.FetchShiftWorker
import io.github.ryoko15.shukkinalarm.weather.WeatherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Carries out a tap on one of the widget's controls.
 *
 * Separate from [AlarmWidgetProvider] because that receiver has to be exported
 * for the launcher, and an exported receiver that arms alarms would let any app
 * on the phone arm them. This one is not exported; only our own PendingIntents
 * reach it.
 */
class WidgetActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val data = intent.data ?: return
        val command = data.authority ?: return
        val arg = data.lastPathSegment
        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                run(appContext, command, arg)
            } catch (e: Exception) {
                Log.e(TAG, "widget command $command failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun run(context: Context, command: String, arg: String?) {
        val actions = HomeActions(context)
        when (command) {
            CMD_CARGO -> arg?.toIntOrNull()?.let { actions.selectCargo(it) }
            CMD_DAY -> arg?.toIntOrNull()?.let { actions.shiftDay(it) }
            // The widget redraws with the armed list either way; the toast is
            // for what a redraw cannot say - skipped alarms, a turned-down volume.
            CMD_ARM -> toast(context, actions.arm().message)
            CMD_WEATHER -> refreshWeather(context)
            CMD_CANCEL -> arg?.toIntOrNull()?.let { cancelOne(context, actions, it) }
            // The network work runs in WorkManager; this only queues it and shows
            // 取得中… right away. The result, and what auto-arm did, arrives as a toast.
            CMD_FETCH -> {
                FetchShiftWorker.enqueue(context, toast = true)
                AlarmWidgetProvider.update(context)
            }
        }
    }

    /** The label is read before cancelling, since cancelling is what removes it. */
    private suspend fun cancelOne(context: Context, actions: HomeActions, id: Int) {
        val label = SettingsStore.get(context).getScheduled().firstOrNull { it.id == id }?.label
        actions.cancelOne(id)
        if (label != null) toast(context, "「$label」を取り消しました")
    }

    private suspend fun refreshWeather(context: Context) {
        val location = SettingsStore.get(context).getSettings().weatherLocation
        if (!location.isConfigured) {
            toast(context, "天気の地点が未設定です。設定で登録してください")
            return
        }
        // Success shows as the redrawn forecast and its new fetch time.
        if (WeatherRepository(context).refresh(location).isFailure) {
            toast(context, "天気を取得できませんでした")
        }
    }

    private suspend fun toast(context: Context, text: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG = "WidgetAction"
        private const val ACTION = "io.github.ryoko15.shukkinalarm.WIDGET_COMMAND"
        private const val SCHEME = "shukkin-widget"

        const val CMD_CARGO = "cargo"
        const val CMD_DAY = "day"
        const val CMD_ARM = "arm"
        const val CMD_WEATHER = "weather"
        const val CMD_CANCEL = "cancel"
        const val CMD_FETCH = "fetch"

        /**
         * One PendingIntent per command and argument. The command rides in the
         * data URI rather than in extras because extras are not part of a
         * PendingIntent's identity: with extras every chip would share a single
         * PendingIntent, and each would do whatever the last one drawn does.
         */
        fun pendingIntent(context: Context, command: String, arg: String? = null): PendingIntent {
            val uri = Uri.Builder()
                .scheme(SCHEME)
                .authority(command)
                .apply { if (arg != null) appendPath(arg) }
                .build()
            return PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, WidgetActionReceiver::class.java).setAction(ACTION).setData(uri),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
