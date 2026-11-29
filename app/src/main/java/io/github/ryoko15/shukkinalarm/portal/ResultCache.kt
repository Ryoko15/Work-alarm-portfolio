package io.github.ryoko15.shukkinalarm.portal

import android.content.Context
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * 直近の取得結果を覚えておき、ウィジェットが作り直されたときやアプリを開いたときも
 * 「未取得」に戻らず前回の内容を出せるようにする。
 *
 * 中身は画面に出す内容そのもの（出勤時間・車番・荷主名・自分の届け先の名前など）であり、
 * それ以上の個人情報は持たない。暗号化していない通常の
 * SharedPreferencesを使っているのはそのため。
 */
class ResultCache(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(result: DutyResult) {
        prefs.edit()
            .putBoolean(KEY_OK, result.ok)
            .putBoolean(KEY_CACHED, result.cached)
            .putString(KEY_WORKDATE_TEXT, result.workdateText)
            .putString(KEY_DEPART_TIME, result.departTime)
            .putString(KEY_CATEGORY, result.category)
            .putString(KEY_HEADLINE, result.headline)
            .putString(KEY_SHIPPER, result.shipper)
            .putString(KEY_FETCHED_AT, result.fetchedAt)
            .putString(KEY_MESSAGE, result.message)
            .putString(KEY_VEHICLE, result.vehicle)
            .putString(KEY_KIND, result.kind)
            .putString(KEY_WORKDATE, result.workdate)
            .putString(KEY_ARM_NOTE, result.armNote)
            // 届け先の名前に改行は入らない（1行の名前として受け取っている）ので、改行でつないで1つに入れる
            .putString(KEY_DESTINATIONS, result.destinations.joinToString("\n") { it.encode() }.ifEmpty { null })
            .apply()
    }

    fun load(): DutyResult? {
        if (!prefs.contains(KEY_OK)) return null
        return DutyResult(
            ok = prefs.getBoolean(KEY_OK, false),
            cached = prefs.getBoolean(KEY_CACHED, false),
            workdateText = prefs.getString(KEY_WORKDATE_TEXT, null),
            departTime = prefs.getString(KEY_DEPART_TIME, null),
            category = prefs.getString(KEY_CATEGORY, null),
            headline = prefs.getString(KEY_HEADLINE, null),
            shipper = prefs.getString(KEY_SHIPPER, null),
            fetchedAt = prefs.getString(KEY_FETCHED_AT, null),
            message = prefs.getString(KEY_MESSAGE, null),
            vehicle = prefs.getString(KEY_VEHICLE, null),
            kind = prefs.getString(KEY_KIND, null),
            workdate = prefs.getString(KEY_WORKDATE, null),
            armNote = prefs.getString(KEY_ARM_NOTE, null),
            destinations = prefs.getString(KEY_DESTINATIONS, null)?.split("\n")
                ?.mapNotNull(Destination::decode).orEmpty(),
        )
    }

    /**
     * 最後に自動でアラームをセットした配車（[AutoArm.dutyKey]）。
     *
     * 同じ配車をもう一度取得しても、張り直さないために使う。取得ボタンを押し直すたびに
     * 張り直すと、✕で1本だけ取り消したアラームが黙って戻ってきてしまう。
     */
    var lastAutoArmedKey: String?
        get() = prefs.getString(KEY_LAST_AUTO_ARMED, null)
        set(value) = prefs.edit().putString(KEY_LAST_AUTO_ARMED, value).apply()

    /**
     * ボタンがタップされて取得を始めた時刻を記録する。
     *
     * 取得を頼んだ直後、WorkManagerが内部の部品を切り替えた影響でOSがウィジェットの onUpdate
     * を呼ぶことがある。そのとき前回の結果で描き直すと、「取得中…」がすぐ「N時間前確認」に
     * 置き換わり、取得が止まったように見えてしまう。描き直す側がこの印を見て「取得中…」を
     * 出し続けられるようにするためのもの
     */
    fun markFetching(at: OffsetDateTime) {
        prefs.edit().putString(KEY_FETCHING_SINCE, at.toString()).apply()
    }

    /**
     * 取得が終わった（成功・失敗どちらでも）ら印を消す。
     *
     * 消すのは、取得を始めたときに見た印（[startedWith]）がそのまま残っているときだけ。
     * 古い取得が取り消されて終わる間に、新しいタップが付けた印まで消してしまわないため
     */
    fun clearFetching(startedWith: OffsetDateTime?) {
        if (startedWith == null) return
        if (prefs.getString(KEY_FETCHING_SINCE, null) != startedWith.toString()) return
        prefs.edit().remove(KEY_FETCHING_SINCE).apply()
    }

    /** 取得中の印が付いた時刻。付いていなければ（または読めなければ）null */
    fun fetchingSince(): OffsetDateTime? {
        val text = prefs.getString(KEY_FETCHING_SINCE, null) ?: return null
        return try {
            OffsetDateTime.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    companion object {
        /** backup_rules.xml / data_extraction_rules.xml の除外指定と名前をそろえること */
        const val PREFS_NAME = "shukkin_result_cache"
        private const val KEY_FETCHING_SINCE = "fetching_since"
        private const val KEY_LAST_AUTO_ARMED = "last_auto_armed"
        private const val KEY_OK = "ok"
        private const val KEY_CACHED = "cached"
        private const val KEY_WORKDATE_TEXT = "workdate_text"
        private const val KEY_DEPART_TIME = "depart_time"
        private const val KEY_CATEGORY = "category"
        private const val KEY_HEADLINE = "headline"
        private const val KEY_SHIPPER = "shipper"
        private const val KEY_FETCHED_AT = "fetched_at"
        private const val KEY_MESSAGE = "message"
        private const val KEY_VEHICLE = "vehicle"
        private const val KEY_KIND = "kind"
        private const val KEY_WORKDATE = "workdate"
        private const val KEY_ARM_NOTE = "arm_note"
        private const val KEY_DESTINATIONS = "destinations"
    }
}
