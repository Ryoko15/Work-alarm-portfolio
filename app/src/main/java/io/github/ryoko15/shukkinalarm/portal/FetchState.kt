package io.github.ryoko15.shukkinalarm.portal

import android.content.Context
import android.util.Log
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * オンデマンド取得のクールダウンとキャッシュ。
 *
 * ウィジェットのボタン連打や、
 * アプリの不具合による再試行で取得先に負荷をかけすぎないための安全弁。
 * 直近の取得結果をしばらく覚えておき、クールダウン中や1日の上限を超えたときは
 * 取得先に行かず、この結果を使い回す。
 *
 * ここに書く「結果」は、そもそもウィジェットへ表示する内容そのもの
 * （稼働日・指定出勤時刻・車番・出勤区分・荷主名・自分の届け先の名前）であり、それ以上のもの
 * は書かない。
 */
class FetchState(context: Context) {

    private val file = File(context.filesDir, STATE_FILE)
    private val days: JSONObject = readDays()

    /** その日、最後に試した取得の記録 */
    class LastFetch(
        val at: OffsetDateTime,
        val ok: Boolean,
        val result: JSONObject?,
        val error: String?,
    )

    private fun readDays(): JSONObject {
        if (!file.exists()) return JSONObject()
        return try {
            JSONObject(file.readText(Charsets.UTF_8)).optJSONObject(KEY_DAYS) ?: JSONObject()
        } catch (e: JSONException) {
            // 壊れていたら作り直す。ここに大事なものは入っていない
            Log.w(ShiftFetcher.TAG, "取得状態のファイルが壊れていたので作り直します", e)
            JSONObject()
        } catch (e: IOException) {
            Log.w(ShiftFetcher.TAG, "取得状態のファイルを読めませんでした", e)
            JSONObject()
        }
    }

    private fun save() {
        try {
            file.writeText(JSONObject().put(KEY_DAYS, days).toString(), Charsets.UTF_8)
        } catch (e: IOException) {
            // 保存できなくても取得そのものは成立している。次回クールダウンが効かないだけ
            Log.w(ShiftFetcher.TAG, "取得状態を保存できませんでした", e)
        }
    }

    private fun dayOf(date: LocalDate): JSONObject {
        val key = date.toString()
        return days.optJSONObject(key) ?: JSONObject().also { days.put(key, it) }
    }

    fun attemptsFor(date: LocalDate): Int = dayOf(date).optInt(KEY_ATTEMPTS, 0)

    fun lastFetch(date: LocalDate): LastFetch? {
        val day = dayOf(date)
        val at = day.optString(KEY_LAST_ATTEMPT_AT).ifEmpty { return null }
        val parsed = try {
            OffsetDateTime.parse(at)
        } catch (e: DateTimeParseException) {
            return null
        }
        return LastFetch(
            at = parsed,
            ok = day.optBoolean(KEY_OK, false),
            result = day.optJSONObject(KEY_RESULT),
            error = day.optString(KEY_ERROR).ifEmpty { null },
        )
    }

    /**
     * 取得先へ行かずキャッシュを返すべきなら true。
     *
     * クールダウン中（連打対策）か、その日の上限に達している（暴走対策）ときに true になる。
     */
    fun shouldUseCache(date: LocalDate, now: OffsetDateTime): Boolean {
        if (attemptsFor(date) >= DAILY_LIMIT) return true
        val last = lastFetch(date) ?: return false
        return Duration.between(last.at, now).seconds < COOLDOWN_SECONDS
    }

    fun recordSuccess(date: LocalDate, now: OffsetDateTime, result: JSONObject) {
        val day = dayOf(date)
        day.put(KEY_ATTEMPTS, day.optInt(KEY_ATTEMPTS, 0) + 1)
        day.put(KEY_LAST_ATTEMPT_AT, now.toString())
        day.put(KEY_OK, true)
        day.put(KEY_RESULT, result)
        day.remove(KEY_ERROR)
        save()
    }

    fun recordFailure(date: LocalDate, now: OffsetDateTime, error: String) {
        val day = dayOf(date)
        day.put(KEY_ATTEMPTS, day.optInt(KEY_ATTEMPTS, 0) + 1)
        day.put(KEY_LAST_ATTEMPT_AT, now.toString())
        day.put(KEY_OK, false)
        day.put(KEY_ERROR, error.take(200))
        save()
    }

    /** 古い日の記録を捨てる（増え続けないように） */
    fun prune(today: LocalDate) {
        val limit = today.minusDays(KEEP_DAYS).toString()
        val stale = mutableListOf<String>()
        for (key in days.keys()) {
            if (key < limit) stale.add(key)
        }
        for (key in stale) days.remove(key)
        if (stale.isNotEmpty()) save()
    }

    companion object {
        /** この秒数の間は取得先へ行かず前回の結果を使い回す（連打対策） */
        const val COOLDOWN_SECONDS = 90L

        /** 1日に取得先へ行ってよい最大回数（暴走対策。超えたら前回の結果を使い回す） */
        const val DAILY_LIMIT = 20

        /** 状態を残す日数。これより古い日は捨てる */
        private const val KEEP_DAYS = 14L

        private const val STATE_FILE = "fetch_state.json"
        private const val KEY_DAYS = "days"
        private const val KEY_ATTEMPTS = "attempts"
        private const val KEY_LAST_ATTEMPT_AT = "last_attempt_at"
        private const val KEY_OK = "ok"
        private const val KEY_RESULT = "result"
        private const val KEY_ERROR = "error"
    }
}
