package it.edilmilan.ge360

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class PaymentRatesTest {
    private val start = LocalDate.of(2027, 1, 11) // lunedi'
    private fun rates(others: Boolean = false) =
        PaymentRates.build("e1", "2027-001", listOf(40, 40, 20), listOf(400_000, 400_000, 200_000), start, 10, others)

    @Test fun threeRatesWithDatesInsideTheJob() {
        val r = rates()
        assertEquals(listOf("1ª rata 40%", "2ª rata 40%", "Saldo 20%"), r.map { it.title })
        assertEquals(listOf(40, 80, 100), r.map { it.threshold })
        assertEquals(1_000_000L, r.sumOf { it.cents })
        assertEquals(listOf(LocalDate.of(2027, 1, 14), LocalDate.of(2027, 1, 20), LocalDate.of(2027, 1, 22)), r.map { it.due })
        assertEquals(r.map { it.threshold }, r.map { PaymentRates.threshold(it.note) })
        assertTrue(rates(others = true).all { it.title.endsWith("2027-001") })
    }

    @Test fun retryUsesTheSameKeys() {
        assertEquals(rates().map { it.key }, rates(others = true).map { it.key })
        assertEquals(3, rates().map { it.key }.distinct().size)
        assertTrue(PaymentRates.build("e1", "", listOf(40, 40, 20), listOf(0, 0, 0), start, 3).isEmpty())
    }

    @Test fun manualMilestonesAreNeverAutomatic() {
        assertNull(PaymentRates.threshold(""))
        assertNull(PaymentRates.threshold("Acconto impianti, 40% dei lavori"))
    }

    @Test fun progressFollowsTheValue() {
        val w = PaymentRates.weights(listOf(4000.0, 5000.0, 1000.0))
        assertEquals(listOf(400, 500, 100), w)
        fun p(a: Int, b: Int, done: Boolean) = PaymentRates.progress(listOf(
            PaymentRates.Work(w[0], a, false), PaymentRates.Work(w[1], b, false), PaymentRates.Work(w[2], 0, done)))
        assertEquals(40, p(100, 0, false))
        assertEquals(39, p(99, 0, false))
        assertEquals(75, p(100, 50, true))
        assertNull(PaymentRates.progress(emptyList()))
        assertTrue(PaymentRates.weights(listOf(0.0, 0.0)).all { it == 1 })
    }

    @Test fun eveningSpeaksOnlyWhenUseful() {
        val today = LocalDate.of(2027, 1, 14)
        fun open(planned: Boolean, request: Boolean, due: LocalDate?, changed: LocalDate) =
            PaymentRates.Open("1ª rata", planned, request, due, changed)
        assertTrue(PaymentRates.evening(open(false, true, today, today), true, today)!!.contains("puoi chiederla"))
        assertNull(PaymentRates.evening(open(false, true, today, today), false, today))
        assertTrue(PaymentRates.evening(open(false, true, null, today.minusDays(3)), false, today)!!.contains("ancora"))
        assertNull(PaymentRates.evening(open(false, true, null, today.minusDays(4)), false, today))
        assertTrue(PaymentRates.evening(open(true, false, today, today), false, today)!!.contains("aggiorna"))
        assertNull(PaymentRates.evening(open(true, false, today.plusDays(1), today), false, today))
        assertNull(PaymentRates.evening(open(false, false, today, today), false, today))
    }

    @Test fun messageSaysVatOnlyForAutomaticRates() {
        assertTrue(LiveRules.sal("Laura", "1ª rata 40%", 400_000, 42, null, null, vat = true).contains("+ IVA per 1ª rata 40%"))
        assertFalse(LiveRules.sal("Laura", "SAL", 400_000, 42, null, null).contains("IVA"))
    }
}
