package io.github.ryoko15.shukkinalarm.domain

import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import io.github.ryoko15.shukkinalarm.portal.DutyResult
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime

/** Which cargo a roster's shipper name points to. */
sealed interface CargoMatch {
    data class Found(val cargo: CargoType) : CargoMatch
    data object None : CargoMatch
    /** More than one cargo claims it - guessing could mean the wrong wake time. */
    data class Ambiguous(val cargos: List<CargoType>) : CargoMatch
}

object CargoMatcher {

    fun match(cargoTypes: List<CargoType>, shipper: String): CargoMatch {
        val target = normalize(shipper)
        val hits = cargoTypes.filter { cargo ->
            cargo.effectiveShipperKeywords.any { keyword ->
                val word = normalize(keyword)
                word.isNotEmpty() && target.contains(word)
            }
        }
        return when (hits.size) {
            0 -> CargoMatch.None
            1 -> CargoMatch.Found(hits.single())
            else -> CargoMatch.Ambiguous(hits)
        }
    }

    /**
     * Shipper names may mix full-width letters (ＡＬＰＨＡ) and space words
     * inconsistently, so compare after NFKC, upper-casing, and dropping
     * spaces and 「・」.
     */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFKC)
            .uppercase()
            .replace(IGNORED, "")

    private val IGNORED = Regex("[\\s\\u3000・･]")
}

/**
 * What to do with a freshly fetched roster: which shift to select, and whether
 * it is safe to arm without the user choosing anything.
 *
 * Pure, so every branch is unit-tested; [io.github.ryoko15.shukkinalarm.portal.AutoArm]
 * carries the decision out.
 */
data class AutoArmDecision(
    /** Change to the stored selection, or null to leave it alone. */
    val select: ((AppSettings) -> AppSettings)? = null,
    val arm: Boolean = false,
    /** Shown on the widget and the home screen. When arming, it prefixes the arm result. */
    val note: String? = null,
    /** Identifies the shift that was armed, so fetching it again does not re-arm. */
    val key: String? = null,
)

object AutoArmPlanner {

    /**
     * Only a driving day with a readable time and a shipper that maps to exactly
     * one cargo is armed. Anything less still selects the time (one tap from
     * arming by hand) but leaves the armed alarms alone - so does a day off,
     * by the user's choice. A shift already armed once is never re-armed: the
     * fetch button gets pressed again just to look, and re-arming would bring
     * back an alarm that was cancelled on purpose with ✕.
     */
    fun decide(
        now: LocalDateTime,
        settings: AppSettings,
        days: List<Pair<LocalDate, DutyResult>>,
        lastArmedKey: String?,
    ): AutoArmDecision {
        val driving = days.firstOrNull { (_, r) ->
            r.ok && r.kind == KIND_DRIVING && r.departLocalTime != null && r.workdateOrNull != null
        }?.second
        if (driving != null) return decideDriving(now, settings, driving, lastArmedKey)

        val listed = days.firstOrNull { (_, r) -> r.ok && r.kind == KIND_LISTED }
        if (listed != null) {
            val (date, result) = listed
            val category = result.category ?: "乗務なし・休日"
            val time = result.departLocalTime
            if (time == null) {
                return AutoArmDecision(
                    note = "${dayLabel(date, now.toLocalDate())}は「$category」のため、アラームは変更していません",
                )
            }
            val selected = ShiftPlanner.selectShift(now, settings, date, time)
            return AutoArmDecision(
                select = selected?.let { s -> { current: AppSettings -> current.copySelectionFrom(s) } },
                note = "「$category」${WakeTimeCalculator.formatTime(time)}は荷物を決められないため、" +
                    "自動ではセットしていません。荷物を選んでセットしてください",
            )
        }

        if (days.any { (_, r) -> r.ok && r.kind == KIND_NOT_FOUND }) {
            return AutoArmDecision(note = "配車に名前が見つからなかったため、アラームは変更していません")
        }
        // Every day failed: the fetch error itself is what gets shown.
        return AutoArmDecision()
    }

    private fun decideDriving(
        now: LocalDateTime,
        settings: AppSettings,
        result: DutyResult,
        lastArmedKey: String?,
    ): AutoArmDecision {
        val date = result.workdateOrNull!!
        val time = result.departLocalTime!!
        val key = "$date ${WakeTimeCalculator.formatTime(time)} ${result.shipper.orEmpty()}"
        if (key == lastArmedKey) {
            return AutoArmDecision(note = ALREADY_ARMED_NOTE)
        }

        val selected = ShiftPlanner.selectShift(now, settings, date, time)
            ?: return AutoArmDecision(note = "出勤日が選べる範囲の外のため、自動ではセットしていません")
        val selectTime = { current: AppSettings -> current.copySelectionFrom(selected) }

        val shipper = result.shipper
            ?: return AutoArmDecision(
                select = selectTime,
                note = "荷主を読み取れなかったため、自動ではセットしていません。荷物を選んでセットしてください",
            )

        return when (val match = CargoMatcher.match(settings.cargoTypes, shipper)) {
            is CargoMatch.Found -> AutoArmDecision(
                select = { current ->
                    ShiftPlanner.selectCargo(current.copySelectionFrom(selected), match.cargo.id)
                },
                arm = true,
                note = "荷物「${match.cargo.name}」で自動セット",
                key = key,
            )
            is CargoMatch.Ambiguous -> AutoArmDecision(
                select = selectTime,
                note = "荷主「$shipper」が複数の荷物（${match.cargos.joinToString("・") { it.name }}）に" +
                    "当てはまるため、自動ではセットしていません。荷物を選んでセットしてください",
            )
            CargoMatch.None -> AutoArmDecision(
                select = selectTime,
                note = "荷主「$shipper」に当てはまる荷物がないため、自動ではセットしていません。" +
                    "荷物を選んでセットしてください（設定の「荷物の種類」で荷主名の語を登録できます）",
            )
        }
    }

    /**
     * Takes only the selection fields: the settings may have changed between
     * deciding and applying, and nothing else should be overwritten with the
     * copy the decision was made from.
     */
    private fun AppSettings.copySelectionFrom(source: AppSettings) = copy(
        lastShiftTime = source.lastShiftTime,
        shiftDayOffset = source.shiftDayOffset,
        shiftDayOffsetBase = source.shiftDayOffsetBase,
    )

    private fun dayLabel(date: LocalDate, today: LocalDate): String =
        WakeTimeCalculator.formatDay(date, today)

    const val ALREADY_ARMED_NOTE = "この配車は自動セット済みです（アラームはそのまま）"

    const val KIND_DRIVING = "driving"
    const val KIND_LISTED = "listed"
    const val KIND_NOT_FOUND = "notfound"
}
