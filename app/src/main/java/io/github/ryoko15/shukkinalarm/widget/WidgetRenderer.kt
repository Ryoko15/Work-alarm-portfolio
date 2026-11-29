package io.github.ryoko15.shukkinalarm.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import io.github.ryoko15.shukkinalarm.MainActivity
import io.github.ryoko15.shukkinalarm.R
import io.github.ryoko15.shukkinalarm.data.AlarmVolumeLevel
import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.HealthReport
import io.github.ryoko15.shukkinalarm.data.ScheduledAlarm
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.domain.ShiftPlanner
import io.github.ryoko15.shukkinalarm.domain.ShiftSelection
import io.github.ryoko15.shukkinalarm.domain.WakeTimeCalculator
import io.github.ryoko15.shukkinalarm.health.HealthChecker
import io.github.ryoko15.shukkinalarm.portal.DutyResult
import io.github.ryoko15.shukkinalarm.portal.DutySummary
import io.github.ryoko15.shukkinalarm.portal.detailLines
import io.github.ryoko15.shukkinalarm.portal.FetchShiftWorker
import io.github.ryoko15.shukkinalarm.portal.ResultCache
import io.github.ryoko15.shukkinalarm.weather.HourlySlot
import io.github.ryoko15.shukkinalarm.weather.WeatherCache
import io.github.ryoko15.shukkinalarm.weather.WeatherWarnings
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Everything the widget shows, read in one go so drawing is a function of it. */
internal data class WidgetSnapshot(
    val now: LocalDateTime,
    val settings: AppSettings,
    val selection: ShiftSelection,
    val scheduled: List<ScheduledAlarm>,
    val weather: WeatherCache?,
    val health: HealthReport?,
    val volume: AlarmVolumeLevel,
    val duty: DutyResult?,
    val dutyFetching: Boolean,
) {
    /** What will actually ring. Missed entries linger until the app reconciles. */
    val upcoming: List<ScheduledAlarm>
        get() {
            val nowMillis = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            return scheduled.filter { it.triggerAtEpochMillis > nowMillis }
                .sortedBy { it.triggerAtEpochMillis }
        }

    companion object {
        suspend fun load(context: Context): WidgetSnapshot {
            val store = SettingsStore.get(context)
            val now = LocalDateTime.now()
            val settings = store.getSettings()
            val dutyCache = ResultCache(context)
            return WidgetSnapshot(
                now = now,
                settings = settings,
                selection = ShiftPlanner.resolve(now, settings),
                scheduled = store.getScheduled(),
                weather = store.weatherCache.first(),
                health = store.getHealthReport(),
                volume = HealthChecker.readAlarmVolume(context),
                duty = dutyCache.load(),
                dutyFetching = FetchShiftWorker.isFetching(dutyCache.fetchingSince()),
            )
        }
    }
}

/**
 * Draws the widget.
 *
 * Two layouts, and the launcher picks between them by the size it gives the
 * widget: the full one carries every control on the app's home screen in the
 * same order; the compact one is the next-alarm glance, for a widget too small
 * to hold the rest without cutting off its bottom rows.
 */
internal object WidgetRenderer {

    private val COMPACT = SizeF(110f, 40f)

    /** Roughly where the full layout stops clipping its lower sections. */
    private val FULL = SizeF(250f, 400f)

    private const val CARGO_CHIPS_PER_ROW = 3

    /** Cargo names can run long ("化学品・食品ほか"), so they get two smaller lines. */
    private const val CARGO_CHIP_SP = 12f

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d(E)")
    private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")

    fun render(context: Context, snapshot: WidgetSnapshot): RemoteViews = RemoteViews(
        mapOf(
            COMPACT to compact(context, snapshot),
            FULL to full(context, snapshot),
        ),
    )

    private fun compact(context: Context, s: WidgetSnapshot): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_alarm)
        val upcoming = s.upcoming
        val next = upcoming.firstOrNull()
        if (next == null) {
            views.setTextViewText(R.id.widget_headline, "未セット")
            views.setTextViewText(R.id.widget_detail, "タップで開く（広げると直接セット）")
        } else {
            val at = zoned(next.triggerAtEpochMillis)
            views.setTextViewText(R.id.widget_headline, at.format(TIME))
            views.setTextViewText(
                R.id.widget_detail,
                "${next.label} · ${at.format(DAY)} · 全${upcoming.size}本",
            )
        }
        views.setOnClickPendingIntent(R.id.widget_root, openApp(context))
        return views
    }

    private fun full(context: Context, s: WidgetSnapshot): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_home)
        val today = s.now.toLocalDate()
        views.setOnClickPendingIntent(R.id.widget_settings, openSettings(context))
        renderWeather(context, views, s, today)
        renderDuty(context, views, s)
        renderShift(context, views, s, today)
        renderCargo(context, views, s)
        renderSchedule(context, views, s)
        renderVolume(context, views, s.volume)
        renderArm(context, views, s)
        renderArmed(context, views, s, today)
        renderHealth(context, views, s)
        return views
    }

    private fun renderWeather(
        context: Context,
        views: RemoteViews,
        s: WidgetSnapshot,
        today: LocalDate,
    ) {
        val location = s.settings.weatherLocation
        val refresh = WidgetActionReceiver.pendingIntent(context, WidgetActionReceiver.CMD_WEATHER)
        views.setViewVisibility(R.id.widget_warnings, View.GONE)
        views.setViewVisibility(R.id.widget_weather_slots, View.GONE)
        views.setOnClickPendingIntent(R.id.widget_weather_refresh, refresh)

        if (!location.isConfigured) {
            views.setTextViewText(R.id.widget_weather_main, "天気の地点が未設定です")
            views.setTextViewText(R.id.widget_weather_detail, "タップして設定で地点を登録")
            views.setTextViewText(R.id.widget_weather_meta, context.getString(R.string.app_name))
            views.setOnClickPendingIntent(R.id.widget_weather, openSettings(context))
            return
        }

        views.setOnClickPendingIntent(R.id.widget_weather, refresh)
        val cache = s.weather?.takeIf { it.matches(location.latitude, location.longitude) }
        views.setTextViewText(
            R.id.widget_weather_meta,
            location.name + (cache?.let { " · ${fetchedLabel(it, today)}取得" } ?: ""),
        )

        // The forecast that matters is for the day the wake alarm rings.
        val forecast = cache?.forDate(s.selection.plan.schedule.wakeAt.toLocalDate())
        if (forecast == null) {
            views.setTextViewText(R.id.widget_weather_main, "起床日の予報がまだありません")
            views.setTextViewText(R.id.widget_weather_detail, "タップして取得")
            return
        }

        // Icon and description used to repeat here, but the hourly slots right
        // below already carry an icon and condition each - just the date earns
        // its own line.
        views.setTextViewText(
            R.id.widget_weather_main,
            forecast.localDate?.let { WakeTimeCalculator.formatDay(it, today) } ?: "",
        )
        views.setTextViewText(
            R.id.widget_weather_detail,
            // 1日の降水確率は出さない。時刻別の枠にそれぞれ出ている
            "最高 ${forecast.maxCelsius.toInt()}℃ / 最低 ${forecast.minCelsius.toInt()}℃",
        )
        renderWeatherSlots(context, views, forecast.slots)
        val warnings = WeatherWarnings.evaluate(forecast, s.settings.thresholds)
        if (warnings.isNotEmpty()) {
            views.setViewVisibility(R.id.widget_warnings, View.VISIBLE)
            views.setTextViewText(
                R.id.widget_warnings,
                warnings.joinToString("　") { "⚠ ${it.text}" },
            )
        }
    }

    /**
     * 7時・12時・17時の予報を3つの枠に入れる。1つも無ければ行ごと隠したまま。
     * 枠の上の段に時刻を控えめな色で、下の段に天気・気温・降水確率を書く。
     */
    private fun renderWeatherSlots(context: Context, views: RemoteViews, slots: List<HourlySlot>) {
        if (slots.isEmpty()) return
        views.setViewVisibility(R.id.widget_weather_slots, View.VISIBLE)
        val ids = listOf(R.id.widget_weather_slot1, R.id.widget_weather_slot2, R.id.widget_weather_slot3)
        val hourColor = context.getColor(R.color.widget_text_secondary)
        HourlySlot.HOURS.forEachIndexed { i, hour ->
            val slot = slots.firstOrNull { it.hour == hour }
            val text = SpannableStringBuilder()
            text.append(
                "${hour}時",
                ForegroundColorSpan(hourColor),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            text.append("\n").append(slot?.conditionLabel ?: "—")
            views.setTextViewText(ids[i], text)
        }
    }

    private fun renderDuty(context: Context, views: RemoteViews, s: WidgetSnapshot) {
        val summary = DutySummary.of(s.duty, s.dutyFetching)
        views.setTextViewText(R.id.widget_duty_main, summary.main)
        views.setTextViewText(R.id.widget_duty_note, summary.note)
        views.setViewVisibility(R.id.widget_duty_detail, if (summary.detail != null) View.VISIBLE else View.GONE)
        // 車番と荷主の間で改行した形にする（土曜日の2日分まとめは1行のまま。detailLines を参照）
        views.setTextViewText(
            R.id.widget_duty_detail,
            summary.detail?.let { s.duty?.detailLines() ?: it }.orEmpty(),
        )
        views.setOnClickPendingIntent(
            R.id.widget_duty_fetch,
            WidgetActionReceiver.pendingIntent(context, WidgetActionReceiver.CMD_FETCH),
        )
        // 配車の行をタップすると、届け先の一覧をダイアログで出す（アプリはそこから開ける）
        views.setOnClickPendingIntent(
            R.id.widget_duty_text,
            PendingIntent.getActivity(
                context,
                0,
                DutyDetailActivity.intent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun renderShift(
        context: Context,
        views: RemoteViews,
        s: WidgetSnapshot,
        today: LocalDate,
    ) {
        val selection = s.selection
        views.setTextViewText(
            R.id.widget_day_label,
            WakeTimeCalculator.formatDay(selection.shiftAt.toLocalDate(), today),
        )
        dayButton(
            context,
            views,
            R.id.widget_day_prev,
            enabled = selection.dayOffset > ShiftPlanner.MIN_DAY_OFFSET,
            delta = -1,
        )
        dayButton(
            context,
            views,
            R.id.widget_day_next,
            enabled = selection.dayOffset < ShiftPlanner.MAX_DAY_OFFSET,
            delta = 1,
        )

        // Tapping the value opens the same picker the home screen's "その他"
        // chip does - the only way to change it here, so the preset-chip row
        // (and the extra height it cost) is gone.
        val current = selection.shiftAt.toLocalTime()
        views.setTextViewText(R.id.widget_shift_time, WakeTimeCalculator.formatTime(current))
        views.setOnClickPendingIntent(
            R.id.widget_shift_time,
            PendingIntent.getActivity(
                context,
                0,
                ShiftTimePickerActivity.intent(context, current),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun dayButton(
        context: Context,
        views: RemoteViews,
        id: Int,
        enabled: Boolean,
        delta: Int,
    ) {
        views.setTextColor(
            id,
            context.getColor(if (enabled) R.color.widget_text_primary else R.color.widget_text_disabled),
        )
        views.setOnClickPendingIntent(
            id,
            if (enabled) {
                WidgetActionReceiver.pendingIntent(context, WidgetActionReceiver.CMD_DAY, delta.toString())
            } else {
                null
            },
        )
    }

    private fun renderCargo(context: Context, views: RemoteViews, s: WidgetSnapshot) {
        val chips = s.settings.cargoTypes.map { cargo ->
            Chip(
                label = cargo.name,
                selected = cargo.id == s.selection.cargo?.id,
                onClick = WidgetActionReceiver.pendingIntent(
                    context,
                    WidgetActionReceiver.CMD_CARGO,
                    cargo.id.toString(),
                ),
            )
        }
        chipGrid(context, views, R.id.widget_cargo_chips, chips, CARGO_CHIPS_PER_ROW, CARGO_CHIP_SP)
    }

    private fun renderSchedule(context: Context, views: RemoteViews, s: WidgetSnapshot) {
        val plan = s.selection.plan
        val schedule = plan.schedule
        views.setTextViewText(R.id.widget_wake, WakeTimeCalculator.formatTime(schedule.wakeAt))
        views.setTextViewText(R.id.widget_depart, WakeTimeCalculator.formatTime(schedule.departAt))
        views.setTextViewText(R.id.widget_shift, WakeTimeCalculator.formatTime(schedule.shiftAt))

        val skipped = plan.skippedBedtime
        if (skipped != null) {
            views.setTextViewText(
                R.id.widget_schedule_note,
                "⚠ 就寝目安 ${WakeTimeCalculator.formatTime(skipped.at)} は過ぎています" +
                    "（今から寝ても睡眠 ${WakeTimeCalculator.formatDuration(plan.sleepIfSleepingNow)}）",
            )
            views.setTextColor(R.id.widget_schedule_note, context.getColor(R.color.widget_warning))
        } else {
            views.setTextViewText(
                R.id.widget_schedule_note,
                "就寝目安 ${WakeTimeCalculator.formatTime(schedule.bedtimeAt)}" +
                    "（睡眠 ${WakeTimeCalculator.formatMinutes(schedule.sleepMinutes)}）",
            )
            views.setTextColor(R.id.widget_schedule_note, context.getColor(R.color.widget_text_secondary))
        }
    }

    private fun renderVolume(context: Context, views: RemoteViews, volume: AlarmVolumeLevel) {
        if (!volume.needsAttention) {
            views.setViewVisibility(R.id.widget_volume_warning, View.GONE)
            return
        }
        views.setViewVisibility(R.id.widget_volume_warning, View.VISIBLE)
        // One line: the layout's spare room is budgeted for this row at one line.
        views.setTextViewText(
            R.id.widget_volume_warning,
            (if (volume.isAtMinimum) "⚠ アラーム音量が最小" else "⚠ アラーム音量が小さい") +
                "（${volume.label}）　タップで音量設定",
        )
        views.setOnClickPendingIntent(
            R.id.widget_volume_warning,
            PendingIntent.getActivity(
                context,
                0,
                Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun renderArm(context: Context, views: RemoteViews, s: WidgetSnapshot) {
        val count = s.selection.plan.armable.size
        val armable = count > 0
        views.setTextViewText(
            R.id.widget_arm,
            if (armable) "アラームを${count}本セット" else "セットできるアラームがありません",
        )
        views.setInt(
            R.id.widget_arm,
            "setBackgroundResource",
            if (armable) R.drawable.widget_button_bg else R.drawable.widget_button_disabled_bg,
        )
        views.setTextColor(
            R.id.widget_arm,
            context.getColor(if (armable) R.color.widget_on_accent else R.color.widget_text_secondary),
        )
        // Tappable even when empty: the receiver answers with why, which a
        // button that silently does nothing would not.
        views.setOnClickPendingIntent(
            R.id.widget_arm,
            WidgetActionReceiver.pendingIntent(context, WidgetActionReceiver.CMD_ARM),
        )
    }

    /**
     * One line: how many are armed and which rings next. Tapping it opens the
     * full list (ArmedAlarmsActivity), where each alarm has its own ✕.
     */
    private fun renderArmed(
        context: Context,
        views: RemoteViews,
        s: WidgetSnapshot,
        today: LocalDate,
    ) {
        val upcoming = s.upcoming
        val next = upcoming.firstOrNull()
        views.setTextViewText(
            R.id.widget_armed_title,
            if (next == null) {
                "セット中のアラーム：なし"
            } else {
                val at = zoned(next.triggerAtEpochMillis).toLocalDateTime()
                "セット中 ${upcoming.size}本 · 次 ${WakeTimeCalculator.formatTime(at)} ${next.label}" +
                    "（${WakeTimeCalculator.formatDay(at.toLocalDate(), today).substringBefore(' ')}）"
            },
        )
        views.setOnClickPendingIntent(
            R.id.widget_armed,
            PendingIntent.getActivity(
                context,
                0,
                ArmedAlarmsActivity.intent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
    }

    private fun renderHealth(context: Context, views: RemoteViews, s: WidgetSnapshot) {
        val enabled = s.settings.healthCheck.enabled
        val report = s.health
        views.setTextViewText(
            R.id.widget_health,
            when {
                !enabled -> "オフになっています"
                report == null -> "まだ確認していません"
                else -> buildString {
                    append("${report.icon} ${report.summary}（${report.checkedAtLabel()}）")
                    report.findings.firstOrNull()?.let { append("\n・${it.title}") }
                }
            },
        )
        views.setTextColor(
            R.id.widget_health,
            context.getColor(
                if (enabled && report?.isFailed == true) R.color.widget_warning else R.color.widget_text_primary,
            ),
        )
        views.setOnClickPendingIntent(R.id.widget_health_box, openSettings(context))
    }

    private data class Chip(
        val label: String,
        val selected: Boolean,
        val onClick: PendingIntent,
    )

    /**
     * Lays chips out [perRow] to a row. RemoteViews has no flow layout, so the
     * rows are built by hand, and the last one is padded with invisible chips
     * so every chip keeps the width of the ones above it.
     */
    private fun chipGrid(
        context: Context,
        views: RemoteViews,
        containerId: Int,
        chips: List<Chip>,
        perRow: Int,
        textSizeSp: Float,
    ) {
        views.removeAllViews(containerId)
        chips.chunked(perRow).forEach { rowChips ->
            val row = RemoteViews(context.packageName, R.layout.widget_chip_row)
            rowChips.forEach { chip ->
                val view = RemoteViews(
                    context.packageName,
                    if (chip.selected) R.layout.widget_chip_selected else R.layout.widget_chip,
                )
                view.setTextViewText(R.id.widget_chip, chip.label)
                view.setTextViewTextSize(R.id.widget_chip, TypedValue.COMPLEX_UNIT_SP, textSizeSp)
                view.setOnClickPendingIntent(R.id.widget_chip, chip.onClick)
                row.addView(R.id.widget_chip_row, view)
            }
            repeat(perRow - rowChips.size) {
                val filler = RemoteViews(context.packageName, R.layout.widget_chip)
                filler.setViewVisibility(R.id.widget_chip, View.INVISIBLE)
                row.addView(R.id.widget_chip_row, filler)
            }
            views.addView(containerId, row)
        }
    }

    private fun fetchedLabel(cache: WeatherCache, today: LocalDate): String {
        val at = zoned(cache.fetchedAtEpochMillis)
        return if (at.toLocalDate() == today) at.format(TIME) else at.format(DAY_TIME)
    }

    private fun zoned(epochMillis: Long) =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openSettings(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        MainActivity.settingsIntent(context),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
