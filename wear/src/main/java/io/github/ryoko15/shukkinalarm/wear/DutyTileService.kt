package io.github.ryoko15.shukkinalarm.wear

import android.content.Context
import android.util.Log
import androidx.concurrent.futures.SuspendToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DeviceParametersBuilders.DeviceParameters
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.Wearable
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 配車のタイル。スマホのウィジェットの「配車」の行と同じ内容と、「配車更新」のボタンを出す。
 *
 * ボタンを押すと、スマホのアプリへ「取得して」と伝えるだけ（取得先への通信や配車の
 * 読み取りはスマホが行う）。結果はスマホから Data Layer で届き、[DutyListenerService] が
 * このタイルを描き直させる。ウォッチに届くのは出勤時刻・車番の下4桁・荷主名・いつ確認したか
 * だけで、届け先は来ない。ウォッチ側で別に保存もしない（Data Layer が持っている最新の1件を読む）。
 * 日付が変わったかは、届いた取得時刻からウォッチ側で描くたびに計算する（[DutyData.isFromAnotherDay]）。
 */
class DutyTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        SuspendToFutureAdapter.launchFuture(Dispatchers.Default) { tile(requestParams) }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> =
        SuspendToFutureAdapter.launchFuture(Dispatchers.Default) {
            ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build()
        }

    private suspend fun tile(requestParams: RequestBuilders.TileRequest): TileBuilders.Tile {
        val pressed = requestParams.currentState.lastClickableId == CLICK_FETCH
        var problem: String? = null
        if (pressed) {
            problem = requestFetch()
        }

        val summary = readSummary()
        // まだ一度も届いていない（タイルを置いた直後など）なら、今の結果を送ってもらう
        if (summary == null && !pressed) sendToPhone(GET_PATH)

        val view = when {
            problem != null -> TileView("—", "", problem)
            pressed -> TileView("取得中…", summary?.getString(KEY_DETAIL).orEmpty(), "スマホで配車表を確認しています")
            summary == null -> TileView("未取得", "", "↻ 配車更新 で取得します")
            else -> TileView.of(summary)
        }
        val device = requestParams.deviceConfiguration
        val timeline = TimelineBuilders.Timeline.Builder()
        // まだ今日の結果なら、日付が変わった瞬間に「要再確認」へ切り替わるよう、
        // 0時までの表示と0時からの表示を両方渡しておく（スマホは0時に何も送ってこないため）
        val dayChange = summary?.takeIf { problem == null && !pressed }?.let(DutyData::dayChangeMillis)
        if (summary != null && dayChange != null && dayChange > System.currentTimeMillis()) {
            timeline.addTimelineEntry(entry(layout(this, device, view), endMillis = dayChange))
            timeline.addTimelineEntry(entry(layout(this, device, TileView.anotherDay(summary)), startMillis = dayChange))
        } else {
            timeline.addTimelineEntry(entry(layout(this, device, view)))
        }
        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setTileTimeline(timeline.build())
            .build()
    }

    private fun entry(
        layout: LayoutElementBuilders.LayoutElement,
        startMillis: Long? = null,
        endMillis: Long? = null,
    ): TimelineBuilders.TimelineEntry {
        val builder = TimelineBuilders.TimelineEntry.Builder()
            .setLayout(LayoutElementBuilders.Layout.Builder().setRoot(layout).build())
        if (startMillis != null || endMillis != null) {
            val validity = TimelineBuilders.TimeInterval.Builder()
            startMillis?.let { validity.setStartMillis(it) }
            endMillis?.let { validity.setEndMillis(it) }
            builder.setValidity(validity.build())
        }
        return builder.build()
    }

    /**
     * スマホへ取得を頼む。うまく頼めなければ、画面に出す理由を返す。
     *
     * 続けて押されても、[MIN_INTERVAL_MILLIS] の間は頼み直さない（スマホ側にも
     * クールダウンと1日の上限があるが、ここでも重ねて抑える）。
     */
    private suspend fun requestFetch(): String? {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_REQUEST, 0L) in 0 until MIN_INTERVAL_MILLIS) return null
        val sent = sendToPhone(FETCH_PATH)
        if (sent == 0) return "スマホとつながっていません"
        prefs.edit().putLong(KEY_LAST_REQUEST, now).apply()
        return null
    }

    /** つながっているスマホへ送る。送れた台数を返す */
    private suspend fun sendToPhone(path: String): Int {
        return try {
            val nodes = Wearable.getNodeClient(this).connectedNodes.await()
            val messages = Wearable.getMessageClient(this)
            nodes.count { node ->
                runCatching { messages.sendMessage(node.id, path, ByteArray(0)).await() }.isSuccess
            }
        } catch (e: Exception) {
            Log.i(TAG, "スマホへ送れませんでした: ${e.javaClass.simpleName}")
            0
        }
    }

    /** スマホから届いている最新の結果。まだ無ければnull */
    private suspend fun readSummary(): DataMap? = DutyData.read(this)

    /**
     * タイルに出す段（日付・大きい文字・車番と荷主・いつ確認したか）。
     * [date] は大きい文字の上に小さく出す。丸い画面では「11月12日 04:15」を
     * 大きい文字1行に収めきれず時刻が見切れるため、日付と時刻を分けている。
     */
    private data class TileView(val main: String, val detail: String, val note: String, val date: String = "") {
        companion object {
            fun of(summary: DataMap): TileView {
                if (summary.getBoolean(KEY_FETCHING)) {
                    return TileView("取得中…", summary.getString(KEY_DETAIL).orEmpty(), "スマホで配車表を確認しています")
                }
                // 日付が変わったら、昨日の「明日」を今日の予定のように出さない（スマホのウィジェットと同じ）
                if (DutyData.isFromAnotherDay(summary)) return anotherDay(summary)
                // いつ確認したかは、成功でも失敗でも必ず出す（押したのに取り直したのか分からなくなるため）。
                // 描くたびに取得時刻から作り直す
                val checked = checkedLabel(summary.getString(KEY_FETCHED_AT).orEmpty())
                val note = listOf(summary.getString(KEY_NOTE).orEmpty(), checked)
                    .filter { it.isNotEmpty() }
                    .joinToString("\n")
                val (date, main) = splitDateTime(shortMain(summary.getString(KEY_MAIN).orEmpty()))
                return TileView(main, summary.getString(KEY_DETAIL).orEmpty(), note, date)
            }

            /** 日付が変わったときの表示。時刻・車番・荷主は出さず、取り直しを促す */
            fun anotherDay(summary: DataMap): TileView =
                TileView(DutyData.ANOTHER_DAY_MAIN, "", DutyData.anotherDayNote(summary))

            /** 「配車 06:00」「配車：取得失敗」の「配車」は見出しに出しているので外す */
            private fun shortMain(main: String): String =
                main.removePrefix("配車").trimStart(' ', '：').ifEmpty { "—" }

            /** 「11月12日 04:15」を（"11月12日", "04:15"）に分ける。時刻で終わらなければそのまま */
            private fun splitDateTime(main: String): Pair<String, String> {
                val match = TRAILING_TIME.find(main) ?: return "" to main
                return main.substring(0, match.range.first).trim() to match.value.trim()
            }

            private val TRAILING_TIME = Regex("\\s*\\d{1,2}:\\d{2}$")

            /** いつの結果か。今日なら時刻だけ、別の日なら日付も付ける */
            private fun checkedLabel(fetchedAt: String): String {
                val at = runCatching { OffsetDateTime.parse(fetchedAt) }.getOrNull() ?: return ""
                val local = at.atZoneSameInstant(ZoneId.systemDefault())
                val pattern = if (local.toLocalDate() == LocalDate.now()) "HH:mm" else "M/d HH:mm"
                return local.format(DateTimeFormatter.ofPattern(pattern)) + " 確認"
            }
        }
    }

    private fun layout(context: Context, device: DeviceParameters, view: TileView): LayoutElementBuilders.LayoutElement {
        val fetch = ModifiersBuilders.Clickable.Builder()
            .setId(CLICK_FETCH)
            .setOnClick(ActionBuilders.LoadAction.Builder().build())
            .build()

        // 日付・時刻・車番と荷主の部分をタップすると、届け先まで載った詳細画面を開く。
        // 文字だけでなくこのまとまり全体を押せるようにして、小さい画面でも指が当たりやすくする
        val openDetail = ModifiersBuilders.Clickable.Builder()
            .setId(CLICK_DETAIL)
            .setOnClick(
                ActionBuilders.LaunchAction.Builder()
                    .setAndroidActivity(
                        ActionBuilders.AndroidActivity.Builder()
                            .setPackageName(context.packageName)
                            .setClassName(DutyDetailActivity::class.java.name)
                            .build(),
                    )
                    .build(),
            )
            .build()
        val headline = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .setModifiers(ModifiersBuilders.Modifiers.Builder().setClickable(openDetail).build())
        if (view.date.isNotEmpty()) {
            headline.addContent(text(context, view.date, Typography.TYPOGRAPHY_CAPTION1, WHITE, maxLines = 1))
        }
        headline.addContent(text(context, view.main, Typography.TYPOGRAPHY_DISPLAY3, WHITE, maxLines = 1))
        if (view.detail.isNotEmpty()) {
            headline.addContent(spacer())
            // 「1234→5678  サンプル石油 第1支店」は車番と荷主の間（2つの空白）で行を分け、
            // 荷主名が「（株）」の途中から折り返されないようにする。荷主名は一段小さい文字で1行に収め、
            // 入りきらなければ末尾を「…」にする（全文はタップで開く詳細画面で読める）。
            // 2行にすると、下の「◯◯:◯◯ 確認」が画面からはみ出して消えるため
            val vehicleAndShipper = view.detail.split("  ", limit = 2)
            if (vehicleAndShipper.size == 2) {
                headline.addContent(text(context, vehicleAndShipper[0], Typography.TYPOGRAPHY_CAPTION1, WHITE, maxLines = 1))
                headline.addContent(text(context, vehicleAndShipper[1], Typography.TYPOGRAPHY_CAPTION2, WHITE, maxLines = 1))
            } else {
                headline.addContent(text(context, view.detail, Typography.TYPOGRAPHY_CAPTION1, WHITE, maxLines = 2))
            }
        }

        val content = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(headline.build())
        if (view.note.isNotEmpty()) {
            content.addContent(spacer())
            // 失敗の理由（2行になりうる）＋いつ確認したか の3行まで
            content.addContent(text(context, view.note, Typography.TYPOGRAPHY_CAPTION2, GRAY, maxLines = 3))
        }

        return PrimaryLayout.Builder(device)
            .setPrimaryLabelTextContent(text(context, "配車", Typography.TYPOGRAPHY_CAPTION1, MUSTARD, maxLines = 1))
            .setContent(content.build())
            .setPrimaryChipContent(CompactChip.Builder(context, "↻ 配車更新", fetch, device).build())
            .build()
    }

    private fun text(context: Context, value: String, typography: Int, color: Int, maxLines: Int) =
        Text.Builder(context, value)
            .setTypography(typography)
            .setColor(argb(color))
            .setMaxLines(maxLines)
            .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
            .build()

    private fun spacer() = LayoutElementBuilders.Spacer.Builder().setHeight(dp(2f)).build()

    private companion object {
        const val TAG = "ShukkinWear"
        const val RESOURCES_VERSION = "1"
        const val CLICK_FETCH = "fetch"
        const val CLICK_DETAIL = "detail"

        // スマホ側（app モジュールの WearSync）と合わせること
        const val FETCH_PATH = "/duty/fetch"
        const val GET_PATH = "/duty/get"
        const val KEY_MAIN = DutyData.KEY_MAIN
        const val KEY_DETAIL = DutyData.KEY_DETAIL
        const val KEY_NOTE = DutyData.KEY_NOTE
        const val KEY_FETCHED_AT = DutyData.KEY_FETCHED_AT
        const val KEY_FETCHING = DutyData.KEY_FETCHING

        const val PREFS = "tile"
        const val KEY_LAST_REQUEST = "last_request_at"
        const val MIN_INTERVAL_MILLIS = 30_000L

        const val WHITE = 0xFFFFFFFF.toInt()
        const val GRAY = 0xFFB0B0B0.toInt()
        const val MUSTARD = 0xFFD4A72C.toInt()
    }
}
