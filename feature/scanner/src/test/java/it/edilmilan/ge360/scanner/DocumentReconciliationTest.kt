package it.edilmilan.ge360.scanner

import org.junit.Assert.*
import org.junit.Test

class DocumentReconciliationTest {
    private val invoice=ScannerDocument(ge360Id="550e8400-e29b-41d4-a716-446655440000",type="FATTURA",
        supplier="Edil Alfa",supplierVat="12345678903",documentNumber="20/26",documentDate="2026-12-10",jobsiteId="site",
        ocrText="FATTURA N. 20/26\nRif. DDT 10/26\nRif. DDT 11/26\nMalta | 25 | SACCHI | 250,00\nRete | 12 | MQ | 120,00")
    private val ddt=ScannerDocument(ge360Id="550e8400-e29b-41d4-a716-446655440001",type="DDT",
        supplier="Alfa SRL",supplierVat="12345678903",documentNumber="10/26",documentDate="2026-12-01",jobsiteId="site",
        ocrText="DOCUMENTO DI TRASPORTO\nMalta SACCHI 10\nRete MQ 10")
    private val second=ddt.copy(ge360Id="550e8400-e29b-41d4-a716-446655440002",documentNumber="11/26",
        ocrText="DOCUMENTO DI TRASPORTO\nMalta SACCHI 15\nProfili PZ 5")
    @Test fun compatibleSupplierDateAndScope() {
        assertTrue(DocumentReconciliation.compatible(invoice,ddt))
        assertTrue("la fattura mensile copre piu cantieri",DocumentReconciliation.compatible(invoice,ddt.copy(jobsiteId="other")))
        assertFalse(DocumentReconciliation.compatible(invoice,ddt.copy(documentDate="2026-12-11")))
        assertFalse(DocumentReconciliation.compatible(invoice,ddt.copy(supplierVat="",supplier="Other")))
        assertEquals(setOf("10/26","11/26"),DocumentReconciliation.references(invoice.ocrText))
    }
    @Test fun comparisonAggregatesOnlyMatchingNamesAndUnits() {
        val report=DocumentReconciliation.compare(invoice,listOf(ddt,second))
        assertFalse(report.unavailable)
        val malta=report.rows.single { it.description=="MALTA" }
        assertEquals(DocumentReconciliation.Difference.SAME,malta.difference)
        assertEquals("25",malta.delivered!!.toPlainString())
        assertEquals(DocumentReconciliation.Difference.DIFFERENT,report.rows.single { it.description=="RETE" }.difference)
        assertEquals(DocumentReconciliation.Difference.ONLY_DELIVERY,report.rows.single { it.description=="PROFILI" }.difference)
        assertTrue(DocumentReconciliation.compare(invoice,listOf(ddt.copy(ocrText="DDT"))).unavailable)
    }
    @Test fun persistedLinksDetectEditsDuplicatesAndMissingDocuments() {
        val linked=invoice.copy(ddtReconciliation=DocumentReconciliation.encode(invoice,listOf(ddt,second)))
        assertEquals(2,DocumentReconciliation.decode(linked.ddtReconciliation)!!.deliveries.size)
        assertTrue(DocumentReconciliation.validLinks(linked,listOf(linked,ddt,second)))
        assertFalse(DocumentReconciliation.validLinks(linked,listOf(linked,ddt)))
        assertFalse(DocumentReconciliation.validLinks(linked,listOf(linked,ddt.copy(ocrText="DDT\nMalta SACCHI 99"),second)))
        assertFalse(DocumentReconciliation.validLinks(linked,listOf(linked,ddt,second,ddt.copy(ge360Id="duplicate"))))
        assertEquals(DocumentReconciliation.fingerprint(ddt),DocumentReconciliation.fingerprint(ddt.copy(pdfPath="/restore/new.pdf",updatedAt=99)))
        assertTrue(runCatching { DocumentReconciliation.decode("invalid") }.isFailure)
        assertTrue(runCatching { DocumentReconciliation.encode(invoice,listOf(ddt,ddt)) }.isFailure)
    }
    @Test fun secondOwnerInvalidatesConfirmedStatus() {
        val first=invoice.copy(ddtReconciliation=DocumentReconciliation.encode(invoice,listOf(ddt)))
        val other=invoice.copy(ge360Id="550e8400-e29b-41d4-a716-446655440003",documentNumber="21/26")
        val linkedOther=other.copy(ddtReconciliation=DocumentReconciliation.encode(other,listOf(ddt)))
        assertFalse(DocumentReconciliation.validLinks(first,listOf(first,linkedOther,ddt)))
    }
}
