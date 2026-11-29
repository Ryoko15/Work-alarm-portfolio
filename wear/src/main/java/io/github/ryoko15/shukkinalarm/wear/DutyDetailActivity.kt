package io.github.ryoko15.shukkinalarm.wear

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.wearable.DataMap

/**
 * タイルの「車番 荷主」をタップしたときに開く、配車の詳細画面。
 * スマホのウィジェットのダイアログ（DutyDetailActivity）と同じく、稼働日・出勤時刻・
 * 車番と荷主・届け先の一覧を出し、2台に乗る日は「1台目 車両 1234」のように車ごとに分ける。
 *
 * 中身はスマホから届いている最新の結果（[DutyData]）を読むだけで、ここから取得はしない。
 * 部品を増やさないよう、Wear 用の Compose は使わず標準の View で組んでいる。
 * 竜頭（右のつまみ）を回すとスクロールできるよう、ScrollView にフォーカスを渡す。
 */
class DutyDetailActivity : Activity() {

    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            // 丸い画面の端で文字が欠けないよう、左右と上下に余白をとる
            val side = dp(22)
            setPadding(side, dp(28), side, dp(48))
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            isVerticalScrollBarEnabled = true
            isFocusable = true
            isFocusableInTouchMode = true
            addView(body)
        }
        setContentView(scroll)
        scroll.requestFocus()

        body.addView(line("読み込み中…", 14f, GRAY))
        DutyData.request(this)
            .addOnSuccessListener { buffer -> show(DutyData.latest(buffer)) }
            .addOnFailureListener { show(null) }
    }

    private fun show(summary: DataMap?) {
        if (isFinishing || isDestroyed) return
        body.removeAllViews()
        body.addView(line("配車", 13f, MUSTARD, bold = true))
        if (summary == null) {
            body.addView(line("まだ配車を取得していません。タイルの ↻ 配車更新 で取得します", 14f, WHITE, top = 6))
            return
        }

        // 日付が変わっていたら、タイルと同じ注意を一番上に出す（下の内容は前回確認したときのもの）
        if (DutyData.isFromAnotherDay(summary)) {
            body.addView(line("配車：${DutyData.ANOTHER_DAY_MAIN}", 16f, MUSTARD, bold = true, top = 4))
            body.addView(line(DutyData.anotherDayNote(summary), 12f, GRAY, top = 2))
        }
        summary.getString(DutyData.KEY_WORKDATE).orEmpty().takeIf { it.isNotEmpty() }?.let {
            body.addView(line(it, 12f, GRAY, top = 4))
        }
        val main = summary.getString(DutyData.KEY_MAIN).orEmpty()
            .removePrefix("配車").trimStart(' ', '：')
        body.addView(line(main.ifEmpty { "—" }, 20f, WHITE, bold = true, top = 2))
        summary.getString(DutyData.KEY_DETAIL).orEmpty().takeIf { it.isNotEmpty() }?.let {
            // 「1234→5678  サンプル石油 第1支店」は、車番と荷主の間（2つの空白）で
            // 行を分ける。荷主名は一段小さい文字にして、丸い画面でも途中で折り返されにくくする
            val vehicleAndShipper = it.split("  ", limit = 2)
            body.addView(line(vehicleAndShipper[0], 14f, WHITE, top = 4))
            vehicleAndShipper.getOrNull(1)?.let { shipper -> body.addView(line(shipper, 12f, WHITE)) }
        }
        summary.getString(DutyData.KEY_NOTE).orEmpty().takeIf { it.isNotEmpty() }?.let {
            body.addView(line(it, 12f, GRAY, top = 4))
        }

        val stops = DutyData.stops(summary)
        if (stops.isEmpty()) {
            body.addView(line("届け先はありません", 13f, GRAY, top = 12))
            return
        }

        // 2台に乗る日だけ、乗る順に車ごとの見出しを付ける（スマホのダイアログと同じ）
        val vehicles = stops.mapNotNull { it.vehicle }.distinct()
        var lastVehicle: String? = null
        var order = 0
        stops.forEachIndexed { index, stop ->
            if (vehicles.size > 1 && (index == 0 || stop.vehicle != lastVehicle)) {
                order++
                body.addView(line("${order}台目　車両 ${stop.vehicle ?: "（車番不明）"}", 14f, MUSTARD, bold = true, top = 12))
            } else if (index == 0) {
                body.addView(line("届け先", 13f, MUSTARD, bold = true, top = 12))
            }
            lastVehicle = stop.vehicle
            body.addView(stopLine(index + 1, stop))
        }
        // 中身を入れ替えると、フォーカスの位置に合わせて途中から表示されることがあるので、一番上へ戻す
        scroll.post { scroll.scrollTo(0, 0) }
    }

    /** 「1. こもれび製パン 本社工場 〔置卸〕」。いつもと違う「置卸」「積置」は強調色で目立たせる */
    private fun stopLine(number: Int, stop: DutyData.Stop): TextView {
        val text = SpannableStringBuilder("$number. ${stop.name}")
        stop.handling?.let { handling ->
            val start = text.length
            text.append("  〔$handling〕")
            val special = handling != "通常"
            text.setSpan(ForegroundColorSpan(if (special) MUSTARD else GRAY), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (special) text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return line("", 15f, WHITE, top = 4).apply {
            this.text = text
            gravity = Gravity.START
        }
    }

    private fun line(value: String, sizeSp: Float, color: Int, bold: Boolean = false, top: Int = 0) =
        TextView(this).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            gravity = Gravity.CENTER_HORIZONTAL
            if (bold) setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(top) }
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GRAY = 0xFFB0B0B0.toInt()
        const val MUSTARD = 0xFFD4A72C.toInt()
    }
}
