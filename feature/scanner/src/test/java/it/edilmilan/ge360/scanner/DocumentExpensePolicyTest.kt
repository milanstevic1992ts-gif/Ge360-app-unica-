package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.spese.FinanceRecord
import org.junit.Assert.*
import org.junit.Test

class DocumentExpensePolicyTest {
    private fun id(n: Int) = "00000000-0000-4000-8000-" + n.toString().padStart(12, '0')
    private fun doc(n: Int, type: String, total: Double? = null, number: String = "$n", date: String = "2026-12-10",
                    supplier: String = "Edilcasa", ocr: String = "", expense: String = "") = ScannerDocument(id = n.toLong(), ge360Id = id(n),
        type = type, totalAmount = total, documentNumber = number, documentDate = date, supplier = supplier, ocrText = ocr, expenseGe360Id = expense)
    private fun expense(id: String, amount: Double, note: String = "") = FinanceRecord(ge360Id = id, amount = amount, note = note, date = "2026-12-10")
    private fun need(doc: ScannerDocument, all: List<ScannerDocument> = listOf(doc), expenses: List<FinanceRecord> = emptyList()) =
        DocumentExpensePolicy.evaluate(doc, all, DocumentExpensePolicy.Ledger(expenses))?.need

    @Test fun everyPurchaseDocumentAsksForItsCost() {
        assertEquals(DocumentNeed.READY, need(doc(1, "SCONTRINO", 12.5)))
        assertEquals(DocumentNeed.AMOUNT, need(doc(1, "DDT")))
        assertEquals(DocumentNeed.AMOUNT, need(doc(1, "FIR")))
        assertEquals(DocumentNeed.TO_PAY, need(doc(1, "FATTURA", 100.0)))
        assertEquals(DocumentNeed.IDENTITY, need(doc(1, "FATTURA", 100.0, supplier = "")))
        assertNull(need(doc(1, "ALTRO", 100.0)))
        assertNull(need(doc(1, "FATTURA_COLLABORATORE", 100.0)))
        assertNull(need(doc(1, "DDT").copy(status = ScannerDocument.STATUS_NO_EXPENSE)))
    }

    @Test fun registeredDocumentsAreNotAskedAgain() {
        val receipt = doc(1, "SCONTRINO", 12.5, expense = "e")
        assertNull(need(receipt, expenses = listOf(expense("e", 12.5))))
        assertEquals("la spesa e' stata eliminata", DocumentNeed.READY, need(receipt))
    }

    @Test fun invoiceWaitsUntilItIsFullyPaid() {
        val invoice = doc(1, "FATTURA", 100.0)
        val marker = requireNotNull(DocumentExpensePolicy.identity(invoice)).marker()
        val item = DocumentExpensePolicy.evaluate(invoice, listOf(invoice), DocumentExpensePolicy.Ledger(listOf(expense("a", 40.0, marker))))
        assertEquals(DocumentNeed.BALANCE, item?.need)
        assertEquals(6000L, item?.proposedCents)
        assertNull(need(invoice, expenses = listOf(expense("a", 40.0, marker), expense("b", 60.0, marker))))
    }

    @Test fun deliveryQuotedByAnInvoiceIsNotCountedTwice() {
        val ddt = doc(1, "DDT", 80.0, number = "77")
        val invoice = doc(2, "FATTURA", 97.6, date = "2026-12-15", ocr = "DDT n. 77")
        assertNull(need(ddt, listOf(ddt, invoice)))
        assertEquals(DocumentNeed.READY, need(ddt, listOf(ddt, invoice.copy(supplier = "Altro fornitore"))))
    }

    @Test fun invoiceArrivingAfterARegisteredDeliveryAsksFirst() {
        val ddt = doc(1, "DDT", 80.0, number = "77", expense = "e")
        val invoice = doc(2, "FATTURA", 97.6, date = "2026-12-15")
        val ledger = DocumentExpensePolicy.Ledger(listOf(expense("e", 80.0)))
        val item = DocumentExpensePolicy.evaluate(invoice, listOf(ddt, invoice), ledger)
        assertEquals(DocumentNeed.DELIVERY_OVERLAP, item?.need)
        assertEquals(listOf(ddt.ge360Id), item?.deliveries?.map { it.ge360Id })
        assertEquals(DocumentNeed.TO_PAY, DocumentExpensePolicy.evaluate(invoice.copy(documentDate = "2027-06-15"), listOf(ddt, invoice), ledger)?.need)
    }

    @Test fun categoriesFollowTheDocument() {
        assertEquals("Smaltimenti", DocumentExpensePolicy.category(doc(1, "FIR")))
        assertEquals("Materiali", DocumentExpensePolicy.category(doc(1, "DDT")))
        assertEquals("Noleggi", DocumentExpensePolicy.category(doc(1, "FATTURA").copy(category = "Noleggi")))
    }
}
