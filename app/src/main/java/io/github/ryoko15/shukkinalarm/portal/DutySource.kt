package io.github.ryoko15.shukkinalarm.portal

import java.time.LocalDate

/**
 * 1日ぶんの自分の配車。アプリの他の部分（自動セット・ウィジェット・ウォッチ）は、
 * 配車がどこから来たかを知らず、この形だけを受け取る。
 */
data class Duty(
    val kind: String, // 'driving'（配車あり） / 'listed'（乗務なし・休日） / 'notfound'
    val workdate: LocalDate?,
    val workdateText: String? = null, // '2026年09月02日(水)'
    val departTime: String? = null, // '09月02日 06:30'
    val vehicle: String? = null, // 'サンプル１００あ１２３４'
    val category: String? = null, // '週休' '年次有給休暇' など
    val shipper: String? = null, // 'サンプル石油 第1支店'
    val destinations: List<Destination> = emptyList(), // 届け先と扱い。上からの順
) {
    /** ウィジェットに大きく出す短い一言 */
    val headline: String
        get() {
            if (departTime != null) {
                // '09月02日 06:30' のうち時刻だけ
                val match = DUTY_TIME.find(departTime)
                if (match != null) return match.groupValues[2]
            }
            if (category != null) return category
            if (kind == "notfound") return "該当なし"
            return "不明"
        }

    private companion object {
        val DUTY_TIME = Regex("([0-9]{1,2}月[0-9]{1,2}日)[\\s\\u3000]*([0-9]{1,2}:[0-9]{2})")
    }
}

/**
 * 配車の取り出し口。
 *
 * 実際に配車を受け取る実装を、ここに差し込める作りにしている。
 * 公開版には、架空の配車を返す [SampleDutySource] だけを入れている。
 */
interface DutySource {
    /** [target] の日の自分の配車を返す。取れなければ [DutySourceError] を投げる */
    fun fetch(target: LocalDate): Duty
}

/** 取得に失敗したときの理由。メッセージはそのまま画面に出すので、日本語で利用者向けに書く */
class DutySourceError(message: String) : Exception(message)
