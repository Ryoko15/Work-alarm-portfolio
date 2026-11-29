package io.github.ryoko15.shukkinalarm.wear

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.DataItemBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * スマホから Data Layer で届いた配車の結果を読む。タイル（[DutyTileService]）と
 * 詳細画面（[DutyDetailActivity]）の両方が使う。ウォッチ側では別に保存しない。
 */
internal object DutyData {

    // スマホ側（app モジュールの WearSync）と合わせること
    const val SUMMARY_PATH = "/duty/summary"
    const val KEY_MAIN = "main"
    const val KEY_DETAIL = "detail"
    const val KEY_NOTE = "note"
    const val KEY_FETCHED_AT = "fetched_at"
    const val KEY_FETCHING = "fetching"
    const val KEY_OK = "ok"
    const val KEY_STAMP = "stamp"
    const val KEY_WORKDATE = "workdate_text"
    const val KEY_DESTINATIONS = "destinations"

    /** スマホから届いている最新の結果。まだ無ければnull */
    suspend fun read(context: Context): DataMap? {
        return try {
            latest(request(context).await())
        } catch (e: Exception) {
            Log.i("ShukkinWear", "結果を読めませんでした: ${e.javaClass.simpleName}")
            null
        }
    }

    /** 届いている結果を読む問い合わせ。画面からは結果を待たずにリスナーで受け取る */
    fun request(context: Context): Task<DataItemBuffer> =
        Wearable.getDataClient(context).getDataItems(Uri.parse("wear://*$SUMMARY_PATH"))

    /** 届いている結果のうち最新の1件（使い終わった buffer はここで解放する） */
    fun latest(buffer: DataItemBuffer): DataMap? = try {
        buffer.map { DataMapItem.fromDataItem(it).dataMap }.maxByOrNull { it.getLong(KEY_STAMP) }
    } finally {
        buffer.release()
    }

    /** 届け先1件。スマホの Destination と同じ「名前\t扱い\t車番の下4桁」の形を読む */
    data class Stop(val name: String, val handling: String?, val vehicle: String?)

    fun stops(summary: DataMap): List<Stop> =
        summary.getStringArrayList(KEY_DESTINATIONS).orEmpty().mapNotNull { line ->
            val parts = line.split('\t')
            val name = parts[0].ifEmpty { return@mapNotNull null }
            Stop(name, parts.getOrNull(1)?.ifEmpty { null }, parts.getOrNull(2)?.ifEmpty { null })
        }

    /** スマホの DutyFreshness と同じく、日付は日本時間で数える */
    private val JST: ZoneId = ZoneId.of("Asia/Tokyo")

    /** 取得に成功した結果の取得時刻（日本時間）。取得中・失敗・時刻なしならnull */
    private fun okFetchedAt(summary: DataMap): ZonedDateTime? {
        if (summary.getBoolean(KEY_FETCHING) || !summary.getBoolean(KEY_OK)) return null
        val iso = summary.getString(KEY_FETCHED_AT).orEmpty()
        return runCatching { OffsetDateTime.parse(iso) }.getOrNull()?.atZoneSameInstant(JST)
    }

    /**
     * 確認した日（日本時間）が今日と違うか。スマホのウィジェットと同じく、成功した結果だけが対象。
     * スマホは取得したときにしか送ってこないので、ウォッチ側で描くたびに取得時刻から計算する。
     */
    fun isFromAnotherDay(summary: DataMap, today: LocalDate = LocalDate.now(JST)): Boolean {
        val at = okFetchedAt(summary) ?: return false
        return at.toLocalDate() != today
    }

    /** まだ今日の結果なら、日付が変わる時刻（翌日0時、日本時間）。対象外ならnull */
    fun dayChangeMillis(summary: DataMap): Long? {
        val at = okFetchedAt(summary) ?: return null
        return at.toLocalDate().plusDays(1).atStartOfDay(JST).toInstant().toEpochMilli()
    }

    /** スマホのウィジェットと同じ注意文。括弧の中が折り返さないよう括弧の前で改行する */
    fun anotherDayNote(summary: DataMap): String {
        val at = runCatching { OffsetDateTime.parse(summary.getString(KEY_FETCHED_AT).orEmpty()) }
            .getOrNull()?.atZoneSameInstant(JST)
        val label = at?.let { "%d/%d %02d:%02d".format(it.monthValue, it.dayOfMonth, it.hour, it.minute) } ?: "不明"
        return "日付が変わりました\n（前回確認 $label）"
    }

    /** スマホのウィジェットと同じ見出し（タイルでは「配車」を外して出す） */
    const val ANOTHER_DAY_MAIN = "要再確認"
}
