package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.data.CargoType
import io.github.ryoko15.shukkinalarm.domain.AutoArmPlanner
import io.github.ryoko15.shukkinalarm.domain.CargoMatch
import io.github.ryoko15.shukkinalarm.domain.CargoMatcher
import io.github.ryoko15.shukkinalarm.domain.ShiftPlanner
import io.github.ryoko15.shukkinalarm.portal.DutyResult
import io.github.ryoko15.shukkinalarm.portal.error
import io.github.ryoko15.shukkinalarm.portal.parseDepartTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class AutoArmPlannerTest {

    /** Sample cargo types with sample shipper words (placeholders, not real shippers). */
    private val settings = AppSettings(
        cargoTypes = listOf(
            CargoType(id = 1, name = "石油(サンプル石油・ALPHA)", extraPrepMinutes = 10, shipperKeywords = listOf("サンプル石油", "ALPHA", "アルファ")),
            CargoType(id = 2, name = "高圧ガス(ミナトガス)", extraPrepMinutes = 20, shipperKeywords = listOf("ミナト・ガス")),
            CargoType(id = 3, name = "食品(KOMOREBI)", extraPrepMinutes = 15, shipperKeywords = listOf("こもれび")),
        ),
        lastShiftTime = "05:00",
        lastCargoId = 1,
    )

    private val evening = LocalDateTime.of(2026, 10, 19, 20, 0)
    private val tomorrow = LocalDate.of(2026, 10, 20)

    private fun driving(shipper: String?, time: String = "07:30", date: LocalDate = tomorrow) = DutyResult(
        ok = true,
        cached = false,
        workdateText = null,
        departTime = "${date.monthValue}月${date.dayOfMonth}日 $time",
        category = null,
        headline = time,
        shipper = shipper,
        fetchedAt = null,
        message = null,
        vehicle = "サンプル１００あ１３５７",
        kind = "driving",
        workdate = date.toString(),
    )

    private fun listed(category: String, time: String? = null) = DutyResult(
        ok = true,
        cached = false,
        workdateText = null,
        departTime = time?.let { "10月20日 $it" },
        category = category,
        headline = category,
        shipper = null,
        fetchedAt = null,
        message = null,
        kind = "listed",
        workdate = tomorrow.toString(),
    )

    // --- shipper -> cargo -------------------------------------------------

    @Test
    fun `each sample shipper maps to the right cargo`() {
        val expected = mapOf(
            "（株）こもれび食品 東管理チーム" to 3,
            "ミナト・ガス物流業務部" to 2,
            "東ミナト・ガス工業ガス" to 2,
            "サンプル石油（株）輸送部" to 1,
            "ＡＬＰＨＡ中部第１支店" to 1,
        )
        for ((shipper, id) in expected) {
            val match = CargoMatcher.match(settings.cargoTypes, shipper)
            assertEquals(shipper, id, (match as CargoMatch.Found).cargo.id)
        }
    }

    @Test
    fun `an unknown shipper matches nothing`() {
        assertEquals(CargoMatch.None, CargoMatcher.match(settings.cargoTypes, "サンプル運輸 中部支店"))
    }

    @Test
    fun `width, case, spaces and nakaguro are ignored`() {
        val cargo = listOf(CargoType(id = 9, name = "x", extraPrepMinutes = 0, shipperKeywords = listOf("ミナトガス", "alpha")))
        assertTrue(CargoMatcher.match(cargo, "東ミナト・ガス") is CargoMatch.Found)
        assertTrue(CargoMatcher.match(cargo, "ＡＬＰＨＡ 中部") is CargoMatch.Found)
    }

    @Test
    fun `an empty keyword list matches nothing`() {
        val edited = settings.copy(
            cargoTypes = settings.cargoTypes.map { if (it.id == 3) it.copy(shipperKeywords = emptyList()) else it },
        )
        assertEquals(CargoMatch.None, CargoMatcher.match(edited.cargoTypes, "（株）こもれび食品"))
    }

    @Test
    fun `a shipper claimed by two cargos is ambiguous`() {
        val both = settings.copy(
            cargoTypes = settings.cargoTypes.map { if (it.id == 2) it.copy(shipperKeywords = listOf("こもれび")) else it },
        )
        assertTrue(CargoMatcher.match(both.cargoTypes, "（株）こもれび食品") is CargoMatch.Ambiguous)
    }

    // --- selecting a dated shift ------------------------------------------

    @Test
    fun `a shift tomorrow morning selected in the evening needs no offset`() {
        val selected = ShiftPlanner.selectShift(evening, settings, tomorrow, LocalTime.of(7, 30))!!
        val resolved = ShiftPlanner.resolve(evening, selected)
        assertEquals(LocalDateTime.of(2026, 10, 20, 7, 30), resolved.shiftAt)
    }

    /** At 12:40 the next 16:00 is today, so tomorrow's 16:00 is one day on. */
    @Test
    fun `a shift later than now still lands on the roster's date`() {
        val noon = LocalDateTime.of(2026, 10, 19, 12, 40)
        val selected = ShiftPlanner.selectShift(noon, settings, tomorrow, LocalTime.of(16, 0))!!
        assertEquals(LocalDateTime.of(2026, 10, 20, 16, 0), ShiftPlanner.resolve(noon, selected).shiftAt)
    }

    @Test
    fun `a date beyond what 翌日 reaches is refused`() {
        assertNull(ShiftPlanner.selectShift(evening, settings, tomorrow.plusDays(10), LocalTime.of(7, 0)))
    }

    @Test
    fun `the clock-in time is read from the roster's text`() {
        assertEquals(LocalTime.of(7, 30), parseDepartTime("10月20日 07:30"))
        assertEquals(LocalTime.of(4, 0), parseDepartTime("10月15日 4:00"))
        assertNull(parseDepartTime("週休"))
    }

    // --- the decision -----------------------------------------------------

    @Test
    fun `a driving day with a known shipper selects the shift and cargo and arms`() {
        val decision = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to driving("（株）こもれび食品 東管理チーム")), null)

        assertTrue(decision.arm)
        assertNotNull(decision.key)
        val applied = decision.select!!(settings)
        assertEquals(3, applied.lastCargoId)
        assertEquals(LocalDateTime.of(2026, 10, 20, 7, 30), ShiftPlanner.resolve(evening, applied).shiftAt)
        assertTrue(decision.note!!.contains("食品(KOMOREBI)"))
    }

    @Test
    fun `the same shift is not armed twice`() {
        val days = listOf(tomorrow to driving("ミナト・ガス物流業務部"))
        val first = AutoArmPlanner.decide(evening, settings, days, null)
        val again = AutoArmPlanner.decide(evening, settings, days, first.key)

        assertFalse(again.arm)
        assertNull(again.select)
    }

    @Test
    fun `a changed time is a new shift and arms again`() {
        val first = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to driving("ミナト・ガス物流業務部")), null)
        val moved = AutoArmPlanner.decide(
            evening,
            settings,
            listOf(tomorrow to driving("ミナト・ガス物流業務部", time = "06:00")),
            first.key,
        )
        assertTrue(moved.arm)
    }

    @Test
    fun `an unknown shipper selects the time but does not arm or touch the cargo`() {
        val decision = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to driving("サンプル運輸 中部支店")), null)

        assertFalse(decision.arm)
        val applied = decision.select!!(settings)
        assertEquals("07:30", applied.lastShiftTime)
        assertEquals(1, applied.lastCargoId)
        assertTrue(decision.note!!.contains("サンプル運輸 中部支店"))
    }

    @Test
    fun `an unreadable shipper does not arm`() {
        val decision = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to driving(null)), null)
        assertFalse(decision.arm)
        assertNotNull(decision.select)
    }

    @Test
    fun `a day off leaves everything alone`() {
        val decision = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to listed("年次有給休暇")), null)

        assertFalse(decision.arm)
        assertNull(decision.select)
        assertTrue(decision.note!!.contains("年次有給休暇"))
    }

    @Test
    fun `a listed day with a time selects it but cannot pick a cargo, so does not arm`() {
        val decision = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to listed("平日出勤", "08:30")), null)

        assertFalse(decision.arm)
        assertEquals("08:30", decision.select!!(settings).lastShiftTime)
    }

    /** Saturday checks Sunday and Monday; Sunday off, Monday driving. */
    @Test
    fun `on Saturday the driving day is the one armed`() {
        val saturday = LocalDateTime.of(2026, 10, 24, 18, 0)
        val sunday = LocalDate.of(2026, 10, 25)
        val monday = LocalDate.of(2026, 10, 26)
        val decision = AutoArmPlanner.decide(
            saturday,
            settings,
            listOf(
                sunday to listed("週休").copy(workdate = sunday.toString()),
                monday to driving("サンプル石油（株）輸送部", time = "06:30", date = monday),
            ),
            null,
        )

        assertTrue(decision.arm)
        val applied = decision.select!!(settings)
        assertEquals(LocalDateTime.of(2026, 10, 26, 6, 30), ShiftPlanner.resolve(saturday, applied).shiftAt)
        assertEquals(1, applied.lastCargoId)
    }

    @Test
    fun `a failed fetch says nothing and changes nothing`() {
        val decision = AutoArmPlanner.decide(
            evening,
            settings,
            listOf(tomorrow to DutyResult.error("配車はまだ確定していません")),
            null,
        )
        assertFalse(decision.arm)
        assertNull(decision.select)
        assertNull(decision.note)
    }

    @Test
    fun `applying a selection keeps settings changed since the decision`() {
        val decision = AutoArmPlanner.decide(evening, settings, listOf(tomorrow to driving("（株）こもれび食品")), null)
        val changedMeanwhile = settings.copy(sleepMinutes = 6 * 60)
        assertEquals(6 * 60, decision.select!!(changedMeanwhile).sleepMinutes)
    }
}
