package io.github.ryoko15.shukkinalarm

import io.github.ryoko15.shukkinalarm.data.AppSettings
import io.github.ryoko15.shukkinalarm.domain.CargoMatch
import io.github.ryoko15.shukkinalarm.domain.CargoMatcher
import io.github.ryoko15.shukkinalarm.portal.SampleDutySource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

/** 見本の配車が、初期設定のままで自動セットまで進めることを確かめる */
class SampleDutySourceTest {

    private val week = (0L until 21L).map { LocalDate.of(2026, 11, 1).plusDays(it) }

    @Test
    fun `every sample shipper matches a default cargo`() {
        val cargoTypes = AppSettings().cargoTypes
        for (date in week.filter { it.dayOfWeek != DayOfWeek.SUNDAY }) {
            val duty = SampleDutySource.fetch(date)
            assertEquals("driving", duty.kind)
            val shipper = requireNotNull(duty.shipper)
            assertTrue(shipper, CargoMatcher.match(cargoTypes, shipper) is CargoMatch.Found)
        }
    }

    @Test
    fun `the duty is for the requested day and shows its time`() {
        val date = LocalDate.of(2026, 11, 24)
        val duty = SampleDutySource.fetch(date)
        assertEquals(date, duty.workdate)
        assertTrue(duty.headline, Regex("[0-9]{2}:[0-9]{2}").matches(duty.headline))
    }

    @Test
    fun `sunday is a day off`() {
        val sunday = week.first { it.dayOfWeek == DayOfWeek.SUNDAY }
        val duty = SampleDutySource.fetch(sunday)
        assertEquals("listed", duty.kind)
        assertEquals("週休", duty.headline)
    }

    @Test
    fun `the same day always gives the same duty`() {
        val date = LocalDate.of(2026, 11, 25)
        assertEquals(SampleDutySource.fetch(date), SampleDutySource.fetch(date))
    }
}
