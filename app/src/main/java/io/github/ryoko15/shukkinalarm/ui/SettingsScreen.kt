package io.github.ryoko15.shukkinalarm.ui

import android.app.Activity
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ryoko15.shukkinalarm.data.AlarmBase
import io.github.ryoko15.shukkinalarm.data.AlarmSpec
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import io.github.ryoko15.shukkinalarm.data.HealthCheckSettings
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.HealthSeverity
import io.github.ryoko15.shukkinalarm.data.SoundSpec
import io.github.ryoko15.shukkinalarm.domain.WakeTimeCalculator
import io.github.ryoko15.shukkinalarm.health.HealthCheckScheduler
import io.github.ryoko15.shukkinalarm.weather.GeoPlace
import java.time.LocalTime

/** What the system currently lets the app do. Surfaced so gaps are visible. */
data class PermissionStatus(
    val notifications: Boolean,
    val fullScreenIntent: Boolean,
    val exactAlarm: Boolean,
    val ignoringBatteryOptimizations: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    permissions: PermissionStatus,
    health: HealthReport?,
    placeResults: List<GeoPlace>,
    searching: Boolean,
    canPinWidget: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onSearchPlaces: (String) -> Unit,
    onSelectPlace: (GeoPlace) -> Unit,
    onClearPlaceResults: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onRunHealthCheck: () -> Unit,
    onPinWidget: () -> Unit,
) {
    val context = LocalContext.current
    var soundTargetId by remember { mutableStateOf<Int?>(null) }
    var showPresetPicker by remember { mutableStateOf(false) }

    fun applySound(uri: Uri?, title: String) {
        val id = soundTargetId ?: return
        onUpdate { current ->
            current.copy(
                alarms = current.alarms.map { alarm ->
                    if (alarm.id == id) {
                        alarm.copy(sound = alarm.sound.copy(uri = uri?.toString(), title = title))
                    } else {
                        alarm
                    }
                },
            )
        }
        soundTargetId = null
    }

    val ringtoneLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            soundTargetId = null
            return@rememberLauncherForActivityResult
        }
        val uri = result.data?.getParcelableExtra(
            RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
            Uri::class.java,
        )
        applySound(uri, uri?.let { resolveSoundTitle(context, it) } ?: "端末の既定のアラーム音")
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) {
            soundTargetId = null
            return@rememberLauncherForActivityResult
        }
        // Without the persisted grant the URI dies on reboot and the alarm would
        // quietly fall back to the default sound.
        persistAudioAccess(context, uri)
        applySound(uri, resolveSoundTitle(context, uri))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PermissionCard(
            permissions = permissions,
            onRequestNotifications = onRequestNotifications,
            onOpenFullScreenIntentSettings = onOpenFullScreenIntentSettings,
            onOpenExactAlarmSettings = onOpenExactAlarmSettings,
            onOpenBatterySettings = onOpenBatterySettings,
        )

        HealthCard(
            config = settings.healthCheck,
            report = health,
            onUpdate = onUpdate,
            onRunNow = onRunHealthCheck,
        )

        SectionCard(title = "ホーム画面") {
            Text(
                "ウィジェットを置くと、天気と明日の配車の確認から出勤時刻・荷物の選択、アラームのセット、" +
                    "動作確認の結果まで、アプリを開かずにホーム画面でできます。" +
                    "小さく縮めると、次のアラームだけの表示になります。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (canPinWidget) {
                TextButton(onClick = onPinWidget) { Text("ウィジェットをホーム画面に追加") }
            } else {
                Text(
                    "このランチャーは自動追加に対応していません。ホーム画面を長押しして" +
                        "「ウィジェット」から「出勤アラーム（公開版）」を選んでください。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        SampleSourceCard()

        SectionCard(title = "逆算に使う時間") {
            MinutesRow("準備時間（起床→出発）", settings.prepMinutes, { v ->
                onUpdate { it.copy(prepMinutes = v) }
            }, range = 0..300)
            MinutesRow("通勤時間（出発→会社着）", settings.commuteMinutes, { v ->
                onUpdate { it.copy(commuteMinutes = v) }
            }, range = 0..300)
            MinutesRow("出勤前の余裕（会社着→出勤）", settings.bufferMinutes, { v ->
                onUpdate { it.copy(bufferMinutes = v) }
            }, range = 0..180)
            MinutesRow(
                label = "睡眠時間（就寝→起床）",
                valueMinutes = settings.sleepMinutes,
                onChange = { v -> onUpdate { it.copy(sleepMinutes = v) } },
                step = 15,
                range = 60..720,
                formatter = { WakeTimeCalculator.formatMinutes(it) },
            )
        }

        SectionCard(
            title = "出勤時刻プリセット",
            trailing = { TextButton(onClick = { showPresetPicker = true }) { Text("追加") } },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                settings.shiftPresets.forEach { preset ->
                    AssistChip(
                        onClick = {
                            onUpdate { it.copy(shiftPresets = it.shiftPresets - preset) }
                        },
                        label = { Text("$preset ×") },
                    )
                }
            }
            Text(
                "タップで削除します。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(
            title = "荷物の種類",
            trailing = {
                TextButton(onClick = {
                    onUpdate { current ->
                        val nextId = (current.cargoTypes.maxOfOrNull { it.id } ?: 0) + 1
                        current.copy(
                            cargoTypes = current.cargoTypes +
                                CargoType(id = nextId, name = "新しい荷物", extraPrepMinutes = 10),
                        )
                    }
                }) { Text("追加") }
            },
        ) {
            settings.cargoTypes.forEachIndexed { index, cargo ->
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp))
                CargoRow(
                    cargo = cargo,
                    canDelete = settings.cargoTypes.size > 1,
                    onUpdate = onUpdate,
                )
            }
            Text(
                "追加準備時間は「出勤前の余裕」に足されます。会社着と出発がその分だけ" +
                    "早くなり、起床から出発までの準備時間は変わりません。" +
                    "荷主名の語は、配車表の荷主名にその語が含まれていればこの荷物と判断して" +
                    "アラームを自動でセットするためのものです（「、」区切り）。" +
                    "どの荷物にも当てはまらない・複数に当てはまるときは自動ではセットしません。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(
            title = "アラーム",
            trailing = {
                TextButton(onClick = {
                    onUpdate { current ->
                        val nextId = (current.alarms.maxOfOrNull { it.id } ?: 0) + 1
                        current.copy(
                            alarms = current.alarms + AlarmSpec(
                                id = nextId,
                                label = "新しいアラーム",
                                base = AlarmBase.WAKE,
                                offsetMinutes = 0,
                            ),
                        )
                    }
                }) { Text("追加") }
            },
        ) {
            settings.alarms.forEachIndexed { index, alarm ->
                if (index > 0) VerticalSpace(8)
                AlarmCard(
                    alarm = alarm,
                    onUpdate = onUpdate,
                    onPickRingtone = {
                        soundTargetId = alarm.id
                        ringtoneLauncher.launch(ringtonePickerIntent(alarm.sound.uri?.let(Uri::parse)))
                    },
                    onPickFile = {
                        soundTargetId = alarm.id
                        fileLauncher.launch(arrayOf("audio/*"))
                    },
                )
            }
        }

        WeatherSettingsCard(
            settings = settings,
            placeResults = placeResults,
            searching = searching,
            onUpdate = onUpdate,
            onSearchPlaces = onSearchPlaces,
            onSelectPlace = onSelectPlace,
            onClearPlaceResults = onClearPlaceResults,
        )
    }

    if (showPresetPicker) {
        val pickerState = rememberTimePickerState(initialHour = 6, initialMinute = 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showPresetPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val text = WakeTimeCalculator.formatTime(
                        LocalTime.of(pickerState.hour, pickerState.minute),
                    )
                    onUpdate { current ->
                        current.copy(
                            shiftPresets = (current.shiftPresets + text).distinct().sorted(),
                        )
                    }
                    showPresetPicker = false
                }) { Text("追加") }
            },
            dismissButton = {
                TextButton(onClick = { showPresetPicker = false }) { Text("キャンセル") }
            },
            title = { Text("プリセットに追加") },
            text = { TimePicker(state = pickerState) },
        )
    }
}

@Composable
private fun CargoRow(
    cargo: CargoType,
    canDelete: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    var name by remember(cargo.id) { mutableStateOf(cargo.name) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = name,
                onValueChange = { updated ->
                    name = updated
                    onUpdate { current ->
                        current.copy(
                            cargoTypes = current.cargoTypes.map {
                                if (it.id == cargo.id) it.copy(name = updated) else it
                            },
                        )
                    }
                },
                label = { Text("名前") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            if (canDelete) {
                TextButton(onClick = {
                    onUpdate { current ->
                        current.copy(cargoTypes = current.cargoTypes.filterNot { it.id == cargo.id })
                    }
                }) { Text("削除") }
            }
        }
        MinutesRow(
            label = "追加準備時間（会社着→出勤）",
            valueMinutes = cargo.extraPrepMinutes,
            onChange = { v ->
                onUpdate { current ->
                    current.copy(
                        cargoTypes = current.cargoTypes.map {
                            if (it.id == cargo.id) it.copy(extraPrepMinutes = v) else it
                        },
                    )
                }
            },
            range = 0..180,
        )
        ShipperKeywordsField(cargo = cargo, onUpdate = onUpdate)
    }
}

/**
 * The words that tie a roster's shipper name to this cargo. The field keeps
 * the text as typed and stores it split into words on every change, so a
 * trailing 「、」 does not vanish under the cursor.
 */
@Composable
private fun ShipperKeywordsField(
    cargo: CargoType,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
) {
    var text by remember(cargo.id) {
        mutableStateOf(cargo.effectiveShipperKeywords.joinToString("、"))
    }
    OutlinedTextField(
        value = text,
        onValueChange = { updated ->
            text = updated
            val words = updated.split('、', ',', '，').map { it.trim() }.filter { it.isNotEmpty() }
            onUpdate { current ->
                current.copy(
                    cargoTypes = current.cargoTypes.map {
                        if (it.id == cargo.id) it.copy(shipperKeywords = words) else it
                    },
                )
            }
        },
        label = { Text("荷主名の語（例: サンプル石油）") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 公開版では、配車は架空のデータを返す見本（SampleDutySource）から受け取る。
 */
@Composable
private fun SampleSourceCard() {
    SectionCard(title = "配車の取得（見本データ）") {
        Text(
            "この公開版は、架空の配車（車番・荷主・届け先はすべて実在しない名前）を返す見本で動きます。" +
                "「配車表から取得」やウィジェットの「↻ 配車」を押すと、見本の配車からアラームを自動でセットします。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlarmCard(
    alarm: AlarmSpec,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onPickRingtone: () -> Unit,
    onPickFile: () -> Unit,
) {
    val context = LocalContext.current
    var label by remember(alarm.id) { mutableStateOf(alarm.label) }

    fun patch(transform: (AlarmSpec) -> AlarmSpec) {
        onUpdate { current ->
            current.copy(alarms = current.alarms.map { if (it.id == alarm.id) transform(it) else it })
        }
    }

    fun patchSound(transform: (SoundSpec) -> SoundSpec) {
        patch { it.copy(sound = transform(it.sound)) }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { updated ->
                        label = updated
                        patch { it.copy(label = updated) }
                    },
                    label = { Text("ラベル") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    onUpdate { current ->
                        current.copy(alarms = current.alarms.filterNot { it.id == alarm.id })
                    }
                }) { Text("削除") }
            }

            SwitchRow(
                label = "有効",
                checked = alarm.enabled,
                onChange = { patch { spec -> spec.copy(enabled = it) } },
            )

            Text("基準", style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AlarmBase.entries.forEach { base ->
                    FilterChip(
                        selected = alarm.base == base,
                        onClick = { patch { it.copy(base = base) } },
                        label = { Text(base.displayName) },
                    )
                }
            }

            MinutesRow(
                label = "${alarm.base.displayName}からのずれ",
                valueMinutes = alarm.offsetMinutes,
                onChange = { v -> patch { it.copy(offsetMinutes = v) } },
                step = 5,
                range = -720..720,
                formatter = { minutes ->
                    when {
                        minutes == 0 -> "ちょうど"
                        minutes > 0 -> "+${minutes}分"
                        else -> "${minutes}分"
                    }
                },
            )

            MinutesRow(
                label = "スヌーズ",
                valueMinutes = alarm.snoozeMinutes,
                onChange = { v -> patch { it.copy(snoozeMinutes = v) } },
                step = 1,
                range = 0..30,
                formatter = { if (it == 0) "なし" else "${it}分" },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text("音", style = MaterialTheme.typography.labelMedium)
            Text(alarm.sound.title, fontWeight = FontWeight.Medium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickRingtone) { Text("端末の音") }
                OutlinedButton(onClick = onPickFile) { Text("音楽ファイル") }
                OutlinedButton(onClick = {
                    SoundPreview.toggle(context, alarm.id, alarm.sound)
                }) {
                    Text(if (SoundPreview.playingId == alarm.id) "停止" else "試し聞き")
                }
            }

            MinutesRow(
                label = "音量",
                valueMinutes = alarm.sound.volumePercent,
                onChange = { v -> patchSound { it.copy(volumePercent = v) } },
                step = 10,
                range = 0..100,
                formatter = { "$it%" },
            )
            MinutesRow(
                label = "フェードイン",
                valueMinutes = alarm.sound.fadeInSeconds,
                onChange = { v -> patchSound { it.copy(fadeInSeconds = v) } },
                step = 5,
                range = 0..120,
                formatter = { if (it == 0) "なし" else "${it}秒" },
            )
            MinutesRow(
                label = "自動停止",
                valueMinutes = alarm.sound.autoStopSeconds,
                onChange = { v -> patchSound { it.copy(autoStopSeconds = v) } },
                step = 30,
                range = 0..600,
                formatter = { if (it == 0) "止めるまで鳴る" else "${it}秒" },
            )
            SwitchRow(
                label = "バイブ",
                checked = alarm.sound.vibrate,
                onChange = { patchSound { spec -> spec.copy(vibrate = it) } },
            )
        }
    }
}

/**
 * The daily self-test: its schedule, its last verdict, and a way to run it now.
 *
 * The last-run line is deliberately prominent. A check that silently stopped
 * running looks exactly like one that keeps passing, so the timestamp is the
 * only thing that distinguishes them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HealthCard(
    config: HealthCheckSettings,
    report: HealthReport?,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onRunNow: () -> Unit,
) {
    SectionCard(
        title = "毎日の動作確認",
        trailing = {
            Switch(
                checked = config.enabled,
                onCheckedChange = { on ->
                    onUpdate { it.copy(healthCheck = it.healthCheck.copy(enabled = on)) }
                },
            )
        },
    ) {
        Text(
            "毎日この時刻に、実際にテストアラームを1本鳴らして（無音）、" +
                "本番のアラームが鳴らせる状態かを確かめます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (config.enabled) {
            var showTimePicker by remember { mutableStateOf(false) }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("確認する時刻", modifier = Modifier.weight(1f))
                TextButton(onClick = { showTimePicker = true }) { Text(config.time) }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("問題ないときも通知する", modifier = Modifier.weight(1f))
                Switch(
                    checked = config.notifyWhenHealthy,
                    onCheckedChange = { on ->
                        onUpdate {
                            it.copy(healthCheck = it.healthCheck.copy(notifyWhenHealthy = on))
                        }
                    },
                )
            }

            if (showTimePicker) {
                val initial = HealthCheckScheduler.parseTime(config.time) ?: LocalTime.of(15, 0)
                val state = rememberTimePickerState(
                    initialHour = initial.hour,
                    initialMinute = initial.minute,
                    is24Hour = true,
                )
                AlertDialog(
                    onDismissRequest = { showTimePicker = false },
                    confirmButton = {
                        TextButton(onClick = {
                            val picked = LocalTime.of(state.hour, state.minute)
                            onUpdate {
                                it.copy(
                                    healthCheck = it.healthCheck.copy(
                                        time = HealthCheckScheduler.formatTime(picked),
                                    ),
                                )
                            }
                            showTimePicker = false
                        }) { Text("決定") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showTimePicker = false }) { Text("キャンセル") }
                    },
                    title = { Text("動作確認の時刻") },
                    text = { TimePicker(state = state) },
                )
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        if (report == null) {
            Text("まだ確認していません。", style = MaterialTheme.typography.bodyMedium)
        } else {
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
                "最終確認 " + report.checkedAtLabel(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            report.findings.forEach { finding ->
                Text(
                    (if (finding.severity == HealthSeverity.BLOCKER) "・" else "（注意）") +
                        finding.title,
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "　${finding.fix}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        TextButton(onClick = onRunNow) { Text("今すぐ確認する") }
    }
}

@Composable
private fun WeatherSettingsCard(
    settings: AppSettings,
    placeResults: List<GeoPlace>,
    searching: Boolean,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onSearchPlaces: (String) -> Unit,
    onSelectPlace: (GeoPlace) -> Unit,
    onClearPlaceResults: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val thresholds = settings.thresholds

    SectionCard(title = "天気") {
        Text(
            if (settings.weatherLocation.isConfigured) {
                "地点: ${settings.weatherLocation.name}"
            } else {
                "地点: 未設定"
            },
            fontWeight = FontWeight.Medium,
        )
        VerticalSpace(8)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("市区町村で検索") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            RowSpace(8)
            if (searching) {
                CircularProgressIndicator(modifier = Modifier.padding(8.dp))
            } else {
                TextButton(onClick = { onSearchPlaces(query) }) { Text("検索") }
            }
        }
        placeResults.forEach { place ->
            TextButton(
                onClick = {
                    onSelectPlace(place)
                    query = ""
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(place.displayName, modifier = Modifier.weight(1f))
            }
        }
        if (placeResults.isNotEmpty()) {
            TextButton(onClick = onClearPlaceResults) { Text("候補を閉じる") }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("警告のしきい値", style = MaterialTheme.typography.labelMedium)

        SwitchRow(
            label = "荒天",
            checked = thresholds.badWeatherEnabled,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(badWeatherEnabled = v)) } },
            supporting = "雨・雪・雷・濃霧、または降水確率がしきい値以上",
        )
        MinutesRow(
            label = "降水確率",
            valueMinutes = thresholds.precipitationProbabilityPercent,
            onChange = { v ->
                onUpdate { it.copy(thresholds = it.thresholds.copy(precipitationProbabilityPercent = v)) }
            },
            step = 10,
            range = 0..100,
            formatter = { "$it% 以上" },
        )
        SwitchRow(
            label = "猛暑",
            checked = thresholds.hotEnabled,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(hotEnabled = v)) } },
        )
        MinutesRow(
            label = "最高気温",
            valueMinutes = thresholds.hotMaxCelsius,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(hotMaxCelsius = v)) } },
            step = 1,
            range = 20..45,
            formatter = { "$it℃ 以上" },
        )
        SwitchRow(
            label = "厳しい寒さ",
            checked = thresholds.coldEnabled,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(coldEnabled = v)) } },
        )
        MinutesRow(
            label = "最高気温",
            valueMinutes = thresholds.coldMaxCelsius,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(coldMaxCelsius = v)) } },
            step = 1,
            range = -10..20,
            formatter = { "$it℃ 以下" },
        )
        SwitchRow(
            label = "路面凍結",
            checked = thresholds.freezeEnabled,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(freezeEnabled = v)) } },
            supporting = "最低気温がしきい値以下のとき",
        )
        MinutesRow(
            label = "最低気温",
            valueMinutes = thresholds.freezeMinCelsius,
            onChange = { v -> onUpdate { it.copy(thresholds = it.thresholds.copy(freezeMinCelsius = v)) } },
            step = 1,
            range = -15..10,
            formatter = { "$it℃ 以下" },
        )
    }
}

@Composable
private fun PermissionCard(
    permissions: PermissionStatus,
    onRequestNotifications: () -> Unit,
    onOpenFullScreenIntentSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
) {
    val issues = buildList {
        if (!permissions.notifications) {
            add(Triple("通知が許可されていません", "アラームの画面と操作が出ません。", onRequestNotifications))
        }
        if (!permissions.fullScreenIntent) {
            add(
                Triple(
                    "全画面通知が許可されていません",
                    "ロック画面にアラームの停止画面が出ません。",
                    onOpenFullScreenIntentSettings,
                ),
            )
        }
        if (!permissions.exactAlarm) {
            add(Triple("正確なアラームが許可されていません", "時刻がずれることがあります。", onOpenExactAlarmSettings))
        }
        if (!permissions.ignoringBatteryOptimizations) {
            add(
                Triple(
                    "電池の最適化の対象です",
                    "除外しておくと確実性が上がります（必須ではありません）。",
                    onOpenBatterySettings,
                ),
            )
        }
    }

    if (issues.isEmpty()) {
        SectionCard(title = "権限") {
            Text("すべて問題ありません。", style = MaterialTheme.typography.bodyMedium)
        }
        return
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "確認が必要な設定",
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            issues.forEach { (title, detail, action) ->
                VerticalSpace(8)
                Text(title, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                TextButton(onClick = action) { Text("開く") }
            }
        }
    }
}
