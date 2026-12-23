package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.spese.FinanceRecord
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class InvoiceSquareTest {
    private fun id(n: Int) = "00000000-0000-4000-8000-" + n.toString().padStart(12, '0')
    private fun ddt(n: Int, number: String, day: Int, site: String = "") = ScannerDocument(id = n.toLong(), ge360Id = id(n), type = "DDT",
        documentNumber = number, documentDate = "2026-12-" + day.toString().padStart(2, '0'), supplier = "Edilcasa", jobsiteId = site, expenseGe360Id = "e$n")
    private fun invoice(total: Double, ocr: String = "", date: String = "2026-12-31", taxable: Double? = null) = ScannerDocument(id = 90, ge360Id = id(90),
        type = "FATTURA", documentNumber = "500", documentDate = date, supplier = "EDILCASA", totalAmount = total, taxableAmount = taxable, ocrText = ocr)
    private fun ledger(vararg euro: Pair<Int, Double>) = DocumentExpensePolicy.Ledger(euro.map { (n, value) -> FinanceRecord(ge360Id = "e$n", amount = value) })
    private val first = ddt(1, "77", 3, "casa"); private val second = ddt(2, "0081/26", 15, "bagno")
    private val quoted = "DDT n. 77\nDDT n. 81/26"

    @Test fun smallDifferencesAreIgnoredButVatIsNot() {
        fun square(total: Double, cost: Double) = InvoiceSquare.statement(invoice(total), listOf(ddt(1, "77", 3)), ledger(1 to cost))
        assertTrue(square(187.5, 183.0).balanced)
        assertTrue(square(2018.0, 2000.0).balanced)
        assertFalse(square(193.0, 183.0).balanced)
        assertFalse(square(2030.0, 2000.0).balanced)
        assertEquals(22, square(24.4, 20.0).vatRate)
        assertFalse(square(24.4, 20.0).balanced)
    }

    @Test fun panelChoiceHoldsOnlyForTheSameInvoiceDdtAndAmounts() {
        val raw = """[{"invoiceId":"${id(90)}","choice":"ddt","invoiceCents":19300,"ddtCents":18300,"ddtIds":["${id(1)}"],"decidedAt":1},
            {"invoiceId":"x","choice":"boh","invoiceCents":1,"ddtCents":1,"ddtIds":["y"]}, {"invoiceId":"z"}]"""
        val decision = PanelDecisions.parse(raw).single()
        assertEquals(PanelDecisions.Choice.DDT, decision.choice)
        val rows = listOf(ddt(1, "77", 3))
        fun holds(total: Double, cost: Double, selected: List<ScannerDocument> = rows, invoice: ScannerDocument = invoice(total)) =
            PanelDecisions.holds(decision, invoice, selected, InvoiceSquare.statement(invoice, selected, ledger(1 to cost, 2 to 0.0)))
        assertTrue(holds(193.0, 183.0))
        assertFalse(holds(200.0, 183.0))
        assertFalse(holds(193.0, 150.0))
        assertFalse(holds(193.0, 183.0, rows + ddt(2, "78", 4)))
        assertFalse(holds(193.0, 183.0, invoice = invoice(193.0).copy(ge360Id = id(91))))
        val applied = invoice(193.0).let { it.copy(ddtReconciliation =
            DocumentReconciliation.encode(it, rows, DocumentReconciliation.Accepted(18_300, 19_300))) }
        assertFalse(holds(193.0, 183.0, invoice = applied))
        assertTrue(PanelDecisions.parse("rotto").isEmpty())
    }

    @Test fun choosingTheDdtHoldsOnlyForTheseAmounts() {
        val rows = listOf(ddt(1, "77", 3))
        fun link(invoice: ScannerDocument) = invoice.copy(ddtReconciliation =
            DocumentReconciliation.encode(invoice, rows, DocumentReconciliation.Accepted(18_300, 19_300)))
        val invoice = link(invoice(193.0))
        val chosen = InvoiceSquare.statement(invoice, rows, ledger(1 to 183.0))
        assertTrue(chosen.ddtAccepted && chosen.settled && !chosen.balanced)
        assertEquals(setOf(rows.single().ge360Id), InvoiceSquare.linkedIds(invoice))
        assertFalse(InvoiceSquare.statement(invoice, rows, ledger(1 to 150.0)).settled)
        assertFalse(InvoiceSquare.statement(invoice.copy(totalAmount = 200.0), rows, ledger(1 to 183.0)).settled)
        assertTrue(invoice.ddtReconciliation.lines().first().endsWith("|ddt:18300:19300"))
        assertTrue(runCatching { DocumentReconciliation.decode(invoice.ddtReconciliation.replace("ddt:", "x:")) }.isFailure)
    }

    @Test fun exactAndRoundedTotalsSquare() {
        val rows = listOf(first, second)
        val exact = InvoiceSquare.statement(invoice(300.0, quoted), rows, ledger(1 to 100.0, 2 to 200.0))
        assertTrue(exact.balanced && exact.complete)
        assertTrue(InvoiceSquare.statement(invoice(300.04), rows, ledger(1 to 100.0, 2 to 200.0)).balanced)
        assertFalse(InvoiceSquare.statement(invoice(310.0), rows, ledger(1 to 100.0, 2 to 200.0)).balanced)
    }

    @Test fun missingDeliveryIsNamed() {
        val statement = InvoiceSquare.statement(invoice(300.0, quoted), listOf(first), ledger(1 to 100.0))
        assertEquals(1, statement.missing.size)
        assertTrue(InvoiceSquare.sameNumber("81", statement.missing.single()))
        assertEquals(20000L, statement.gapCents)
        assertFalse(statement.complete)
    }

    @Test fun vatForgottenOnDeliveriesIsRecognisedAndAdded() {
        val statement = InvoiceSquare.statement(invoice(366.0, quoted), listOf(first, second), ledger(1 to 100.0, 2 to 200.0))
        assertEquals(22, statement.vatRate)
        assertEquals(mapOf(first.ge360Id to 12200L, second.ge360Id to 24400L), InvoiceSquare.correction(statement))
    }

    @Test fun pricesPrintedOnTheInvoiceAreUsedOnlyWhenTheyAddUp() {
        val text = "DDT n. 77 del 03/12/2026\nMalta sacchi 10 5,00 50,00\nDDT n. 81/26 del 15/12/2026\nRete mq 10 15,00 150,00 22\nTOTALE IMPONIBILE 200,00"
        val good = invoice(244.0, text, taxable = 200.0)
        assertEquals(listOf(5000L, 15000L), InvoiceSquare.billedByDelivery(good).values.toList())
        assertTrue(InvoiceSquare.billedByDelivery(good.copy(taxableAmount = 210.0)).isEmpty())
        val statement = InvoiceSquare.statement(good, listOf(first, second), DocumentExpensePolicy.Ledger(emptyList()))
        assertEquals(2, statement.withoutAmount.size)
        assertEquals(mapOf(first.ge360Id to 6100L, second.ge360Id to 18300L), InvoiceSquare.correction(statement))
    }

    @Test fun oneMissingAmountIsTheDifferenceTwoAreNotGuessed() {
        val one = InvoiceSquare.statement(invoice(300.0), listOf(first, second), ledger(1 to 100.0))
        assertEquals(mapOf(second.ge360Id to 20000L), InvoiceSquare.correction(one))
        assertNull(InvoiceSquare.correction(InvoiceSquare.statement(invoice(300.0), listOf(first, second), ledger())))
    }

    @Test fun splitNeverLosesACent() {
        listOf(listOf(1L, 1L, 1L) to 10000L, listOf(333L, 667L, 1L) to 9999L).forEach { (weights, total) ->
            assertEquals(total, InvoiceSquare.allocate(total, weights).sum())
        }
        assertEquals(listOf(3334L, 3333L, 3333L), InvoiceSquare.allocate(10000, listOf(1, 1, 1)))
    }

    @Test fun numbersAreComparedAsPeopleReadThem() {
        assertTrue(InvoiceSquare.sameNumber("0077", "77"))
        assertTrue(InvoiceSquare.sameNumber("77/2026", "77/26"))
        assertFalse(InvoiceSquare.sameNumber("77/25", "77/26"))
        assertFalse(InvoiceSquare.sameNumber("", ""))
    }

    @Test fun deliveriesOfAnotherInvoiceAreNotProposedAgain() {
        val invoice = invoice(100.0)
        val older = invoice.copy(id = 91, ge360Id = id(91), documentNumber = "499").let { it.copy(ddtReconciliation = DocumentReconciliation.encode(it, listOf(first))) }
        assertEquals(listOf(second.ge360Id), InvoiceSquare.proposed(invoice, listOf(first, second, older, invoice)).map { it.ge360Id })
    }

    @Test fun sameSupplierWithAnotherSpellingIsRecognised() {
        assertEquals("EDILCASA", SupplierIntelligence.coreName("Edilcasa S.r.l."))
        assertEquals("ROSSI FIGLI", SupplierIntelligence.coreName("Rossi & Figli s.n.c."))
        assertTrue(DocumentReconciliation.sameSupplier(first, invoice(1.0).copy(supplier = "EDILCASA SRL")))
        assertFalse(DocumentReconciliation.sameSupplier(first, invoice(1.0).copy(supplier = "Edilmarket")))
        val other = first.copy(supplier = "Casa dell'edilizia")
        assertEquals(setOf("Casa dell'edilizia"), InvoiceSquare.otherNames(invoice(1.0), listOf(other, second)).keys)
    }

    @Test fun monthTellsWhichInvoiceIsStillExpected() {
        val rows = listOf(first, second)
        val ledger = ledger(1 to 100.0, 2 to 200.0)
        fun state(all: List<ScannerDocument>, today: LocalDate) = InvoiceSquare.month(YearMonth.of(2026, 12), all, ledger, today).single().state
        assertEquals(InvoiceSquare.MonthState.WAITING, state(rows, LocalDate.of(2027, 1, 10)))
        assertEquals(InvoiceSquare.MonthState.LATE, state(rows, LocalDate.of(2027, 1, 16)))
        val arrived = invoice(300.0)
        assertEquals(InvoiceSquare.MonthState.TO_CHECK, state(rows + arrived, LocalDate.of(2027, 1, 10)))
        val squared = arrived.copy(ddtReconciliation = DocumentReconciliation.encode(arrived, rows))
        assertEquals(InvoiceSquare.MonthState.SQUARED, state(rows + squared, LocalDate.of(2027, 1, 20)))
    }
}
