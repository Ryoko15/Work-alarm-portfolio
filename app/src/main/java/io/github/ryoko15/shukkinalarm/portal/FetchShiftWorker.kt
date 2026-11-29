package io.github.ryoko15.shukkinalarm.portal

import android.content.Context
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.ryoko15.shukkinalarm.wear.WearSync
import io.github.ryoko15.shukkinalarm.widget.AlarmWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.OffsetDateTime

/**
 * 取得ボタン（ウィジェットの「↻ 配車」・アプリの「配車表から取得」のどちらでも）がタップされたときに1回だけ動く。
 *
 * ブロードキャストレシーバの中で直接通信すると OS の短いタイムアウトに引っかかるため、
 * 実際の取得は WorkManager 経由のここに任せる。
 * 定期実行の設定はしていない＝タップされない限り一切動かない。
 *
 *   取得 → 自動セット（[AutoArm]） → 結果を保存 → ウィジェットを描き直す
 */
class FetchShiftWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val cache = ResultCache(context)
        // タップのときに付けられた「取得中」の印。終わったらこれと同じものだけを外す
        val fetchingMark = cache.fetchingSince()

        val result = try {
            // 公開版では架空の配車を返す見本を使う（DutySource.kt の説明を参照）
            val outcome = withContext(Dispatchers.IO) {
                ShiftFetcher.fetchTomorrow(context, SampleDutySource)
            }
            // 自動セットに失敗しても、取得できた出勤時刻は画面に出す
            val note = try {
                AutoArm.apply(context, outcome.days)
            } catch (e: Exception) {
                Log.w(ShiftFetcher.TAG, "自動セットに失敗しました", e)
                "アラームの自動セットに失敗しました。手動でセットしてください"
            }
            outcome.display.copy(armNote = note)
        } finally {
            // 成功・失敗・途中で止められた、のどれでも「取得中」の印は必ず外す。
            // 外し忘れると、描き直しのたびに「取得中…」が出続けてしまう
            cache.clearFetching(fetchingMark)
        }

        cache.save(result)
        AlarmWidgetProvider.update(context)
        WearSync.push(context)
        if (inputData.getBoolean(KEY_TOAST, false)) {
            val text = result.armNote ?: result.message
            if (text != null) {
                withContext(Dispatchers.Main) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
            }
        }
        return if (result.ok) Result.success() else Result.failure()
    }

    companion object {
        private const val KEY_TOAST = "toast"

        /** 取得の仕事につける名前。同じ名前の仕事は同時に1つしか動かない */
        private const val UNIQUE_WORK_NAME = "fetch_shift"

        /** 「取得中」の印を信用する長さ。通信のタイムアウト（30秒×数回）より十分長くとる */
        private const val FETCHING_TIMEOUT_MINUTES = 5L

        /**
         * 取得を頼む。ウィジェットからもアプリからもここを通す。
         *
         * @param toast 終わったら結果をトーストで出すか（ウィジェットから。アプリは画面に出す）
         */
        fun enqueue(context: Context, toast: Boolean) {
            val cache = ResultCache(context)
            // 印を付け直す前に、すでに取得中だったかを見ておく（下の重複防止で使う）
            val alreadyFetching = isFetching(cache.fetchingSince())

            // 「取得中」の印は、仕事を頼むより先に付ける。頼んだ直後にOSがウィジェットの
            // onUpdate() を呼んでも、印を見て「取得中…」のまま描けるようにするため。
            // すでに取得中なら付け直さない（動いている仕事が、自分の付けた印を外せるように）
            if (!alreadyFetching) cache.markFetching(OffsetDateTime.now())

            val request = OneTimeWorkRequestBuilder<FetchShiftWorker>()
                .setInputData(workDataOf(KEY_TOAST to toast))
            // 普通の仕事として頼むと、OSが「急がない仕事」として後回しにすることがあり、
            // タップしてもすぐには動かないことがある。
            // 人がボタンを押した結果なので「急ぎの仕事（expedited）」として頼み、すぐ動かす。
            // 急ぎの枠を使い切っていたら普通の仕事として動く
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                request.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }

            // 取得中にもう一度押されても、同じ取得を二重に走らせない（KEEP＝今動いている方を続ける）。
            // 取得中でないのに前の仕事が残っている（後回しにされたまま等）ときは、それを待たず
            // 今回の仕事に置き換える（REPLACE）
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (alreadyFetching) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                request.build(),
            )
            // ウォッチのタイルにも「取得中…」を出す（どこから頼まれた取得でも）
            WearSync.push(context)
        }

        /**
         * 「取得中」の印が今も有効か。印が付いてから [FETCHING_TIMEOUT_MINUTES] 分を
         * 超えていたら、途中でアプリが強制終了されるなどして消えずに残ったものとみなす
         */
        fun isFetching(since: OffsetDateTime?): Boolean {
            if (since == null) return false
            val minutes = Duration.between(since, OffsetDateTime.now()).toMinutes()
            return minutes in 0 until FETCHING_TIMEOUT_MINUTES
        }
    }
}
