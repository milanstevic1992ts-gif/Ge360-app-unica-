package it.edilmilan.ge360.scanner

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class MonthlyInvoiceAllocationTest {
    private val invoice = ScannerDocument(ge360Id = "550e8400-e29b-41d4-a716-446655440010", type = "FATTURA",
        supplier = "Edil Alfa", supplierVat = "12345678903", documentNumber = "30/26", documentDate = "2026-12-31",
        taxableAmount = 370.0,
        ocrText = "FATTURA N. 30/26\nRif. DDT 10/26\nRif. DDT 11/26\nRif. DDT 12/26\nMalta | 25 | SACCHI | 250,00\nRete | 12 | MQ | 120,00")
    private val viaCantu = ScannerDocument(ge360Id = "550e8400-e29b-41d4-a716-446655440011", type = "DDT",
        supplier = "Alfa SRL", supplierVat = "12345678903", documentNumber = "10/26", documentDate = "2026-12-03",
        jobsiteId = "cantu", jobsiteTitle = "Via Cantu", ocrText = "DOCUMENTO DI TRASPORTO\nMalta SACCHI 10\nRete MQ 10")
    private val altro = viaCantu.copy(ge360Id = "550e8400-e29b-41d4-a716-446655440012", documentNumber = "11/26",
        documentDate = "2026-12-09", jobsiteId = "giulia", jobsiteTitle = "Via Giulia",
        ocrText = "DOCUMENTO DI TRASPORTO\nMalta SACCHI 15")
    private val nonFatturato = viaCantu.copy(ge360Id = "550e8400-e29b-41d4-a716-446655440013", documentNumber = "13/26",
        documentDate = "2026-12-20")

    @Test fun splitsTaxableAcrossJobsitesByDeliveredValue() {
        val r = MonthlyInvoiceAllocation.allocate(invoice, listOf(invoice, viaCantu, altro, nonFatturato))
        assertFalse(r.estimated)
        assertEquals(21143L, r.shares.single { it.jobsiteId == "cantu" }.taxableCents)
        assertEquals(15857L, r.shares.single { it.jobsiteId == "giulia" }.taxableCents)
        assertEquals(37000L, r.shares.sumOf { it.taxableCents })
    }

    @Test fun reportsMissingAndUnbilledDeliveryNotes() {
        val r = MonthlyInvoiceAllocation.allocate(invoice, listOf(invoice, viaCantu, altro, nonFatturato))
        assertEquals(listOf("12/26"), r.missingDdtNumbers)
        assertEquals(listOf("13/26"), r.unbilled.map { it.documentNumber })
    }

    @Test fun fallsBackToEqualSplitWhenPricesDoNotMatch() {
        val unpriced = altro.copy(ocrText = "DOCUMENTO DI TRASPORTO\nProfili PZ 5")
        val r = MonthlyInvoiceAllocation.allocate(invoice, listOf(invoice, viaCantu, unpriced))
        assertTrue(r.estimated)
        assertEquals(18500L, r.shares.single { it.jobsiteId == "cantu" }.taxableCents)
        assertEquals(37000L, r.shares.sumOf { it.taxableCents })
    }

    @Test fun splitKeepsEveryCent() {
        val parts = MonthlyInvoiceAllocation.split(100L, mapOf("a" to BigDecimal.ONE, "b" to BigDecimal.ONE, "c" to BigDecimal.ONE))
        assertEquals(100L, parts.values.sum())
    }
}
