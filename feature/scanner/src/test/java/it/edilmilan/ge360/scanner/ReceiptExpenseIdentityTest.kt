package it.edilmilan.ge360.scanner
import it.edilmilan.ge360.spese.FinanceRecord
import org.junit.Assert.*
import org.junit.Test
class ReceiptExpenseIdentityTest {
    @Test fun stableIdAndRecovery() {
        assertEquals(ReceiptExpenseIdentity.forDocument("doc1"), ReceiptExpenseIdentity.forDocument("doc1"))
        assertNotEquals(ReceiptExpenseIdentity.forDocument("doc1"), ReceiptExpenseIdentity.forDocument("doc2"))
        val a = FinanceRecord(amount = 12.30, date = "2026-12-10", jobsiteId = "a", note = "Supplier")
        assertTrue(ReceiptExpenseIdentity.sameMovement(a, a.copy()))
        assertFalse(ReceiptExpenseIdentity.sameMovement(a, a.copy(jobsiteId = "b")))
        assertFalse(ReceiptExpenseIdentity.sameMovement(a, a.copy(amount = 12.31)))
    }
}
