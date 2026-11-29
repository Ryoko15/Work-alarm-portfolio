package io.github.ryoko15.shukkinalarm.portal

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 架空の配車を返す見本の実装（公開版用）。
 *
 * 通信はせず、日付から決まった配車を組み立てて返す。同じ日付なら何度呼んでも同じ結果になるので、
 * ウィジェット・自動セット・ウォッチ連携の動きを、実データなしで繰り返し確かめられる。
 * 車番・荷主・届け先は、すべて実在しない名前にしている。
 */
object SampleDutySource : DutySource {

    /** 見本の1日。荷主名は、設定の「荷物の種類」の初期の語（サンプル石油 など）に当たるようにしてある */
    private data class Pattern(
        val time: String,
        val vehicle: String,
        val shipper: String,
        val destinations: List<Destination>,
    )

    private val PATTERNS = listOf(
        Pattern(
            time = "06:30",
            vehicle = "サンプル１００あ１２３４",
            shipper = "サンプル石油 第1支店",
            destinations = listOf(
                Destination("みどり町 給油所", "通常"),
                Destination("あおぞら運輸 車庫", "置卸"),
            ),
        ),
        Pattern(
            time = "04:45",
            vehicle = "サンプル１００あ５６７８",
            shipper = "サンプルガス 南営業所",
            destinations = listOf(Destination("ひかり工業 第2工場", "通常")),
        ),
        Pattern(
            time = "08:15",
            vehicle = "サンプル１００い９０１２",
            shipper = "サンプル食品 物流センター",
            destinations = listOf(
                Destination("こもれび製パン 本社工場", "通常"),
                Destination("ほしぞら食品 倉庫", "積置"),
            ),
        ),
    )

    private val WORKDATE_TEXT = DateTimeFormatter.ofPattern("yyyy年MM月dd日(E)", Locale.JAPANESE)
    private val MONTH_DAY = DateTimeFormatter.ofPattern("MM月dd日")

    override fun fetch(target: LocalDate): Duty {
        val workdateText = target.format(WORKDATE_TEXT)
        // 日曜日は休みの見本（乗務なしの日の表示と、自動セットが何もしない動きを見せるため）
        if (target.dayOfWeek == DayOfWeek.SUNDAY) {
            return Duty(kind = "listed", workdate = target, workdateText = workdateText, category = "週休")
        }
        val pattern = PATTERNS[target.dayOfYear % PATTERNS.size]
        return Duty(
            kind = "driving",
            workdate = target,
            workdateText = workdateText,
            departTime = "${target.format(MONTH_DAY)} ${pattern.time}",
            vehicle = pattern.vehicle,
            shipper = pattern.shipper,
            destinations = pattern.destinations,
        )
    }
}
