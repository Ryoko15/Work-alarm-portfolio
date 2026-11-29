package io.github.ryoko15.shukkinalarm.wear

import android.util.Log
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import io.github.ryoko15.shukkinalarm.portal.FetchShiftWorker
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import kotlinx.coroutines.runBlocking

/**
 * ウォッチのタイルから届く頼みごとを受ける。
 *
 *   /duty/fetch … 「配車更新」が押された。ウィジェットの「↻ 配車」と同じ取得を頼む
 *   /duty/get   … タイルが表示された。今の結果を送り直す
 *
 * 呼び出せるのは、ペア設定済みのウォッチの、同じパッケージ名・同じ署名のアプリだけ。
 * 取得の回数はウィジェットからと同じく [io.github.ryoko15.shukkinalarm.portal.FetchState] の
 * クールダウンと1日の上限で抑えられる。
 */
class WearRequestService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            WearSync.FETCH_PATH -> {
                Log.i(TAG, "ウォッチから配車の取得を頼まれました")
                // 取得中の印を付けてからウォッチへも知らせる（enqueue の中で送る）
                FetchShiftWorker.enqueue(applicationContext, toast = false)
                // ここは Play 開発者サービスの裏のスレッドで呼ばれるので、待ってよい
                runBlocking { AlarmWidgetProvider.update(applicationContext) }
            }
            WearSync.GET_PATH -> WearSync.push(applicationContext)
        }
    }

    private companion object {
        const val TAG = "ShukkinWear"
    }
}
