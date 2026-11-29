package io.github.ryoko15.shukkinalarm.portal

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * 「明日の出勤時刻を取ってくる」という一連の流れの取りまとめ。
 *
 *   クールダウン/上限の判定 → 配車の取得（[DutySource]） → 記録 → 表示用の結果
 *
 * ボタンがタップされたときだけ呼ばれる。自動で巡回することはない。
 */
object ShiftFetcher {

    const val TAG = "ShiftFetcher"

    // 稼働日も出勤時刻も日本時間で決まる。端末の時計が別の地域でも「翌日」を取り違えないよう明示する
    val JST: ZoneId = ZoneId.of("Asia/Tokyo")

    /** 1回の取得の結果。[days] は対象日ごとの結果（自動セット用）、[display] は画面に出す1つにまとめたもの */
    class Outcome(val days: List<Pair<LocalDate, DutyResult>>, val display: DutyResult)

    fun fetchTomorrow(context: Context, source: DutySource): Outcome {
        val state = FetchState(context)
        val now = OffsetDateTime.now(JST)
        val today = now.toLocalDate()
        state.prune(today)

        val targets = targetDates(today)
        val results = targets.map { fetchOneDay(source, state, it, now) }
        val display = if (targets.size == 1) results[0] else combine(targets, results)
        return Outcome(targets.zip(results), display)
    }

    /**
     * 通常は翌日だけを確認する。日曜が休みの勤務を想定し、土曜日に確認するときは、
     * 翌日（日曜）に加えて翌々日（月曜）もまとめて確認する。
     */
    private fun targetDates(today: LocalDate): List<LocalDate> {
        val tomorrow = today.plusDays(1)
        return if (today.dayOfWeek == DayOfWeek.SATURDAY) {
            listOf(tomorrow, tomorrow.plusDays(1))
        } else {
            listOf(tomorrow)
        }
    }

    /** 指定した1日ぶんを、クールダウン/1日の上限を踏まえて取得する */
    private fun fetchOneDay(
        source: DutySource,
        state: FetchState,
        target: LocalDate,
        now: OffsetDateTime,
    ): DutyResult {
        if (state.shouldUseCache(target, now)) {
            return cachedResult(state, target)
        }

        return try {
            val duty = fetchChecked(source, target)
            val result = toJson(duty)
            state.recordSuccess(target, now, result)
            Log.i(TAG, "$target の出勤時刻を取得しました")
            toDutyResult(result, cached = false, fetchedAt = now.toString())
        } catch (e: DutySourceError) {
            val message = e.message ?: "取得に失敗しました"
            state.recordFailure(target, now, message)
            Log.w(TAG, "取得に失敗しました: $message")
            DutyResult.error(message, fetchedAt = now.toString())
        } catch (e: Exception) {
            // 想定外のエラーも、詳しい中身は画面に出さない（ログにだけ残す）
            Log.w(TAG, "予期しないエラーが発生しました", e)
            state.recordFailure(target, now, "予期しないエラーが発生しました")
            DutyResult.error("予期しないエラーが発生しました", fetchedAt = now.toString())
        }
    }

    /**
     * 土曜日にだけ発生する、2日ぶんの結果を、ウィジェットの1行に収まる短い形へまとめる。
     *
     * 例: 「週休 ／ 月06:30」（明日＝日曜は既に分かっている週休、明後日＝月曜が今回の本題）
     * どちらも取得できなかったときだけ全体を失敗として扱う（片方が「未確定」でも、
     * もう片方が読めていればウィジェットには結果を出す）。
     */
    private fun combine(targets: List<LocalDate>, results: List<DutyResult>): DutyResult {
        val labels = targets.zip(results).joinToString(" ／ ") { (date, result) ->
            if (date == targets.first()) shortLabel(result) else weekdayKanji(date) + shortLabel(result)
        }
        // 車番・荷主はどの日のものか分かるよう、曜日を付けて1行にまとめ、荷主の欄に入れる
        // （例: 「月 1234  サンプル石油 第1支店」）。車番の欄はこの中に含めたのでnullにする
        val details = targets.zip(results).mapNotNull { (date, result) ->
            result.detailLine()?.let { weekdayKanji(date) + " " + it }
        }
        return DutyResult(
            ok = results.any { it.ok },
            cached = results.all { it.cached },
            workdateText = null,
            departTime = labels,
            category = null,
            headline = null,
            shipper = details.joinToString(" ／ ").ifEmpty { null },
            fetchedAt = results.firstOrNull { !it.cached }?.fetchedAt ?: results.firstOrNull()?.fetchedAt,
            message = if (results.none { it.ok }) {
                results.mapNotNull { it.message }.joinToString(" / ")
            } else {
                null
            },
            // どの日の届け先か分かるよう、曜日を付ける（例: 「月 こもれび製パン 本社工場」）
            destinations = targets.zip(results).flatMap { (date, result) ->
                result.destinations.map { it.copy(name = weekdayKanji(date) + " " + it.name) }
            },
        )
    }

    /** 1日ぶんの結果を、combine() で並べても読める短さにする */
    private fun shortLabel(result: DutyResult): String {
        if (result.ok) return result.headline ?: result.category ?: result.departTime ?: "?"
        return if (result.message?.contains("確定していません") == true) "未確定" else "取得失敗"
    }

    private fun weekdayKanji(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.JAPANESE)

    /**
     * クールダウン中・1日の上限に達しているときに返す、前回の結果。
     *
     * 「今回取りにいった結果」ではないことが分かるよう、cached を立てて返す。
     */
    private fun cachedResult(state: FetchState, target: LocalDate): DutyResult {
        val last = state.lastFetch(target)
        val result = last?.result
        if (last != null && last.ok && result != null) {
            return toDutyResult(result, cached = true, fetchedAt = last.at.toString())
        }
        if (last != null && !last.ok) {
            return DutyResult.error(last.error ?: "前回の取得に失敗しました")
                .copy(cached = true, fetchedAt = last.at.toString())
        }
        return DutyResult.error("少し間隔をあけてから、もう一度お試しください").copy(cached = true)
    }

    /**
     * 配車を受け取り、目的の日のものかを確かめる。
     *
     * 受け取った配車の日付が目的の日と違うときは失敗として扱う。目的の日の配車が
     * まだ用意されていないときに、別の日のものと取り違えないため。
     */
    private fun fetchChecked(source: DutySource, target: LocalDate): Duty {
        val duty = source.fetch(target)
        if (duty.workdate != target) {
            throw DutySourceError(
                "取得した配車の稼働日が${duty.workdateText ?: "不明"}でした" +
                    "（翌日ぶんがまだ発表されていない可能性）"
            )
        }
        return duty
    }

    /** 覚えておく内容。画面に出す範囲（時刻・車番・出勤区分・荷主名・届け先の名前と扱いと車番）だけ */
    private fun toJson(duty: Duty): JSONObject = JSONObject().apply {
        put(KEY_KIND, duty.kind)
        put(KEY_WORKDATE, duty.workdate?.toString())
        put(KEY_WORKDATE_TEXT, duty.workdateText)
        put(KEY_DEPART_TIME, duty.departTime)
        put(KEY_VEHICLE, duty.vehicle)
        put(KEY_CATEGORY, duty.category)
        put(KEY_HEADLINE, duty.headline)
        put(KEY_SHIPPER, duty.shipper)
        put(
            KEY_DESTINATIONS,
            JSONArray(
                duty.destinations.map {
                    JSONObject().put(KEY_NAME, it.name).put(KEY_HANDLING, it.handling).put(KEY_VEHICLE, it.vehicle)
                },
            ),
        )
    }

    private fun toDutyResult(result: JSONObject, cached: Boolean, fetchedAt: String?) = DutyResult(
        ok = true,
        cached = cached,
        workdateText = result.stringOrNull(KEY_WORKDATE_TEXT),
        departTime = result.stringOrNull(KEY_DEPART_TIME),
        category = result.stringOrNull(KEY_CATEGORY),
        headline = result.stringOrNull(KEY_HEADLINE),
        shipper = result.stringOrNull(KEY_SHIPPER),
        fetchedAt = fetchedAt,
        message = null,
        vehicle = result.stringOrNull(KEY_VEHICLE),
        kind = result.stringOrNull(KEY_KIND),
        workdate = result.stringOrNull(KEY_WORKDATE),
        destinations = result.optJSONArray(KEY_DESTINATIONS)?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val name = item.stringOrNull(KEY_NAME) ?: return@mapNotNull null
                Destination(name, item.stringOrNull(KEY_HANDLING), item.stringOrNull(KEY_VEHICLE))
            }
        }.orEmpty(),
    )

    private fun JSONObject.stringOrNull(name: String): String? =
        if (has(name) && !isNull(name)) getString(name) else null

    private const val KEY_KIND = "kind"
    private const val KEY_WORKDATE = "workdate"
    private const val KEY_WORKDATE_TEXT = "workdate_text"
    private const val KEY_DEPART_TIME = "depart_time"
    private const val KEY_VEHICLE = "vehicle"
    private const val KEY_CATEGORY = "category"
    private const val KEY_HEADLINE = "headline"
    private const val KEY_SHIPPER = "shipper"
    private const val KEY_DESTINATIONS = "destinations"
    private const val KEY_NAME = "name"
    private const val KEY_HANDLING = "handling"
}
