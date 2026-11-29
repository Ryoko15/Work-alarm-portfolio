package io.github.ryoko15.shukkinalarm.portal

import java.time.LocalDate
import java.time.LocalTime

/**
 * 1回の取得の結果を、ウィジェットとホーム画面に表示できる形にまとめたもの。
 *
 * `vehicle`（車番。例: サンプル１００あ２４６８）と `shipper`（荷主。例: サンプル石油 第1支店）は、
 * 配車がある日だけ入る。休みの日・失敗時・読み取れなかったときはnull。
 * 画面には車番の下4桁と荷主名を出す。
 *
 * `destinations` は自分の車の届け先（納入場所）の名前と扱いだけ。画面に出す以上の
 * 情報は持たない。ウィジェットをタップしたときのダイアログと、ウォッチの詳細画面に出す。
 *
 * `armNote` は、この結果を受けてアラームを自動でセットしたか・しなかった理由。
 * 取得そのものとは別の話なので、取得に成功していても「セットしていません」になることがある。
 */
data class DutyResult(
    val ok: Boolean,
    val cached: Boolean,
    val workdateText: String?,
    val departTime: String?,
    val category: String?,
    val headline: String?,
    val shipper: String?,
    val fetchedAt: String?,
    val message: String?,
    val vehicle: String? = null,
    /** 'driving'（配車あり） / 'listed'（乗務なし・休日） / 'notfound'。失敗時はnull */
    val kind: String? = null,
    /** 稼働日（ISO形式）。失敗時はnull */
    val workdate: String? = null,
    val armNote: String? = null,
    /** 届け先の名前と扱い。配車の上からの順。配車が無い日・読めなかったときは空 */
    val destinations: List<Destination> = emptyList(),
) {
    /** 稼働日。読めなければnull */
    val workdateOrNull: LocalDate?
        get() = workdate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** 指定出勤時刻（'10月20日 07:30' の時刻部分）。無ければnull */
    val departLocalTime: LocalTime?
        get() = departTime?.let { parseDepartTime(it) }

    companion object
}

/**
 * 1か所の届け先。[name] は納入場所の名前（例: こもれび製パン 本社工場）、
 * [handling] は扱い（「通常」「置卸」「積置」。読めなかったときはnull）、
 * [vehicle] はこの届け先へ運ぶ車の車番の下4桁（例: 1234。読めなかったときはnull）。
 * 1日に2台へ乗り継ぐ日に、どの配達がどの車かを見分けるために持つ。
 */
data class Destination(val name: String, val handling: String? = null, val vehicle: String? = null) {

    /**
     * 保存用の1行（名前・タブ・扱い・タブ・車番）。名前にタブ・改行は入らない（1行の名前として受け取っている）。
     * 後ろの空の項目は書かない（車番を持つ前に保存した1行とも同じ形になる）
     */
    fun encode(): String = listOf(name, handling.orEmpty(), vehicle.orEmpty()).joinToString("\t").trimEnd('\t')

    companion object {
        fun decode(line: String): Destination? {
            val parts = line.split('\t')
            val name = parts[0].ifEmpty { return null }
            return Destination(name, parts.getOrNull(1)?.ifEmpty { null }, parts.getOrNull(2)?.ifEmpty { null })
        }
    }
}

/**
 * 届け先を、続けて同じ車で運ぶものごとにまとめる（乗る順のまま）。
 * 例: [1234: こもれび製パン 本社工場] [5678: ほしぞら食品 倉庫]
 */
fun List<Destination>.groupedByVehicle(): List<Pair<String?, List<Destination>>> {
    val groups = mutableListOf<Pair<String?, MutableList<Destination>>>()
    for (destination in this) {
        val last = groups.lastOrNull()
        if (last != null && last.first == destination.vehicle) {
            last.second.add(destination)
        } else {
            groups.add(destination.vehicle to mutableListOf(destination))
        }
    }
    return groups
}

/** 届け先から分かる、乗る車の下4桁を乗る順に（重ならないよう）並べたもの */
fun List<Destination>.vehiclesInOrder(): List<String> = mapNotNull { it.vehicle }.distinct()

/** '10月20日 07:30' のような指定出勤時刻から、時刻だけを取り出す */
fun parseDepartTime(text: String): LocalTime? {
    val match = Regex("([0-9]{1,2}):([0-9]{2})\\s*$").find(text.trim()) ?: return null
    val hour = match.groupValues[1].toInt()
    val minute = match.groupValues[2].toInt()
    if (hour !in 0..23 || minute !in 0..59) return null
    return LocalTime.of(hour, minute)
}

/**
 * 取得に失敗したときに使う（理由はそのまま画面に出る）。
 *
 * fetchedAtを渡さないと「いつの失敗か」が表示側で分からず、
 * 何時間も前の失敗が今の状態であるかのように表示され続けてしまう。
 * 取得を試みた呼び出し元は必ずfetchedAtを渡すこと。
 */
fun DutyResult.Companion.error(message: String, fetchedAt: String? = null): DutyResult = DutyResult(
    ok = false,
    cached = false,
    workdateText = null,
    departTime = null,
    category = null,
    headline = null,
    shipper = null,
    fetchedAt = fetchedAt,
    message = message,
)

/**
 * 車番の末尾の数字（最大4桁）を半角にして返す。数字が無ければnull。
 *
 * 例: サンプル１００あ２４６８ → 2468 / サンプル１００え１２３ → 123（4桁に満たない車番もある）
 */
fun vehicleNumberTail(vehicle: String?): String? {
    if (vehicle == null) return null
    val digits = vehicle.trimEnd().takeLastWhile { it in '0'..'9' || it in '０'..'９' }
    if (digits.isEmpty()) return null
    // 全角数字も受け付けて、半角へそろえる
    val halfWidth = digits.map { if (it in '０'..'９') '0' + (it - '０') else it }.joinToString("")
    return halfWidth.takeLast(4)
}

/**
 * 「車番の下4桁＋荷主名」。どちらも無ければnull。
 *
 * 1日に2台へ乗り継ぐ日は、乗る順に「1234→5678」と並べる（荷主は最初に乗る車のもの）。
 * 土曜日の2日ぶんをまとめた結果は [vehicle] がnullで、車番は荷主の欄に入れてあるので、届け先からは足さない。
 */
fun DutyResult.detailLine(): String? {
    val vehicles = destinations.vehiclesInOrder()
    val vehicleText = when {
        vehicle == null -> null
        vehicles.size > 1 -> vehicles.joinToString("→")
        else -> vehicleNumberTail(vehicle)
    }
    return listOfNotNull(vehicleText, shipper).joinToString("  ").ifEmpty { null }
}

/**
 * [detailLine] を、車番と荷主の間で改行した形（「1234→5678」改行「サンプル石油 第1支店」）。
 * 1行のままだと、荷主名が「（株）」の途中で折り返されて読みにくいため。ウィジェットとダイアログで使う。
 *
 * 土曜日の2日ぶんをまとめた結果（[vehicle] がnull）は、2日分を1行につないでいて
 * 途中で改行すると日の区切りが分からなくなるので、そのまま返す。
 */
fun DutyResult.detailLines(): String? {
    val line = detailLine() ?: return null
    return if (vehicle != null) line.replaceFirst("  ", "\n") else line
}

/** 取得に必要な設定が未入力のときに使う */
fun DutyResult.Companion.notConfigured(): DutyResult =
    DutyResult.error("取得に必要な設定が未入力です。アプリの設定で入力してください")
