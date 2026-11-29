package io.github.ryoko15.shukkinalarm.portal

import io.github.ryoko15.shukkinalarm.domain.AutoArmPlanner

/**
 * ウィジェットの「配車」の行に出す内容。[main] は時刻、[detail] は車番の下4桁と荷主名（配車がある日だけ）、
 * [note] はいつ確認したか（1行目）と自動セットの結果（2行目）。
 *
 * 古さはここで、描くたびに取得時刻から計算する（[DutyFreshness]）。
 */
data class DutySummary(val main: String, val note: String, val detail: String? = null) {

    companion object {
        /**
         * 自動セットに成功したときのnote（「荷物「高圧ガス」で自動セット：アラームを5本セットしました…」）。
         * トーストにはこのまま出すが、ウィジェットでは「高圧ガスでセット」まで縮める。
         * 何本セットしたかは、すぐ下の「セット中 5本」の行で分かるため。
         */
        private val ARMED_NOTE = Regex("^荷物「([^」]+)」で自動セット：アラームを\\d+本セットしました")

        /** セットしようとしてできなかったとき。理由は残し、荷物名の部分だけ短くする。 */
        private val CARGO_IN_NOTE = Regex("荷物「[^」]+」で自動セット")

        fun of(result: DutyResult?, fetching: Boolean): DutySummary {
            if (fetching) return DutySummary("配車を取得中…", "取れたらアラームを自動でセットします")
            if (result == null) {
                return DutySummary("配車：未取得", "↻ 配車 で取得すると、アラームを自動でセット")
            }
            val minutes = DutyFreshness.minutesSince(result.fetchedAt)
            if (!result.ok) {
                val note = when {
                    minutes == null -> result.message.orEmpty()
                    minutes >= DutyFreshness.STALE_FAILURE_MINUTES ->
                        "前回確認から${DutyFreshness.elapsedLabel(minutes)}。↻ 配車 で再確認"
                    else -> "${DutyFreshness.elapsedLabel(minutes)}確認: ${result.message.orEmpty()}"
                }
                // 土曜日の2日ぶんが両方失敗したときは、departTime に短いまとめが入っている
                return DutySummary("配車：" + (result.departTime ?: "取得失敗"), note)
            }
            if (DutyFreshness.isFromAnotherDay(result.fetchedAt)) {
                // 括弧の中が途中で折り返さないよう、括弧の前で改行する
                return DutySummary(
                    "配車：要再確認",
                    "日付が変わりました\n（前回確認 ${DutyFreshness.formatDateTime(result.fetchedAt)}）",
                )
            }
            val headline = result.departTime ?: result.category ?: result.headline ?: "情報なし"
            val checked = minutes?.let { "${DutyFreshness.elapsedLabel(it)}確認" }
            return DutySummary(
                main = "配車 $headline",
                note = listOfNotNull(checked, result.armNote?.let(::shortArmNote)).joinToString("\n"),
                detail = result.detailLine(),
            )
        }

        private fun shortArmNote(note: String): String {
            ARMED_NOTE.find(note)?.let { return "${it.groupValues[1]}でセット" }
            if (note == AutoArmPlanner.ALREADY_ARMED_NOTE) return "自動セット済み（変更なし）"
            return note.replace(CARGO_IN_NOTE, "自動セット")
        }
    }
}
