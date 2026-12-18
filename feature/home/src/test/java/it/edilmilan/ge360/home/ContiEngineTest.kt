package it.edilmilan.ge360.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ContiEngineTest {
    private val today = LocalDate.of(2026, 12, 18)
    private fun m(date: String, income: Boolean, amount: Double, cat: String = "Materiali") =
        ContiEngine.Movement(LocalDate.parse(date), income, amount, cat, "cantu")

    private val rows = listOf(
        m("2026-09-10", true, 3000.0), m("2026-09-12", false, 1500.0),
        m("2026-10-10", true, 3000.0), m("2026-10-12", false, 1500.0),
        m("2026-11-10", true, 3000.0), m("2026-11-12", false, 1500.0, "Squadra"),
        m("2026-12-05", false, 900.0)
    )

    @Test fun monthsAreActualThenForecast() {
        val s = ContiEngine.summarize(rows, emptyList(), today, pastMonths = 3)
        assertEquals(6, s.months.size)
        assertEquals(listOf(false, false, false, true, true, true), s.months.map { it.forecast })
        assertEquals(900.0, s.months[2].expense, 0.001)
        assertEquals(3000.0, s.months[3].income, 0.001)
    }

    @Test fun remainingToCollectRaisesForecastAndIsReported() {
        val site = ContiEngine.Site("cantu", "Via Cantù", quoted = 18900.0, collected = 7000.0, cost = 9840.0)
        val s = ContiEngine.summarize(rows, listOf(site), today, pastMonths = 3)
        assertEquals(11900.0, s.toCollect, 0.001)
        assertEquals(11900.0 / 3, s.months[3].income, 0.01)
        assertEquals(48, s.averageMargin)
    }

    @Test fun lowMarginAndNegativeCashAreFlagged() {
        val site = ContiEngine.Site("x", "Via X", quoted = 1000.0, collected = 1000.0, cost = 900.0)
        val spending = listOf(m("2026-09-10", false, 3000.0), m("2026-10-10", false, 3000.0), m("2026-11-10", false, 3000.0))
        val s = ContiEngine.summarize(spending, listOf(site), today, pastMonths = 3)
        assertTrue(s.notes.any { it.contains("sotto zero") })
        assertTrue(s.notes.any { it.contains("Via X") })
    }
}
