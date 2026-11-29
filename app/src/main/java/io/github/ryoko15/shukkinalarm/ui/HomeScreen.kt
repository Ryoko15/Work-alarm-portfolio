package io.github.ryoko15.shukkinalarm.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.HealthSeverity
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import io.github.ryoko15.shukkinalarm.domain.WakeTimeCalculator
import io.github.ryoko15.shukkinalarm.portal.DutyFreshness
import io.github.ryoko15.shukkinalarm.portal.detailLine
import io.github.ryoko15.shukkinalarm.weather.HourlySlot
import io.github.ryoko15.shukkinalarm.weather.WeatherCodes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    duty: DutyUiState,
    onFetchShift: () -> Unit,
    onSelectTime: (LocalTime) -> Unit,
    onSelectCargo: (Int) -> Unit,
    onShiftDay: (Int) -> Unit,
    onArm: () -> Unit,
    onCancelOne: (Int) -> Unit,
    onCancelAll: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSoundSettings: () -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    val today = state.now.toLocalDate()
    val schedule = state.plan.schedule

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WeatherCard(state = state, today = today, onOpenSettings = onOpenSettings)

        DutyCard(duty = duty, onFetch = onFetchShift, onOpenSettings = onOpenSettings)

        SectionCard(
            title = "出勤時刻",
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onShiftDay(-1) }, enabled = state.dayOffset > -1) {
                        Text("前日")
                    }
                    Text(
                        WakeTimeCalculator.formatDay(state.shiftAt.toLocalDate(), today),
                        fontWeight = FontWeight.Medium,
                    )
                    TextButton(onClick = { onShiftDay(1) }) { Text("翌日") }
                }
            },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val currentTime = state.shiftAt.toLocalTime()
                state.settings.shiftPresets.forEach { preset ->
                    val time = WakeTimeCalculator.parseTime(preset)
                    if (time != null) {
                        FilterChip(
                            selected = time == currentTime,
                            onClick = { onSelectTime(time) },
                            label = { Text(preset, fontSize = 16.sp) },
                        )
                    }
                }
                FilterChip(
                    selected = state.settings.shiftPresets.none {
                        WakeTimeCalculator.parseTime(it) == currentTime
                    },
                    onClick = { showPicker = true },
                    label = { Text("その他 ${WakeTimeCalculator.formatTime(currentTime)}", fontSize = 16.sp) },
                )
            }
        }

        SectionCard(title = "荷物") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.settings.cargoTypes.forEach { cargo ->
                    FilterChip(
                        selected = cargo.id == state.cargo?.id,
                        onClick = { onSelectCargo(cargo.id) },
                        label = { Text(cargo.name, fontSize = 16.sp) },
                    )
                }
            }
        }

        SectionCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                LabeledValue("起床", WakeTimeCalculator.formatTime(schedule.wakeAt))
                LabeledValue("出発", WakeTimeCalculator.formatTime(schedule.departAt))
            }
            VerticalSpace(12)
            Text(
                "就寝目安 ${WakeTimeCalculator.formatTime(schedule.bedtimeAt)}" +
                    "（睡眠 ${WakeTimeCalculator.formatMinutes(schedule.sleepMinutes)}）",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                buildString {
                    append("準備 ${schedule.prepMinutes}分")
                    append(" / 通勤 ${schedule.commuteMinutes}分")
                    append(" / 出勤前 ${schedule.bufferMinutes}分")
                    if (schedule.cargoExtraMinutes > 0) {
                        append(" ＋ ${schedule.cargo?.name ?: "荷物"} ${schedule.cargoExtraMinutes}分")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.plan.skippedBedtime?.let { skipped ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        "⚠ 就寝目安 ${WakeTimeCalculator.formatTime(skipped.at)} は過ぎています",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "今から寝ても睡眠 " +
                            WakeTimeCalculator.formatDuration(state.plan.sleepIfSleepingNow) +
                            "。就寝アラームはセットしません。",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        state.alarmVolume?.takeIf { it.needsAttention }?.let { volume ->
            VolumeWarningCard(volume = volume, onOpenSoundSettings = onOpenSoundSettings)
        }

        Button(
            onClick = onArm,
            enabled = state.plan.armable.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp),
        ) {
            Text("アラームを${state.plan.armable.size}本セット", fontSize = 22.sp)
        }

        ArmedList(
            scheduled = state.scheduled,
            today = today,
            onCancelOne = onCancelOne,
            onCancelAll = onCancelAll,
        )

        HealthSummaryCard(
            enabled = state.settings.healthCheck.enabled,
            report = state.health,
            onOpenDetails = onOpenSettings,
        )

        OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
            Text("設定")
        }
    }

    if (showPicker) {
        val initial = state.shiftAt.toLocalTime()
        val pickerState = rememberTimePickerState(
            initialHour = initial.hour,
            initialMinute = initial.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    onSelectTime(LocalTime.of(pickerState.hour, pickerState.minute))
                    showPicker = false
                }) { Text("決定") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("キャンセル") }
            },
            title = { Text("出勤時刻") },
            text = { TimePicker(state = pickerState) },
        )
    }
}

/**
 * Tomorrow's roster (in this public version, from the sample source), and what auto-arm did with it.
 * Staleness is worked out on every redraw from the fetch time (the clock
 * ticks every 30 seconds), never from how the result was saved.
 */
@Composable
private fun DutyCard(
    duty: DutyUiState,
    onFetch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    SectionCard(
        title = "明日の配車",
        trailing = {
            TextButton(onClick = onFetch, enabled = !duty.fetching) { Text("配車表から取得") }
        },
    ) {
        val result = duty.result
        val minutes = DutyFreshness.minutesSince(result?.fetchedAt)
        when {
            duty.fetching -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("  取得中…", style = MaterialTheme.typography.bodyLarge)
            }
            result == null -> Text(
                "未取得。配車表を取得すると、出勤時刻と荷主からアラームを自動でセットします。",
                style = MaterialTheme.typography.bodyMedium,
            )
            !result.ok -> {
                Text(result.departTime ?: "取得失敗", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                val text = when {
                    minutes == null -> result.message.orEmpty()
                    minutes >= DutyFreshness.STALE_FAILURE_MINUTES ->
                        "前回確認から${DutyFreshness.elapsedLabel(minutes)}。取得し直してください"
                    else -> "${DutyFreshness.elapsedLabel(minutes)}確認: ${result.message.orEmpty()}"
                }
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
            DutyFreshness.isFromAnotherDay(result.fetchedAt) -> Text(
                "日付が変わりました（前回確認 ${DutyFreshness.formatDateTime(result.fetchedAt)}）。取得し直してください",
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> {
                Text(
                    result.departTime ?: result.category ?: result.headline ?: "情報なし",
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                result.detailLine()?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                minutes?.let {
                    Text(
                        "${DutyFreshness.elapsedLabel(it)}確認",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                result.armNote?.let {
                    VerticalSpace(4)
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (!duty.configured) {
            VerticalSpace(4)
            Text(
                "取得に必要な設定が未入力です。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(onClick = onOpenSettings) { Text("設定で入力する") }
        }
    }
}

@Composable
private fun WeatherCard(
    state: HomeUiState,
    today: LocalDate,
    onOpenSettings: () -> Unit,
) {
    val forecast = state.forecast
    val location = state.settings.weatherLocation

    SectionCard(
        title = if (location.isConfigured) location.name else "天気",
        trailing = {
            if (state.weather.loading) {
                CircularProgressIndicator(modifier = Modifier.height(18.dp))
            }
        },
    ) {
        when {
            !location.isConfigured -> {
                Text("天気の地点が未設定です。", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = onOpenSettings) { Text("設定で地点を登録する") }
            }

            forecast != null -> {
                val date = forecast.localDate
                Text(
                    text = buildString {
                        append(WeatherCodes.emoji(forecast.weatherCode))
                        append(" ")
                        if (date != null) append(WakeTimeCalculator.formatDay(date, today))
                        append(" ")
                        append(WeatherCodes.describe(forecast.weatherCode))
                    },
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    buildString {
                        append("最高 ${forecast.maxCelsius.toInt()}℃ / 最低 ${forecast.minCelsius.toInt()}℃")
                        forecast.precipitationProbability?.let { append("  降水確率 ${it}%") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (forecast.slots.isNotEmpty()) {
                    VerticalSpace(8)
                    HourlySlotsRow(forecast.slots)
                }
                if (state.warnings.isNotEmpty()) {
                    VerticalSpace(8)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.warnings.forEach { WarningChip(it.text) }
                    }
                }
                state.weather.error?.let {
                    VerticalSpace(6)
                    Text(
                        "$it（表示は前回取得したもの）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            else -> {
                Text(
                    state.weather.error ?: "起床日の予報がまだありません。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 7時・12時・17時の予報を横に3つ並べる。時刻ごとに 天気・気温・降水確率。 */
@Composable
private fun HourlySlotsRow(slots: List<HourlySlot>) {
    Row(modifier = Modifier.fillMaxWidth()) {
        HourlySlot.HOURS.forEach { hour ->
            val slot = slots.firstOrNull { it.hour == hour }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("${hour}時", style = MaterialTheme.typography.labelMedium)
                if (slot == null) {
                    Text("—", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        "${WeatherCodes.emoji(slot.weatherCode)} ${slot.celsius.roundToInt()}℃",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        WeatherCodes.describe(slot.weatherCode),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                    slot.precipitationProbability?.let {
                        Text("☂ $it%", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

/**
 * The device alarm volume is turned down. The app never changes it, so raising
 * it is up to the user - this makes sure they see it before trusting tomorrow's
 * alarm to it.
 */
@Composable
private fun VolumeWarningCard(volume: AlarmVolumeLevel, onOpenSoundSettings: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                (if (volume.isAtMinimum) "⚠ アラームの音量が最小です" else "⚠ アラームの音量が小さくなっています") +
                    "（${volume.label}）",
                color = MaterialTheme.colorScheme.onErrorContainer,
                fontWeight = FontWeight.Medium,
            )
            Text(
                "鳴っても気づけないおそれがあります。端末のアラーム音量を上げてください。",
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = onOpenSoundSettings) { Text("音量設定を開く") }
        }
    }
}

/**
 * The last daily self-test, readable without going into settings. The time of
 * the check is shown for the same reason it is there: a check that stopped
 * running looks exactly like one that keeps passing.
 */
@Composable
private fun HealthSummaryCard(
    enabled: Boolean,
    report: HealthReport?,
    onOpenDetails: () -> Unit,
) {
    SectionCard(
        title = "毎日の動作確認",
        trailing = { TextButton(onClick = onOpenDetails) { Text("詳細") } },
    ) {
        when {
            !enabled -> Text(
                "オフになっています。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            report == null -> Text(
                "まだ確認していません。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> {
                Text(
                    "${report.icon} ${report.summary}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (report.isFailed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
                Text(
                    "最終確認 ${report.checkedAtLabel()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                report.findings.forEach { finding ->
                    Text(
                        (if (finding.severity == HealthSeverity.BLOCKER) "・" else "（注意）") +
                            finding.title,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArmedList(
    scheduled: List<ScheduledAlarm>,
    today: LocalDate,
    onCancelOne: (Int) -> Unit,
    onCancelAll: () -> Unit,
) {
    SectionCard(
        title = if (scheduled.isEmpty()) "セット中のアラーム" else "セット中のアラーム（${scheduled.size}本）",
        trailing = {
            if (scheduled.isNotEmpty()) {
                TextButton(onClick = onCancelAll) { Text("すべて取消") }
            }
        },
    ) {
        if (scheduled.isEmpty()) {
            Text(
                "ありません。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@SectionCard
        }
        scheduled.forEachIndexed { index, alarm ->
            if (index > 0) HorizontalDivider()
            val at = Instant.ofEpochMilli(alarm.triggerAtEpochMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    WakeTimeCalculator.formatTime(at),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                )
                RowSpace(12)
                Column(modifier = Modifier.weight(1f)) {
                    Text(alarm.label)
                    Text(
                        WakeTimeCalculator.formatDay(at.toLocalDate(), today),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    alarm.sound.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                IconButton(onClick = { onCancelOne(alarm.id) }) {
                    Text(
                        "✕",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
