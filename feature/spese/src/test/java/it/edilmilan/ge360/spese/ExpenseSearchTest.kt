package it.edilmilan.ge360.spese

import org.junit.Assert.*
import org.junit.Test

class ExpenseSearchTest {
    private fun row(amount: Double, category: String, date: String = "2026-12-19", type: FinanceType = FinanceType.EXPENSE, note: String = "") =
        FinanceRecord(ge360Id = "$amount$category$date", type = type, amount = amount, category = category, date = date, note = note)

    @Test fun datesAreFoundAsPeopleWriteThem() {
        assertEquals("2026-12-19", ExpenseSearch.datePattern("19/12/2026"))
        assertEquals("2026-12-09", ExpenseSearch.datePattern("9-12-26"))
        assertEquals("%-12-19", ExpenseSearch.datePattern("19/12"))
        assertEquals("2026-12-%", ExpenseSearch.datePattern("12/2026"))
        listOf("32/12", "19/13", "colla", "1250", "").forEach { assertNull(it, ExpenseSearch.datePattern(it)) }
    }

    @Test fun wildcardsAreSearchedAsText() = assertEquals("100\\%\\_a\\\\b", ExpenseSearch.escape("100%_a\\b"))

    @Test fun totalsCountOnlyExpensesInCents() {
        val rows = listOf(row(0.1, "Casa"), row(0.2, "Casa", "2026-12-18"), row(50.0, "Materiali"), row(900.0, "Cliente", type = FinanceType.INCOME))
        assertEquals(listOf("Materiali" to 5000L, "Casa" to 30L), ExpenseOverview.byCategory(rows).map { it.category to it.cents })
        assertEquals(mapOf("2026-12-19" to 5010L, "2026-12-18" to 20L), ExpenseOverview.spentByDay(rows))
    }

    @Test fun monthInProgressIsComparedWithTheSameDays() {
        val rows = listOf(row(10.0, "Casa", "2026-11-05"), row(20.0, "Casa", "2026-11-25"), row(99.0, "Cliente", "2026-11-01", FinanceType.INCOME))
        assertEquals(1000L, ExpenseOverview.spentUntil(rows, 19))
        assertEquals(3000L, ExpenseOverview.spentUntil(rows, 31))
    }

    @Test fun jobsiteTotalsKeepCompanyCostsWithoutJobsite() {
        val rows = listOf(row(10.0, "Materiali").copy(jobsiteId = "a", jobsiteTitle = "Bagno"), row(30.0, "Carburante"),
            row(50.0, "Casa").copy(scope = FinanceScope.PRIVATE))
        assertEquals(listOf("Senza cantiere" to 3000L, "Bagno" to 1000L), ExpenseOverview.byJobsite(rows).map { it.category to it.cents })
    }

    @Test fun invoiceReferenceIsHiddenButNotLost() {
        val marker = "[GE360-INVOICE:11111111-2222-3333-4444-555555555555:99999999-8888-7777-6666-555555555555]"
        assertEquals("Edilcasa · FATTURA", ExpenseOverview.readableNote("Edilcasa · FATTURA\n$marker"))
        assertEquals(marker, ExpenseOverview.technicalNote("Edilcasa · FATTURA\n$marker"))
        assertEquals("", ExpenseOverview.technicalNote("solo testo"))
    }

    @Test fun collaboratorPaymentsAreRecognised() {
        assertTrue(ExpenseOverview.collaboratorPayment("weekly-pay:p:2026-12-14"))
        assertTrue(ExpenseOverview.collaboratorPayment("monthly-pay:p:2026-12:x"))
        assertFalse(ExpenseOverview.collaboratorPayment("11111111-2222-3333-4444-555555555555"))
    }
}
