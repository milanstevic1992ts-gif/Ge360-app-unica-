package it.edilmilan.ge360.scanner
import org.junit.Assert.*
import org.junit.Test
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.InvoicePaymentLink

class SupplierIntelligenceTest {
    private val a=ScannerDocument(ge360Id="550e8400-e29b-41d4-a716-446655440000",type="FATTURA",supplier="Edile A",supplierVat="12345678903",
        documentNumber="1/26",documentDate="2026-01-01",totalAmount=122.0,taxableAmount=100.0,vatAmount=22.0,
        ocrText="FATTURA N. 1/26\nIMPONIBILE 100,00\nIVA 22,00\nTOTALE FATTURA 122,00")
    @Test fun vatGroupsAliasesOnlyAfterConfirmation() {
        assertEquals("12345678903",SupplierIntelligence.vat("IT 12345678903"))
        assertNull(SupplierIntelligence.vat("12345678901"))
        val b=a.copy(ge360Id="b",supplier="Edile A SRL")
        val c=a.copy(ge360Id="c",supplierVat="")
        val groups=SupplierIntelligence.profiles(listOf(a,b,c))
        assertEquals(2,groups.size)
        assertEquals(2,groups.first().documents.size)
        assertEquals(2,groups.first().aliases.size)
        assertTrue(SupplierIntelligence.possibleDuplicate(a,b))
        assertFalse(SupplierIntelligence.possibleDuplicate(a,b.copy(documentNumber="2/26")))
        assertEquals(1,SupplierIntelligence.suggestions(groups,"",listOf("12345678903")).size)
    }
    @Test fun excludesDuplicateAndLegacyAndCountsOnlyLinkedPayments() {
        val ref=InvoicePaymentLink.identity(a.ge360Id,a.supplier,a.documentNumber,a.documentDate)
        val pay=FinanceRecord(ge360Id="payment",amount=50.0,date="2026-01-02",note=ref.marker())
        val p=SupplierIntelligence.profiles(listOf(a)).single()
        val result=SupplierIntelligence.summary(p,listOf(a),listOf(pay))
        assertEquals(12200L,result.billed)
        assertEquals(5000L,result.linkedPaid)
        assertEquals(7200L,result.residual)
        assertEquals(1,SupplierIntelligence.summary(p,listOf(a,a.copy(ge360Id="b",supplier="Alias")),listOf(pay)).excluded)
        val old=a.copy(expenseGe360Id="legacy")
        assertEquals(1,SupplierIntelligence.summary(SupplierIntelligence.profiles(listOf(old)).single(),listOf(old),emptyList()).excluded)
    }
}
