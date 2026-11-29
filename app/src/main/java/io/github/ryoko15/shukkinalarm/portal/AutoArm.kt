package io.github.ryoko15.shukkinalarm.portal

import android.content.Context
import io.github.ryoko15.shukkinalarm.data.SettingsStore
import io.github.ryoko15.shukkinalarm.domain.AutoArmPlanner
import io.github.ryoko15.shukkinalarm.home.HomeActions
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 取得した配車から、出勤時刻（と荷物）を選び、決められたときはアラームをセットする。
 *
 * 何をするかの判断は [AutoArmPlanner]（単体テスト済み）が行い、ここはそれを実行するだけ。
 * セットはアプリの「アラームをセット」ボタンと同じ [HomeActions.arm] を通す
 * （前回分を取り消して張り直す。アラームが溜まらない仕組みもそのまま効く）。
 *
 * @return 画面に出す一言（セットした・しなかった理由）。何も言うことが無ければnull
 */
object AutoArm {

    suspend fun apply(context: Context, days: List<Pair<LocalDate, DutyResult>>): String? {
        val store = SettingsStore.get(context)
        val cache = ResultCache(context)
        val actions = HomeActions(context)

        val decision = AutoArmPlanner.decide(
            now = LocalDateTime.now(),
            settings = store.getSettings(),
            days = days,
            lastArmedKey = cache.lastAutoArmedKey,
        )
        decision.select?.let { actions.updateSettings(it) }
        if (!decision.arm) return decision.note

        val result = actions.arm()
        if (result.armed > 0) cache.lastAutoArmedKey = decision.key
        return listOfNotNull(decision.note, result.message).joinToString("：")
    }
}
