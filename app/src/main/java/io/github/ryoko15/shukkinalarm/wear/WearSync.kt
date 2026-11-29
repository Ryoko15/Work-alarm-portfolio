package io.github.ryoko15.shukkinalarm.wear

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import io.github.ryoko15.shukkinalarm.portal.DutySummary
import io.github.ryoko15.shukkinalarm.portal.FetchShiftWorker
import io.github.ryoko15.shukkinalarm.portal.ResultCache

/**
 * ウォッチ（Pixel Watch のタイル）へ、配車の取得結果を渡す。
 *
 * 渡すのはウィジェットの「配車」の行と同じ範囲（出勤時刻・車番の下4桁・荷主名と、
 * いつ確認したか・失敗の理由）に加え、ウォッチの詳細画面に出す稼働日と届け先の一覧。
 * 届け先は、スマホのダイアログと同じく「名前\t扱い\t車番の下4桁」の形で1件ずつ送る。
 *
 * 受け渡しは Google Play 開発者サービスの Data Layer（ペア設定済みのウォッチとの
 * 暗号化された通信）を使う。同じパッケージ名・同じ署名のアプリどうしでしか読めない。
 */
object WearSync {

    /** ウォッチ側（wear モジュールの DutyTileService）と合わせること */
    const val SUMMARY_PATH = "/duty/summary"
    const val FETCH_PATH = "/duty/fetch"
    const val GET_PATH = "/duty/get"

    private const val KEY_MAIN = "main"
    private const val KEY_DETAIL = "detail"
    private const val KEY_NOTE = "note"
    private const val KEY_FETCHED_AT = "fetched_at"
    private const val KEY_FETCHING = "fetching"
    private const val KEY_OK = "ok"
    private const val KEY_STAMP = "stamp"
    private const val KEY_WORKDATE = "workdate_text"
    private const val KEY_DESTINATIONS = "destinations"

    /** 今の取得結果をウォッチへ送る。ウォッチが無い・つながっていないときは何もしない */
    fun push(context: Context) {
        val app = context.applicationContext
        val cache = ResultCache(app)
        val result = cache.load()
        val fetching = FetchShiftWorker.isFetching(cache.fetchingSince())
        val summary = DutySummary.of(result, fetching)

        val request = PutDataMapRequest.create(SUMMARY_PATH).apply {
            dataMap.putString(KEY_MAIN, summary.main)
            dataMap.putString(KEY_DETAIL, summary.detail.orEmpty())
            // 失敗の理由だけを渡す。自動セットの結果などはスマホで見る
            dataMap.putString(KEY_NOTE, if (result != null && !result.ok && !fetching) result.message.orEmpty() else "")
            dataMap.putString(KEY_FETCHED_AT, result?.fetchedAt.orEmpty())
            dataMap.putBoolean(KEY_FETCHING, fetching)
            dataMap.putBoolean(KEY_OK, result?.ok == true)
            // ウォッチの詳細画面用。取得に成功した結果のときだけ送る（失敗や取得中は空）
            val detail = result?.takeIf { it.ok && !fetching }
            dataMap.putString(KEY_WORKDATE, detail?.workdateText.orEmpty())
            dataMap.putStringArrayList(
                KEY_DESTINATIONS,
                ArrayList(detail?.destinations.orEmpty().map { it.encode() }),
            )
            // 中身が同じでもウォッチに届いたことが分かるよう、毎回変える
            dataMap.putLong(KEY_STAMP, System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()

        runCatching {
            Wearable.getDataClient(app).putDataItem(request)
                .addOnFailureListener { Log.i(TAG, "ウォッチへ送れませんでした: ${it.javaClass.simpleName}") }
        }.onFailure { Log.i(TAG, "ウォッチへ送れませんでした: ${it.javaClass.simpleName}") }
    }

    private const val TAG = "ShukkinWear"
}
