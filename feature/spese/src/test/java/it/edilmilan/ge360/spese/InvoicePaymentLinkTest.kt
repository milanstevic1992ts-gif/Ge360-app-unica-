package it.edilmilan.ge360.spese
import org.junit.Assert.*
import org.junit.Test

class InvoicePaymentLinkTest {
    private val ref=InvoicePaymentLink.identity("550e8400-e29b-41d4-a716-446655440000","Fornitore A","123/26","2026-01-01")
    private fun row(id:String, amount:Double)=FinanceRecord(ge360Id=id,amount=amount,date="2026-01-02",note="bonifico\n"+ref.marker())
    @Test fun existingPaymentsOnlyAndExactBalance() {
        val a=row("a",500.0); val b=row("b",220.0)
        val balance=InvoicePaymentLink.balance(122000,listOf(a,b),ref,"")
        assertEquals(72000L,balance.paid)
        assertEquals(50000L,balance.remaining)
        assertTrue(runCatching { InvoicePaymentLink.balance(122000,listOf(a,a),ref,"") }.isFailure)
        assertTrue(runCatching { InvoicePaymentLink.balance(122000,listOf(a.copy(scope=FinanceScope.PRIVATE)),ref,"") }.isFailure)
    }
    @Test fun duplicateIdentityAndNoteMarkers() {
        val other=InvoicePaymentLink.identity("550e8400-e29b-41d4-a716-446655440001"," fornitore  a ","123/26","2026-01-01")
        assertEquals(ref.key,other.key)
        assertEquals(listOf(ref),InvoicePaymentLink.refs("note\n"+ref.marker()))
        assertEquals(1,InvoicePaymentLink.linked(listOf(row("a",500.0)),other).size)
        assertTrue(runCatching { InvoicePaymentLink.balance(122000,listOf(row("a",500.0)),other,"") }.isFailure)
    }
}
