package io.github.ryoko15.shukkinalarm.portal

import java.time.Duration
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/**
 * 取得結果の古さ。ウィジェットとホーム画面の両方が、描き直すたびにここで計算する。
 *
 * 保存したときのフラグ（cached など）で古さを決めると、何時間も前の失敗や、
 * 日付が変わって「明日」が別の日を指すようになった結果が、今の状態のように出続けてしまう。
 * それを防ぐため、表示のたびに取得時刻から計算する。
 */
object DutyFreshness {

    /** この分数より古い失敗結果は、そのまま繰り返し表示せず再確認を促す */
    const val STALE_FAILURE_MINUTES = 20L

    fun parse(iso: String?): OffsetDateTime? {
        if (iso.isNullOrEmpty()) return null
        return try {
            OffsetDateTime.parse(iso)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** 取得時刻から、いままでの経過分数。取得時刻が無ければnull */
    fun minutesSince(iso: String?, now: OffsetDateTime = OffsetDateTime.now()): Long? {
        val at = parse(iso) ?: return null
        return Duration.between(at, now).toMinutes().coerceAtLeast(0)
    }

    /** 確認した日（日本時間）が今日と違うか。「明日」は確認した日から見た明日なので、もう当てにならない */
    fun isFromAnotherDay(iso: String?, today: LocalDate = LocalDate.now(ShiftFetcher.JST)): Boolean {
        val at = parse(iso) ?: return false
        return at.atZoneSameInstant(ShiftFetcher.JST).toLocalDate() != today
    }

    /** "9/24 17:25" のような、日付つきの短い取得時刻 */
    fun formatDateTime(iso: String?): String {
        val at = parse(iso)?.atZoneSameInstant(ShiftFetcher.JST) ?: return "不明"
        return "%d/%d %02d:%02d".format(at.monthValue, at.dayOfMonth, at.hour, at.minute)
    }

    fun elapsedLabel(minutes: Long): String = when {
        minutes < 1 -> "たった今"
        minutes < 60 -> "${minutes}分前"
        else -> "${minutes / 60}時間${minutes % 60}分前"
    }
}
