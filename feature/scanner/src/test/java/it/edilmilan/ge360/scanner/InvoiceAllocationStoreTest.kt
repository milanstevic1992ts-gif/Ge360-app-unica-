package it.edilmilan.ge360.scanner

import org.junit.Assert.assertEquals
import org.junit.Test

class InvoiceAllocationStoreTest {
    @Test fun vatFollowsTaxableWeightsToTheCent() {
        val invoice = ScannerDocument(ge360Id = "550e8400-e29b-41d4-a716-446655440020", type = "FATTURA",
            documentNumber = "30/26", documentDate = "2026-12-31", taxableAmount = 370.0, vatAmount = 81.4)
        val result = MonthlyInvoiceAllocation.Result(emptyList(), emptyList(), emptyList(), listOf(
            MonthlyInvoiceAllocation.Share("cantu", "Via Cantu", listOf("10/26"), 21143L),
            MonthlyInvoiceAllocation.Share("giulia", "Via Giulia", listOf("11/26"), 15857L)
        ), estimated = false, warnings = emptyList())
        val rows = InvoiceAllocationStore.rows(invoice, result, now = 1L)
        assertEquals(rows, InvoiceAllocationStore.decode(InvoiceAllocationStore.encode(rows)))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            InvoiceAllocationStore.decode(InvoiceAllocationStore.encode(rows + rows.first()))
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            InvoiceAllocationStore.decode(InvoiceAllocationStore.encode(listOf(rows.first(), rows.last().copy(confirmedAt = 2L))))
        }
        assertEquals(8140L, rows.sumOf { it.vatCents })
        assertEquals(4651L, rows.single { it.jobsiteId == "cantu" }.vatCents)
    }
}
