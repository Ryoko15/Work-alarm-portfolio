package io.github.ryoko15.shukkinalarm

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ryoko15.shukkinalarm.ui.HomeScreen
import io.github.ryoko15.shukkinalarm.ui.MainViewModel
import io.github.ryoko15.shukkinalarm.ui.PermissionStatus
import io.github.ryoko15.shukkinalarm.ui.SettingsScreen
import io.github.ryoko15.shukkinalarm.ui.SoundPreview
import io.github.ryoko15.shukkinalarm.ui.theme.ShukkinAlarmTheme
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    /** A screen asked for from outside the app - the widget's settings button. */
    private val requestedScreen = mutableStateOf<Screen?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only on a fresh start: after a rotation the intent is still the one
        // that opened settings, and replaying it would pull the user back there.
        if (savedInstanceState == null) requestedScreen.value = screenFor(intent)
        setContent {
            ShukkinAlarmTheme {
                AppRoot(
                    viewModel = viewModel,
                    requestedScreen = requestedScreen.value,
                    onScreenRequestHandled = { requestedScreen.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        screenFor(intent)?.let { requestedScreen.value = it }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume()
    }

    override fun onStop() {
        super.onStop()
        SoundPreview.stop()
    }

    companion object {
        private const val ACTION_OPEN_SETTINGS = "io.github.ryoko15.shukkinalarm.OPEN_SETTINGS"

        /**
         * Opens straight onto the settings screen. It has its own action, so its
         * PendingIntent never merges with a plain "open the app" one - extras
         * alone would not keep them apart.
         */
        fun settingsIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(ACTION_OPEN_SETTINGS)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        private fun screenFor(intent: Intent?): Screen? =
            if (intent?.action == ACTION_OPEN_SETTINGS) Screen.SETTINGS else null
    }
}

private enum class Screen { HOME, SETTINGS }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(
    viewModel: MainViewModel,
    requestedScreen: Screen?,
    onScreenRequestHandled: () -> Unit,
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val placeResults by viewModel.placeResults.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val health by viewModel.health.collectAsStateWithLifecycle()
    val duty by viewModel.duty.collectAsStateWithLifecycle()

    var screen by remember { mutableStateOf(Screen.HOME) }
    var permissions by remember { mutableStateOf(readPermissions(context)) }
    val snackbar = remember { SnackbarHostState() }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { permissions = readPermissions(context) }

    // Ask once on first launch; without it the ringing screen never appears.
    LaunchedEffect(Unit) {
        if (!permissions.notifications) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    LaunchedEffect(screen) {
        permissions = readPermissions(context)
    }

    LaunchedEffect(requestedScreen) {
        if (requestedScreen != null) {
            screen = requestedScreen
            onScreenRequestHandled()
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (screen == Screen.HOME) "出勤アラーム" else "設定")
                },
                actions = {
                    if (screen == Screen.HOME) {
                        TextButton(onClick = { screen = Screen.SETTINGS }) { Text("設定") }
                    } else {
                        TextButton(onClick = {
                            SoundPreview.stop()
                            screen = Screen.HOME
                        }) { Text("完了") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            val current = state
            if (current == null) {
                Text("読み込み中…", modifier = Modifier.padding(16.dp))
            } else {
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        state = current,
                        duty = duty,
                        onFetchShift = viewModel::fetchShift,
                        onSelectTime = viewModel::selectTime,
                        onSelectCargo = viewModel::selectCargo,
                        onShiftDay = viewModel::shiftDay,
                        onArm = viewModel::armAlarms,
                        onCancelOne = viewModel::cancelOne,
                        onCancelAll = viewModel::cancelAll,
                        onOpenSettings = { screen = Screen.SETTINGS },
                        onOpenSoundSettings = {
                            context.startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
                        },
                    )

                    Screen.SETTINGS -> SettingsScreen(
                        settings = current.settings,
                        permissions = permissions,
                        health = health,
                        placeResults = placeResults,
                        searching = searching,
                        canPinWidget = canPinWidget(context),
                        onUpdate = viewModel::updateSettings,
                        onSearchPlaces = viewModel::searchPlaces,
                        onSelectPlace = viewModel::selectPlace,
                        onClearPlaceResults = viewModel::clearPlaceResults,
                        onRequestNotifications = {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onOpenFullScreenIntentSettings = {
                            context.startActivity(fullScreenIntentSettings(context))
                        },
                        onOpenExactAlarmSettings = {
                            context.startActivity(exactAlarmSettings(context))
                        },
                        onOpenBatterySettings = {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            )
                        },
                        onRunHealthCheck = viewModel::runHealthCheckNow,
                        onPinWidget = { requestPinWidget(context) },
                    )
                }
            }
        }
    }

}

private fun readPermissions(context: Context): PermissionStatus {
    val notificationManager = context.getSystemService(NotificationManager::class.java)
    val alarmManager = context.getSystemService(AlarmManager::class.java)
    val powerManager = context.getSystemService(PowerManager::class.java)
    return PermissionStatus(
        notifications = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED,
        // The full-screen intent gate only exists from Android 14 onwards.
        fullScreenIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            notificationManager.canUseFullScreenIntent()
        } else {
            true
        },
        exactAlarm = alarmManager.canScheduleExactAlarms(),
        ignoringBatteryOptimizations =
            powerManager.isIgnoringBatteryOptimizations(context.packageName),
    )
}

/**
 * Ask the launcher to drop the widget on the home screen.
 *
 * Pixel Launcher supports this; others may not, which is why the caller checks
 * [canPinWidget] first and falls back to telling the user to do it by hand.
 */
private fun requestPinWidget(context: Context) {
    val manager = context.getSystemService(AppWidgetManager::class.java) ?: return
    manager.requestPinAppWidget(
        ComponentName(context, AlarmWidgetProvider::class.java),
        null,
        null,
    )
}

private fun canPinWidget(context: Context): Boolean =
    context.getSystemService(AppWidgetManager::class.java)?.isRequestPinAppWidgetSupported == true

private fun fullScreenIntentSettings(context: Context): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
            .setData(Uri.fromParts("package", context.packageName, null))
    } else {
        appDetailsSettings(context)
    }

private fun exactAlarmSettings(context: Context): Intent =
    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        .setData(Uri.fromParts("package", context.packageName, null))

private fun appDetailsSettings(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.fromParts("package", context.packageName, null))
