package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.portal.Destination
import io.github.ryoko15.shukkinalarm.portal.DutyResult
import io.github.ryoko15.shukkinalarm.portal.detailLine
import io.github.ryoko15.shukkinalarm.portal.detailLines
import io.github.ryoko15.shukkinalarm.portal.groupedByVehicle
import io.github.ryoko15.shukkinalarm.portal.vehiclesInOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DestinationTest {

    @Test
    fun encodeAndDecodeKeepNameAndHandling() {
        val destination = Destination("そよかぜ紙工 東倉庫", "積置")
        assertEquals(destination, Destination.decode(destination.encode()))
    }

    @Test
    fun handlingIsOptional() {
        val destination = Destination("ひだまり産業")
        assertEquals("ひだまり産業", destination.encode())
        assertEquals(destination, Destination.decode("ひだまり産業"))
    }

    @Test
    fun emptyLineIsNotADestination() {
        assertNull(Destination.decode(""))
    }

    @Test
    fun vehicleIsKeptEvenWithoutHandling() {
        val destination = Destination("こもれび製パン 本社工場", null, "1234")
        assertEquals(destination, Destination.decode(destination.encode()))
        val both = Destination("ほしぞら食品「サンプル倉庫」", "通常", "5678")
        assertEquals(both, Destination.decode(both.encode()))
    }

    @Test
    fun destinationsAreGroupedByVehicleInBoardingOrder() {
        val destinations = listOf(
            Destination("こもれび製パン 本社工場", "置卸", "1234"),
            Destination("ほしぞら食品「サンプル倉庫」", "通常", "5678"),
            Destination("別の届け先", "通常", "5678"),
        )
        assertEquals(listOf("1234", "5678"), destinations.vehiclesInOrder())
        assertEquals(listOf("1234" to 1, "5678" to 2), destinations.groupedByVehicle().map { it.first to it.second.size })
    }

    @Test
    fun detailLineShowsBothVehiclesWhenChangingCars() {
        val result = sample.copy(
            destinations = listOf(
                Destination("こもれび製パン 本社工場", "置卸", "1234"),
                Destination("ほしぞら食品「サンプル倉庫」", "通常", "5678"),
            ),
        )
        assertEquals("1234→5678  サンプル石油 第1支店", result.detailLine())
    }

    @Test
    fun detailLineWithOneVehicleIsUnchanged() {
        val result = sample.copy(destinations = listOf(Destination("こもれび製パン 本社工場", "置卸", "1234")))
        assertEquals("1234  サンプル石油 第1支店", result.detailLine())
    }

    @Test
    fun detailLinesBreaksBetweenVehicleAndShipper() {
        // ウィジェット用は、荷主名が「（株）」の途中で折り返されないよう車番の後ろで改行する
        val result = sample.copy(
            destinations = listOf(
                Destination("こもれび製パン 本社工場", "置卸", "1234"),
                Destination("ほしぞら食品「サンプル倉庫」", "通常", "5678"),
            ),
        )
        assertEquals("1234→5678\nサンプル石油 第1支店", result.detailLines())
    }

    @Test
    fun detailLinesKeepsSaturdayCombinedResultOnOneLine() {
        // 土曜日の2日分まとめ（車番の欄がnullで、荷主の欄に2日分が入っている）は改行しない
        val combined = sample.copy(
            vehicle = null,
            shipper = "土 1234  サンプル石油 第1支店 ／ 月 2468  サンプル石油 第1支店",
            destinations = emptyList(),
        )
        assertEquals(combined.shipper, combined.detailLines())
    }

    private val sample = DutyResult(
        ok = true,
        cached = false,
        workdateText = null,
        departTime = "11月21日 06:15",
        category = null,
        headline = "06:15",
        shipper = "サンプル石油 第1支店",
        fetchedAt = null,
        message = null,
        vehicle = "サンプル１００あ１２３４",
    )
}
