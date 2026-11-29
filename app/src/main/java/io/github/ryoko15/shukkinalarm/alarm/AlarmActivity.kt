package io.github.ryoko15.shukkinalarm.alarm

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ryoko15.shukkinalarm.ui.theme.ShukkinAlarmTheme
import java.time.Instant
import java.time.ZoneId

/**
 * The screen that appears over the lock screen while an alarm is ringing.
 *
 * It is reached through the service notification's full-screen intent, and it
 * owns no state of its own: it mirrors [RingingState] and closes itself the
 * moment the service stops, whether that was from this screen, the notification
 * action, or the alarm's own auto-stop.
 */
class AlarmActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Show over the lock screen and wake the display. Deliberately no
        // requestDismissKeyguard: stopping an alarm should not need a PIN.
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        // Back must not dismiss a ringing alarm - stopping is an explicit act.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })

        setContent {
            ShukkinAlarmTheme {
                val ringing by RingingState.current.collectAsStateWithLifecycle()
                LaunchedEffect(ringing) {
                    if (ringing == null) finish()
                }
                Surface(modifier = Modifier.fillMaxSize()) {
                    RingingScreen(
                        label = ringing?.label.orEmpty(),
                        time = ringing?.triggerAtEpochMillis?.let(::formatClock).orEmpty(),
                        snoozeMinutes = ringing?.snoozeMinutes ?: 0,
                        onStop = { AlarmService.stop(this@AlarmActivity) },
                        onSnooze = { AlarmService.snooze(this@AlarmActivity) },
                    )
                }
            }
        }
    }

    private fun formatClock(epochMillis: Long): String {
        val time = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
        return "%02d:%02d".format(time.hour, time.minute)
    }

    companion object {
        fun pendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

@Composable
private fun RingingScreen(
    label: String,
    time: String,
    snoozeMinutes: Int,
    onStop: () -> Unit,
    onSnooze: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(PaddingValues(24.dp)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = time,
            fontSize = 72.sp,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = label,
            fontSize = 32.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(56.dp))
        Button(
            onClick = onStop,
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
            ),
        ) {
            Text("停止", fontSize = 28.sp)
        }
        if (snoozeMinutes > 0) {
            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = onSnooze,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                Text("スヌーズ ${snoozeMinutes}分", fontSize = 20.sp)
            }
        }
    }
}
