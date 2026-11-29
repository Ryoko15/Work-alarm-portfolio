package io.github.ryoko15.shukkinalarm.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.lifecycle.lifecycleScope
import io.github.ryoko15.shukkinalarm.domain.WakeTimeCalculator
import io.github.ryoko15.shukkinalarm.home.HomeActions
import io.github.ryoko15.shukkinalarm.ui.theme.ShukkinAlarmTheme
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * The widget's clock-in time control: a picker floating over the home screen,
 * so any time can be chosen without opening the app. (The app's own home
 * screen still offers preset-time chips plus a "その他" chip to this same
 * picker; the widget dropped the chip row for the height it cost and opens
 * this directly instead.)
 *
 * A widget cannot host a picker, so this is the smallest thing that can - a
 * translucent activity that is nothing but the dialog, in its own task so that
 * closing it leaves the user on the home screen rather than inside the app.
 */
class ShiftTimePickerActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = intent.getStringExtra(EXTRA_INITIAL_TIME)
            ?.let(WakeTimeCalculator::parseTime)
            ?: LocalTime.of(7, 0)

        setContent {
            ShukkinAlarmTheme {
                val state = rememberTimePickerState(
                    initialHour = initial.hour,
                    initialMinute = initial.minute,
                    is24Hour = true,
                )
                AlertDialog(
                    onDismissRequest = ::finish,
                    confirmButton = {
                        TextButton(onClick = { pick(LocalTime.of(state.hour, state.minute)) }) {
                            Text("決定")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = ::finish) { Text("キャンセル") }
                    },
                    title = { Text("出勤時刻") },
                    text = { TimePicker(state = state) },
                )
            }
        }
    }

    /** Finish only once the choice is stored; finishing first would cancel the write. */
    private fun pick(time: LocalTime) {
        lifecycleScope.launch {
            HomeActions(applicationContext).selectTime(time)
            finish()
        }
    }

    companion object {
        private const val EXTRA_INITIAL_TIME = "io.github.ryoko15.shukkinalarm.INITIAL_TIME"

        fun intent(context: Context, initial: LocalTime): Intent =
            Intent(context, ShiftTimePickerActivity::class.java)
                .putExtra(EXTRA_INITIAL_TIME, WakeTimeCalculator.formatTime(initial))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
