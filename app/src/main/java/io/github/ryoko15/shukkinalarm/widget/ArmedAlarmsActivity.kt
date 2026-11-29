package io.github.ryoko15.shukkinalarm.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import io.github.ryoko15.shukkinalarm.domain.WakeTimeCalculator
import io.github.ryoko15.shukkinalarm.home.HomeActions
import io.github.ryoko15.shukkinalarm.ui.theme.ShukkinAlarmTheme
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The widget's "セット中のアラーム" tap target: every armed alarm, scrollable,
 * so all of them can be checked (and individually cancelled) without opening
 * the app.
 *
 * The widget itself shows only a one-line summary (count and next alarm);
 * this is where the rows live. The list was briefly a
 * RemoteViewsService-backed ListView instead, which on a widget the app
 * itself rarely opens turned out to freeze the whole widget for days (see
 * AlarmWidgetProvider's doc comment). This sidesteps both: a normal
 * translucent Activity in its own task, same as ShiftTimePickerActivity,
 * with nothing running in the background to get stuck.
 */
class ArmedAlarmsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val today = LocalDate.now()

        setContent {
            ShukkinAlarmTheme {
                var upcoming by remember { mutableStateOf<List<ScheduledAlarm>?>(null) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    upcoming = WidgetSnapshot.load(applicationContext).upcoming
                }

                AlertDialog(
                    onDismissRequest = ::finish,
                    confirmButton = {
                        TextButton(onClick = ::finish) { Text("閉じる") }
                    },
                    title = {
                        val count = upcoming?.size
                        Text(if (count == null || count == 0) "セット中のアラーム" else "セット中のアラーム（${count}本）")
                    },
                    text = {
                        ArmedAlarmsBody(
                            upcoming = upcoming,
                            today = today,
                            onCancel = { id ->
                                scope.launch {
                                    HomeActions(applicationContext).cancelOne(id)
                                    // The widget redraws on its own (AlarmScheduler.cancel
                                    // does that); this dialog reloads separately so the row
                                    // disappears here too, without waiting to reopen it.
                                    upcoming = WidgetSnapshot.load(applicationContext).upcoming
                                }
                            },
                        )
                    },
                )
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, ArmedAlarmsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

@Composable
private fun ArmedAlarmsBody(
    upcoming: List<ScheduledAlarm>?,
    today: LocalDate,
    onCancel: (Int) -> Unit,
) {
    when {
        upcoming == null -> Box(
            modifier = Modifier.fillMaxWidth().height(80.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        upcoming.isEmpty() -> Text("アラームはセットされていません。")
        else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
            itemsIndexed(upcoming, key = { _, alarm -> alarm.id }) { index, alarm ->
                if (index > 0) HorizontalDivider()
                ArmedAlarmRow(alarm, today, onCancel = { onCancel(alarm.id) })
            }
        }
    }
}

@Composable
private fun ArmedAlarmRow(alarm: ScheduledAlarm, today: LocalDate, onCancel: () -> Unit) {
    val at = remember(alarm.triggerAtEpochMillis) {
        Instant.ofEpochMilli(alarm.triggerAtEpochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime()
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(WakeTimeCalculator.formatTime(at), fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(alarm.label, maxLines = 1)
            Text(
                WakeTimeCalculator.formatDay(at.toLocalDate(), today),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onCancel) {
            Text("✕", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
