package it.edilmilan.ge360.spese

import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class ExpenseForecastTest {
    private fun row(date: String, euro: Double, category: String = "Materiali", type: FinanceType = FinanceType.EXPENSE, scope: FinanceScope = FinanceScope.BUSINESS) =
        FinanceRecord(ge360Id = "$date$euro$category$type", date = date, amount = euro, category = category, type = type, scope = scope)
    private val today = LocalDate.of(2026, 12, 19)
    /** Each past month: 100 on the 5th, then the given amount on the 25th. */
    private fun past(vararg rest: Pair<String, Double>) = rest.flatMap { (month, euro) -> listOf(row("$month-01", 1.0), row("$month-05", 99.0), row("$month-25", euro)) }

    @Test fun restOfTheMonthIsWhatUsuallyHappensInThoseDays() {
        val archive = ExpenseForecast.Archive(past("2026-09" to 50.0, "2026-10" to 70.0, "2026-11" to 900.0) + row("2026-12-10", 200.0))
        val end = archive.monthEnd(today)
        assertEquals(ExpenseForecast.Method.HISTORY, end.method)
        assertEquals(20000L, end.spentCents)
        assertEquals("un mese eccezionale non sposta la stima", 27000L, end.expectedCents)
        assertEquals(25000L, end.lowCents)
        assertEquals(110000L, end.highCents)
    }

    @Test fun knownFutureMovementsAreTheMinimum() {
        val archive = ExpenseForecast.Archive(past("2026-10" to 10.0, "2026-11" to 10.0) + row("2026-12-10", 200.0) + row("2026-12-28", 500.0))
        assertEquals(70000L, archive.monthEnd(today).expectedCents)
        assertEquals(20000L, archive.monthEnd(today).spentCents)
    }

    @Test fun withoutHistoryTheEstimateIsDeclaredRoughOrAbsent() {
        val archive = ExpenseForecast.Archive(listOf(row("2026-12-02", 190.0)))
        val end = archive.monthEnd(today)
        assertEquals(ExpenseForecast.Method.PACE, end.method)
        assertEquals(31000L, end.expectedCents)
        assertEquals(ExpenseForecast.Method.NONE, archive.monthEnd(LocalDate.of(2026, 12, 4)).method)
        assertTrue(archive.future(today, 3).isEmpty())
        assertNull(archive.averageNet(today))
        assertTrue(ExpenseForecast.Archive(emptyList()).isEmpty)
    }

    @Test fun partialFirstMonthAndEmptyMonthsAreNotHistory() {
        val archive = ExpenseForecast.Archive(listOf(row("2026-08-20", 5.0), row("2026-09-02", 5.0), row("2026-11-02", 5.0)))
        assertEquals(listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 9)), archive.history(YearMonth.of(2026, 12)))
    }

    @Test fun futureAndYearFollowTheRecentMonths() {
        val archive = ExpenseForecast.Archive(past("2026-07" to 100.0, "2026-08" to 200.0, "2026-09" to 300.0))
        val october = LocalDate.of(2026, 10, 31)
        assertEquals(listOf(30000L, 30000L), archive.future(october, 2).map { it.expectedCents })
        // 900 so far, nothing left in October, two usual months of 300.
        assertEquals(150000L, archive.yearEnd(october))
    }

    @Test fun trendStopsTodayAndUsualCoversTheWholeMonth() {
        val trend = ExpenseForecast.Archive(past("2026-10" to 10.0, "2026-11" to 30.0) + row("2026-12-10", 200.0)).trend(YearMonth.of(2026, 12), today)
        assertEquals(19, trend.current.size)
        assertEquals(20000L, trend.current.last())
        assertEquals(31, trend.usual.size)
        assertEquals(10000L, trend.usual[18])
        assertEquals(12000L, trend.usual[30])
    }

    @Test fun categoriesAreComparedOnTheSameDays() {
        val rows = past("2026-10" to 500.0, "2026-11" to 500.0) + row("2026-12-03", 150.0) + row("2026-12-04", 40.0, "Carburante")
        val found = ExpenseForecast.Archive(rows).categories(today).associateBy { it.category }
        assertEquals(10000L, found.getValue("Materiali").usualCents)
        assertEquals(5000L, found.getValue("Materiali").differenceCents)
        assertEquals(0L, found.getValue("Carburante").usualCents)
    }

    @Test fun monthTotalsSplitScopeAndIncome() {
        val archive = ExpenseForecast.Archive(listOf(row("2026-12-01", 10.0), row("2026-12-02", 5.0, scope = FinanceScope.PRIVATE),
            row("2026-12-03", 100.0, type = FinanceType.INCOME)))
        val total = archive.total(YearMonth.of(2026, 12))
        assertEquals(1500L, total.expenseCents)
        assertEquals(8500L, total.netCents)
    }

    @Test fun heaviestWeekdayUsesAverages() {
        // The 5th of October, 5th of November and so on differ: a fixed Monday expense must win.
        val rows = listOf("2026-09-07", "2026-09-14", "2026-10-05", "2026-10-12", "2026-11-02", "2026-11-09").map { row(it, 100.0) } + row("2026-09-01", 1.0)
        assertEquals(DayOfWeek.MONDAY, ExpenseForecast.Archive(rows).heaviestWeekday(today)?.first)
    }

    @Test fun gridIsRound() {
        assertEquals(100000L, ExpenseForecast.gridStep(250000, 3))
        assertEquals(50000L, ExpenseForecast.gridStep(150000, 3))
        assertEquals(100L, ExpenseForecast.gridStep(0, 3))
    }
}
