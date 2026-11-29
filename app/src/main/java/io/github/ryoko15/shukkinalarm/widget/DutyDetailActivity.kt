package io.github.ryoko15.shukkinalarm.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.ryoko15.shukkinalarm.MainActivity
import io.github.ryoko15.shukkinalarm.portal.Destination
import io.github.ryoko15.shukkinalarm.portal.DutyResult
import io.github.ryoko15.shukkinalarm.portal.DutySummary
import io.github.ryoko15.shukkinalarm.portal.FetchShiftWorker
import io.github.ryoko15.shukkinalarm.portal.ResultCache
import io.github.ryoko15.shukkinalarm.portal.detailLines
import io.github.ryoko15.shukkinalarm.portal.groupedByVehicle
import io.github.ryoko15.shukkinalarm.portal.vehiclesInOrder
import io.github.ryoko15.shukkinalarm.ui.theme.ShukkinAlarmTheme

/**
 * ウィジェットの「配車」の行をタップしたときに出すダイアログ。
 *
 * ウィジェットには出しきれない届け先（納入場所）の一覧を、上の配車の内容と一緒に出す。
 * [ArmedAlarmsActivity] と同じく、透明な画面の上にダイアログを出すだけで、
 * 後ろで動き続けるものは持たない。中身は端末内の取得結果（[ResultCache]）を読むだけで、
 * ここから取得先へは行かない。
 */
class DutyDetailActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cache = ResultCache(applicationContext)
        val result = cache.load()
        val summary = DutySummary.of(result, FetchShiftWorker.isFetching(cache.fetchingSince()))

        setContent {
            ShukkinAlarmTheme {
                AlertDialog(
                    onDismissRequest = ::finish,
                    confirmButton = {
                        TextButton(onClick = ::finish) { Text("閉じる") }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            startActivity(
                                Intent(this, MainActivity::class.java)
                                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                            )
                            finish()
                        }) { Text("アプリを開く") }
                    },
                    title = { Text("配車の届け先") },
                    text = { DutyDetailBody(summary, result) },
                )
            }
        }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, DutyDetailActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}

@Composable
private fun DutyDetailBody(summary: DutySummary, result: DutyResult?) {
    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
        result?.workdateText?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(summary.main, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        // 車番と荷主の間で改行する（ダイアログは幅があるので「…」にはせず全文を出す）
        summary.detail?.let { Text(result?.detailLines() ?: it) }
        Text(
            summary.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(Modifier.padding(vertical = 10.dp))

        val destinations = result?.takeIf { it.ok }?.destinations.orEmpty()
        when {
            // 1日に2台へ乗り継ぐ日は、どの配達をどの車でするか分かるよう、乗る順に車ごとの見出しを付ける
            destinations.vehiclesInOrder().size > 1 -> {
                var number = 0
                destinations.groupedByVehicle().forEachIndexed { index, (vehicle, group) ->
                    VehicleHeader(index + 1, vehicle, first = index == 0)
                    group.forEach { DestinationRow(++number, it) }
                }
            }
            destinations.isNotEmpty() -> destinations.forEachIndexed { index, destination ->
                DestinationRow(index + 1, destination)
            }
            result == null || !result.ok -> Text("配車を取得すると、ここに届け先が出ます。")
            result.kind == "listed" || result.kind == "notfound" -> Text("この日は配車がありません。")
            else -> Text("届け先を読み取れませんでした。配車の元の情報で確かめてください。")
        }
    }
}

/** 乗り継ぐ日の、車ごとの見出し。例:「1台目　車両 1234」 */
@Composable
private fun VehicleHeader(order: Int, vehicle: String?, first: Boolean) {
    Text(
        "${order}台目　車両 ${vehicle ?: "（車番不明）"}",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = if (first) 0.dp else 10.dp, bottom = 2.dp),
    )
}

@Composable
private fun DestinationRow(number: Int, destination: Destination) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$number.", fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Text(destination.name, modifier = Modifier.weight(1f))
        destination.handling?.let { HandlingLabel(it) }
    }
}

/**
 * 扱い（通常・置卸・積置）の小さな札。いつもと違う「置卸」「積置」は、目に留まるよう強調色で囲む。
 */
@Composable
private fun HandlingLabel(handling: String) {
    val special = handling != "通常"
    val color = if (special) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        handling,
        color = color,
        fontWeight = if (special) FontWeight.Bold else FontWeight.Normal,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .padding(start = 8.dp)
            .border(1.dp, color, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
