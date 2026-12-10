package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimatePdfPolicyTest {
    @Test fun preservesStoredTotalsAndOmitsInternalNotes() {
        val row = EstimateItem(name = "Posa", unit = "m²", quantity = 10.0, unitPrice = 40.0,
            total = 399.99, description = "Descrizione cliente", internalNote = "SEGRETO_INTERNO")
        val record = EstimateRecord(number = "PREV-2026-001", status = EstimateStatuses.ACCEPTED,
            documentType = "Definitivo", items = mutableListOf(row), subtotal = 399.99, finalTotal = 389.99)
        val pdf = EstimatePdfPolicy.content(record, false)
        assertFalse(pdf.draft)
        assertTrue(pdf.body.contains("389,99"))
        assertTrue(pdf.body.contains("399,99"))
        assertTrue(pdf.body.contains("Descrizione cliente"))
        assertFalse(pdf.body.contains("SEGRETO_INTERNO"))
        assertEquals(389.99, record.finalTotal, 0.0)
        assertEquals(399.99, row.total, 0.0)
    }
    @Test fun draftMarkAndFilenameAreExplicit() {
        val r = EstimateRecord(number = "../abc", status = EstimateStatuses.READY)
        val preview = EstimatePdfPolicy.content(r, true)
        assertTrue(preview.heading.contains("NON SALVATA"))
        assertTrue(preview.draft)
        assertFalse(preview.filename.contains("/"))
        assertTrue(EstimatePdfPolicy.content(r.copy(status = EstimateStatuses.DRAFT), false).draft)
        assertFalse(EstimatePdfPolicy.content(r, false).draft)
    }
    @Test fun rejectsNonFiniteAndOversizedData() {
        assertTrue(runCatching { EstimatePdfPolicy.content(EstimateRecord(finalTotal = Double.NaN), false) }.isFailure)
        assertTrue(runCatching { EstimatePdfPolicy.content(EstimateRecord(generalDescription = "a".repeat(150001)), false) }.isFailure)
    }
}
