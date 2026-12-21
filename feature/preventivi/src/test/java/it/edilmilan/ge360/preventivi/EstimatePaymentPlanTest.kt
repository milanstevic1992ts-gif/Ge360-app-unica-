package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class EstimatePaymentPlanTest {
    private fun job(name: String, price: Double) = EstimateItem(name = name, total = price)
    private fun plan(vararg jobs: EstimateItem) = EstimateRecord(items = jobs.toMutableList(), finalTotal = 1000.06)

    @Test fun bathroomUsesActualWeightsAndPhaseOrder() {
        val record = plan(job("Posa piastrelle", 500.0), job("Demolizione piastrelle", 450.0),
            job("Pulizia finale", 50.0))
        val rates = EstimatePaymentPlan.rates(record)
        assertEquals(listOf(40,40,20), rates.map { it.percent })
        assertTrue("rimozioni" in rates[0].condition)
        assertTrue("posa e rivestimenti" in rates[1].condition)
        assertTrue("consegna" in rates[2].condition)
        assertEquals(listOf("400.02","400.02","200.02"), rates.map { it.amount.toString() })
    }

    @Test fun paintingExcludesExtras() {
        val record = plan(job("Tinteggiatura", 900.0), job("Demolizione", 5000.0).apply { optional = true },
            job("Cartongesso", 6000.0).apply { included = false })
        val rates = EstimatePaymentPlan.rates(record)
        assertTrue(rates.take(2).all { "pitturazione" in it.condition })
        assertTrue("80%" in rates[1].condition)
        assertTrue(rates.all { "+ IVA" in it.price })
    }

    @Test fun unknownWorkDoesNotInventPhases() {
        val rates = EstimatePaymentPlan.rates(plan(job("Intervento speciale", 123.0)))
        assertFalse(rates.any { "indicativa" in it.condition })
    }

    @Test fun pendingAmountsAreNotPromised() {
        val record = plan(job("Rasatura", 0.0).apply {
            unit = "m²"
            internalNote = SimpleEstimatePricing.TO_DEFINE_MARKER
        })
        assertTrue(EstimatePaymentPlan.rates(record).all { it.amount == null })
    }

    @Test fun balanceReconcilesEveryCent() {
        val record = plan(job("Controsoffitto", 80.0), job("Pittura", 20.0))
        for (cents in 0..10000) {
            record.finalTotal = cents / 100.0
            val rates = EstimatePaymentPlan.rates(record)
            assertEquals(BigDecimal.valueOf(cents.toLong(), 2), rates.sumOf { it.amount!! })
            assertTrue(rates.all { it.amount!!.signum() >= 0 })
        }
    }

    @Test fun expressIncludesTheSamePlanAndLongText() {
        val record = plan(job("Rasatura", 430.0), job("Pittura", 570.0))
        record.generalDescription = "È prevista una finitura liscia. ".repeat(100)
        val pdf = EstimatePdfPolicy.content(record, false)
        assertTrue(record.generalDescription in pdf.body)
        assertTrue(EstimatePaymentPlan.summary(record) in pdf.body)
    }

    @Test fun longParagraphPreservesEveryLineExactlyOnce() {
        val positions = (1..2000).runningFold(0) { y, i -> y + 11 + i % 7 }
        val chunks = EstimatePageBreaks.ranges(2000, 320, { positions[it] }, { positions[it + 1] })
        assertEquals((0 until 2000).toList(), chunks.flatMap { it.toList() })
        assertTrue(chunks.all { positions[it.last + 1] - positions[it.first] <= 320 })
    }

    @Test fun exactFitDoesNotCreateAnotherPage() {
        assertEquals(listOf(0..9), EstimatePageBreaks.ranges(10, 100, { it * 10 }, { (it + 1) * 10 }))
    }
}
