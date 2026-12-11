package it.edilmilan.ge360.scanner

import org.junit.Assert.*
import org.junit.Test

class DocumentAuditPolicyTest {
    private val saved=ScannerDocument(id=1,ge360Id="document",updatedAt=10)
    @Test fun staleEditorOrWrongUuidCannotOverwrite() {
        DocumentAuditPolicy.checkWrite(saved,saved.copy(supplier="corrected"),saved)
        assertTrue(runCatching { DocumentAuditPolicy.checkWrite(saved.copy(updatedAt=11),saved,saved) }.isFailure)
        assertTrue(runCatching { DocumentAuditPolicy.checkWrite(null,saved,saved) }.isFailure)
        assertTrue(runCatching { DocumentAuditPolicy.checkWrite(saved,saved.copy(ge360Id="other"),null) }.isFailure)
        assertTrue(runCatching { DocumentAuditPolicy.checkWrite(saved,saved.copy(id=0),saved.copy(id=0)) }.isFailure)
    }
    @Test fun archiveOnlyDocumentsCannotChangeCashEvenWhenReclassified() {
        listOf("FIR","DDT","FATTURA").forEach { type ->
            assertFalse(DocumentAuditPolicy.mayUpdateExpense(type,"SCONTRINO",null))
            assertFalse(DocumentAuditPolicy.mayUpdateExpense("SCONTRINO",type,null))
            assertFalse(DocumentAuditPolicy.mayUpdateExpense("SCONTRINO","SCONTRINO",type))
        }
        assertTrue(DocumentAuditPolicy.mayUpdateExpense("SCONTRINO","SCONTRINO","SCONTRINO"))
    }
    @Test fun amountValidationIsExactAndNoScientificNotation() {
        assertEquals(1220.50,DocumentAuditPolicy.amount("1.220,50")!!,0.0)
        assertNull(DocumentAuditPolicy.amount("1.000"))
        assertNull(DocumentAuditPolicy.amount("1e3"))
        assertNull(DocumentAuditPolicy.amount("1.001"))
        assertNull(DocumentAuditPolicy.amount("NaN"))
        assertNull(DocumentAuditPolicy.amount("90071992547409,93"))
    }
}
