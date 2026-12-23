package it.edilmilan.ge360.scanner

import android.content.Context
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.ExpenseInbox
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import it.edilmilan.ge360.spese.FireflyFinanceSync
import it.edilmilan.ge360.spese.InvoicePaymentLink
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID

internal enum class DocumentGroup(val title: String) {
    SQUARE("Fatture da quadrare"), AMOUNT("Manca l'importo"), REGISTER("Da controllare"), PAY("Fatture da pagare")
}

/** What a purchase document still needs before its cost is in Spese. */
internal enum class DocumentNeed(val label: String, val group: DocumentGroup) {
    READY("Pronto da registrare", DocumentGroup.REGISTER),
    AMOUNT("Manca l'importo", DocumentGroup.AMOUNT),
    TO_PAY("Fattura da pagare", DocumentGroup.PAY),
    BALANCE("Resta un saldo da pagare", DocumentGroup.PAY),
    IDENTITY("Completa fornitore, numero e data", DocumentGroup.REGISTER),
    DUPLICATE("Sembra lo stesso documento già archiviato", DocumentGroup.REGISTER),
    RECONCILE("Da quadrare con i DDT", DocumentGroup.SQUARE),
    MISMATCH("Non quadra con i suoi DDT", DocumentGroup.SQUARE),
    DOUBLE("Contata due volte: fattura e DDT", DocumentGroup.SQUARE),
    SETTLE("Quadra con i DDT · da pagare", DocumentGroup.PAY)
}

/**
 * Which documents are a company cost and which would be counted twice.
 *
 * A DDT is recorded the day it arrives. The invoice that bills those DDT adds nothing: it checks
 * them (see [InvoiceSquare]). Only an invoice without DDT is a cost of its own.
 */
internal object DocumentExpensePolicy {
    data class Item(val document: ScannerDocument, val need: DocumentNeed, val proposedCents: Long?)

    /** Expenses by identifier, and cents already paid for each invoice. */
    class Ledger(expenses: List<FinanceRecord>) {
        private val amounts = expenses.associate { it.ge360Id to EconomicEngine.cents(it.amount) }
        private val paid = expenses.flatMap { row -> InvoicePaymentLink.refs(row.note).map { it.documentId to EconomicEngine.cents(row.amount) } }
            .groupBy({ it.first }, { it.second }).mapValues { EconomicEngine.sum(it.value) }
        fun has(id: String) = id.isNotBlank() && id in amounts
        fun cents(id: String): Long? = amounts[id]
        /** The document has an expense of its own, not only those of its DDT. */
        fun registered(doc: ScannerDocument) = has(doc.expenseGe360Id) || paidCents(doc.ge360Id) > 0
        fun paidCents(documentId: String): Long = paid[documentId] ?: 0L
    }

    fun purchase(doc: ScannerDocument): Boolean =
        doc.type in setOf("FATTURA", "DDT", "SCONTRINO", "RICEVUTA", "FIR") || ToolWarrantyArchive.isWarrantyReceipt(doc)

    fun category(doc: ScannerDocument): String = when {
        doc.category.isNotBlank() && doc.category != "Altro" -> doc.category
        doc.type == "FIR" -> "Smaltimenti"
        doc.type == "DDT" -> "Materiali"
        ToolWarrantyArchive.isWarrantyReceipt(doc) -> "Attrezzi"
        else -> doc.category.ifBlank { "Altro" }
    }

    /** The invoice whose own expense already includes this delivery. */
    fun coveredBy(ddt: ScannerDocument, all: List<ScannerDocument>, ledger: Ledger): ScannerDocument? {
        if (ddt.type != "DDT") return null
        return all.firstOrNull { invoice ->
            val linked = ddt.ge360Id in InvoiceSquare.linkedIds(invoice)
            invoice.type == "FATTURA" && (linked || InvoiceSquare.quotes(invoice, ddt)) && (ledger.registered(invoice) ||
                // A difference recorded for missing DDT already counts the one that turns up later.
                (!linked && ledger.has(ReceiptExpenseIdentity.forInvoiceDifference(invoice.ge360Id))))
        }
    }

    /** Null when nothing has to be done: already registered, not a purchase, or marked without cost. */
    fun evaluate(doc: ScannerDocument, all: List<ScannerDocument>, ledger: Ledger): Item? {
        if (!purchase(doc) || doc.status == ScannerDocument.STATUS_NO_EXPENSE) return null
        val total = InvoiceIntelligence.stored(doc.totalAmount)?.takeIf { it > 0 }
        if (doc.type != "FATTURA") {
            if (ledger.has(doc.expenseGe360Id) || coveredBy(doc, all, ledger) != null) return null
            return Item(doc, when {
                total == null -> DocumentNeed.AMOUNT
                DocumentReconciliation.duplicates(all, doc) -> DocumentNeed.DUPLICATE
                else -> DocumentNeed.READY
            }, total)
        }
        val paid = ledger.paidCents(doc.ge360Id)
        val own = ledger.registered(doc)
        val linked = InvoiceSquare.linkedIds(doc)
        val counted = all.filter { it.type == "DDT" && ledger.has(it.expenseGe360Id) && (it.ge360Id in linked || InvoiceSquare.quotes(doc, it)) }
        if (own) return when {
            counted.isNotEmpty() -> Item(doc, DocumentNeed.DOUBLE, total)
            paid > 0 && total != null && paid < total -> Item(doc, DocumentNeed.BALANCE, total - paid)
            else -> null
        }
        if (doc.ocrText.isNotBlank() && DocumentClassificationEngine.classify(doc.ocrText).creditNote) return null
        if (total == null) return Item(doc, DocumentNeed.AMOUNT, null)
        if (linked.isNotEmpty()) return when {
            !InvoiceSquare.statement(doc, InvoiceSquare.proposed(doc, all), ledger).let { it.settled && it.rows.size == linked.size } ->
                Item(doc, DocumentNeed.MISMATCH, total)
            doc.status == ScannerDocument.STATUS_INVOICE_PAID -> null
            else -> Item(doc, DocumentNeed.SETTLE, total)
        }
        return Item(doc, when {
            DocumentReconciliation.duplicates(all, doc) -> DocumentNeed.DUPLICATE
            InvoiceSquare.billsDeliveries(doc, all) -> DocumentNeed.RECONCILE
            identity(doc) == null -> DocumentNeed.IDENTITY
            else -> DocumentNeed.TO_PAY
        }, total)
    }

    fun identity(doc: ScannerDocument): InvoicePaymentLink.Ref? =
        runCatching { InvoicePaymentLink.identity(doc.ge360Id, doc.supplier, doc.documentNumber, doc.documentDate) }.getOrNull()
}

/** Moves the cost of purchase documents into the company expenses, once. */
object DocumentExpenses {
    private const val PREFS = "ge360_document_expenses"
    private const val KEY_SINCE = "since"

    /**
     * Documents archived before this feature may already be in Spese, typed by hand:
     * they are shown only on request, never counted as missing.
     */
    internal fun since(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getLong(KEY_SINCE, 0L)
        if (stored > 0) return stored
        return System.currentTimeMillis().also { prefs.edit().putLong(KEY_SINCE, it).apply() }
    }

    internal fun pending(context: Context, includeOld: Boolean): List<DocumentExpensePolicy.Item> {
        val from = since(context)
        val all = DocumentStore(context).use { it.list() }
        val ledger = DocumentExpensePolicy.Ledger(FinanceStore(context).use { it.all() })
        return all.filter { includeOld || it.createdAt >= from }.mapNotNull { DocumentExpensePolicy.evaluate(it, all, ledger) }
    }

    fun summary(context: Context): ExpenseInbox.Summary {
        val items = pending(context, includeOld = false)
        val toPay = items.filter { it.need.group == DocumentGroup.PAY }
        return ExpenseInbox.Summary(
            toComplete = items.count { it.need.group == DocumentGroup.AMOUNT || it.need.group == DocumentGroup.REGISTER },
            toSquare = items.count { it.need.group == DocumentGroup.SQUARE }, toPay = toPay.size,
            toPayCents = EconomicEngine.sum(toPay.map { it.proposedCents ?: 0L }),
            nextDue = toPay.mapNotNull { InvoiceSquare.dueDate(it.document) }.minOrNull()?.toString().orEmpty())
    }

    /** The same supplier read with two names: its free DDT take the name of the invoice. */
    internal fun unifySupplier(context: Context, invoice: ScannerDocument, deliveries: List<ScannerDocument>) {
        DocumentStore(context).use { store ->
            deliveries.forEach { old ->
                val doc = store.getByGe360Id(old.ge360Id) ?: return@forEach
                store.save(doc.copy(supplier = invoice.supplier, supplierVat = invoice.supplierVat), expected = doc)
            }
        }
    }

    /** [cents] is null when nothing was registered; [message] always says why. */
    internal data class Outcome(val cents: Long?, val message: String, val squared: Boolean = false)

    /** Right after a scan, or when asked from the document: registers only what is certain. */
    internal fun registerAutomatically(context: Context, documentId: String, invoicePaid: Boolean): Outcome {
        since(context)
        fun waiting(reason: String) = Outcome(null, "Archiviato. Da completare in Spese: $reason")
        var all = DocumentStore(context).use { it.list() }
        var doc = all.single { it.ge360Id == documentId }
        if (doc.status == ScannerDocument.STATUS_NO_EXPENSE) {
            // Asking to register it again overrides the old "no cost" answer.
            DocumentStore(context).use { it.markWithoutExpense(documentId, false) }
            all = DocumentStore(context).use { it.list() }
            doc = all.single { it.ge360Id == documentId }
        }
        val total = InvoiceIntelligence.stored(doc.totalAmount)?.takeIf { it > 0 }
        val cents: Long
        if (DocumentExpensePolicy.purchase(doc)) {
            val ledger = DocumentExpensePolicy.Ledger(FinanceStore(context).use { it.all() })
            if (DocumentExpensePolicy.coveredBy(doc, all, ledger) != null)
                return Outcome(null, "Archiviato. È già compreso in una fattura: nessuna nuova spesa")
            val item = DocumentExpensePolicy.evaluate(doc, all, ledger)
                ?: return Outcome(null, "Archiviato. Nessuna nuova spesa da registrare")
            if (item.need == DocumentNeed.RECONCILE) {
                val selected = InvoiceSquare.proposed(doc, all)
                val statement = InvoiceSquare.statement(doc, selected, ledger)
                // Confirmed alone only when numbers and amounts both match, without touching anything.
                if (statement.balanced && statement.complete) {
                    square(context, doc, selected, emptyMap(), paid = false)
                    return Outcome(null, "Archiviata. Quadra con ${selected.size} DDT: nessuna spesa aggiunta", squared = true)
                }
                return waiting("fattura da quadrare con i DDT")
            }
            if (item.need == DocumentNeed.TO_PAY && !invoicePaid) return waiting("fattura da pagare")
            if (item.need != DocumentNeed.READY && item.need != DocumentNeed.TO_PAY) return waiting(item.need.label.lowercase())
            if (doc.type == "FATTURA") {
                val proposal = InvoiceIntelligence.extract(doc.ocrText)
                // Withholdings or an uncertain reading: what was really paid is known only by the operator.
                if (proposal.blocked || (proposal.payable != null && proposal.payable != total)) return waiting("controlla l'importo pagato")
            }
            cents = item.proposedCents ?: return waiting("manca l'importo")
        } else cents = total ?: return Outcome(null, "Documento salvato senza importo: nessuna spesa")
        val day = runCatching { LocalDate.parse(doc.documentDate) }.getOrNull()?.takeIf { !it.isAfter(LocalDate.now()) } ?: LocalDate.now()
        register(context, doc, cents, day, DocumentExpensePolicy.category(doc), null)
        return Outcome(cents, "Archiviato e registrato nelle Spese aziendali")
    }

    /** Writes one company expense for [expected] and links it. [vatRate] is set when [cents] was typed without VAT. */
    internal fun register(context: Context, expected: ScannerDocument, cents: Long, date: LocalDate, category: String,
                          duplicateReason: String?, vatRate: Int? = null) {
        require(cents > 0) { "Importo non valido" }
        require(!date.isAfter(LocalDate.now())) { "La data del pagamento è nel futuro" }
        DocumentStore(context).use { documents -> FinanceStore(context).use { finance ->
            var doc = documents.getByGe360Id(expected.ge360Id) ?: error("Documento non disponibile")
            require(doc.updatedAt == expected.updatedAt) { "Documento cambiato: riapri l'elenco" }
            val known = InvoiceIntelligence.stored(doc.totalAmount)?.takeIf { it > 0 }
            // An invoice may be paid in parts, so its total stays; for the others the cost is the total.
            if (known == null || (doc.type != "FATTURA" && known != cents) || vatRate != null) doc = updateTotal(documents, doc, cents, vatRate)
            val stableId = ReceiptExpenseIdentity.forDocument(doc.ge360Id)
            val existing = finance.getByGe360Id(stableId)
            val invoice = doc.type == "FATTURA"
            val record = FinanceRecord(
                // The first expense has a fixed identifier, so an interrupted write is not repeated.
                ge360Id = if (invoice && existing != null && doc.expenseGe360Id.isNotBlank()) UUID.randomUUID().toString() else stableId,
                type = FinanceType.EXPENSE, scope = FinanceScope.BUSINESS, amount = EconomicEngine.euroDouble(cents),
                category = category.ifBlank { "Altro" }, date = date.toString(),
                note = listOf(doc.supplier, doc.type, doc.documentNumber).filter { it.isNotBlank() }.joinToString(" · "),
                jobsiteId = doc.jobsiteId, jobsiteCode = doc.jobsiteCode, jobsiteTitle = doc.jobsiteTitle
            )
            val interrupted = existing != null && existing.ge360Id == record.ge360Id
            if (interrupted) require(existing?.amount == record.amount) { "Spesa già presente con un altro importo: controllala in Spese" }
            else if (invoice) {
                val ref = requireNotNull(DocumentExpensePolicy.identity(doc)) { "Completa prima fornitore, numero e data della fattura" }
                val total = requireNotNull(InvoiceIntelligence.stored(doc.totalAmount)) { "Totale fattura non valido" }
                finance.payInvoice(record, ref, total, duplicateReason)
            } else finance.save(record, duplicateReason)
            if (doc.expenseGe360Id.isBlank() || finance.getByGe360Id(doc.expenseGe360Id) == null)
                documents.markExpenseCreated(doc.id, record.ge360Id)
            finance.getByGe360Id(record.ge360Id)?.let { FireflyFinanceSync.syncAsync(context, it) }
        } }
    }

    private fun updateTotal(documents: DocumentStore, doc: ScannerDocument, cents: Long, vatRate: Int?): ScannerDocument {
        val net = vatRate?.let { rate -> BigDecimal.valueOf(cents).multiply(BigDecimal(100)).divide(BigDecimal(100 + rate), 0, RoundingMode.HALF_UP).longValueExact() }
        documents.save(doc.copy(totalAmount = EconomicEngine.euroDouble(cents), taxableAmount = net?.let { EconomicEngine.euroDouble(it) },
            vatAmount = net?.let { EconomicEngine.euroDouble(cents - it) }), expected = doc)
        return documents.getByGe360Id(doc.ge360Id) ?: error("Documento non disponibile")
    }

    /** Corrects the expense of one delivery, or creates it if the DDT had no amount yet. */
    internal fun setDeliveryCost(context: Context, deliveryId: String, cents: Long, reason: String) {
        require(cents > 0) { "Importo non valido" }
        val doc = DocumentStore(context).use { it.getByGe360Id(deliveryId) } ?: error("DDT non disponibile")
        val row = FinanceStore(context).use { it.getByGe360Id(doc.expenseGe360Id) }
        if (row == null) {
            val day = runCatching { LocalDate.parse(doc.documentDate) }.getOrNull()?.takeIf { !it.isAfter(LocalDate.now()) } ?: LocalDate.now()
            register(context, doc, cents, day, DocumentExpensePolicy.category(doc), reason)
            return
        }
        if (EconomicEngine.cents(row.amount) != cents) {
            FinanceStore(context).use { it.save(row.copy(amount = EconomicEngine.euroDouble(cents)), reason) }
            FireflyFinanceSync.syncAsync(context, row)
        }
        if (InvoiceIntelligence.stored(doc.totalAmount) != cents) DocumentStore(context).use { updateTotal(it, doc, cents, null) }
    }

    /** Only after the operator looked for the missing DDT: one expense completes the invoice. */
    internal fun registerDifference(context: Context, invoice: ScannerDocument, cents: Long, missing: List<String>) {
        require(cents > 0) { "Nessuna differenza da registrare" }
        val day = runCatching { LocalDate.parse(invoice.documentDate) }.getOrNull()?.takeIf { !it.isAfter(LocalDate.now()) } ?: LocalDate.now()
        val record = FinanceRecord(ge360Id = ReceiptExpenseIdentity.forInvoiceDifference(invoice.ge360Id), type = FinanceType.EXPENSE,
            scope = FinanceScope.BUSINESS, amount = EconomicEngine.euroDouble(cents), date = day.toString(),
            category = if (invoice.category.isBlank() || invoice.category == "Altro") "Materiali" else invoice.category,
            note = listOf(invoice.supplier, "differenza fattura " + invoice.documentNumber,
                if (missing.isEmpty()) "" else "DDT mancanti " + missing.joinToString(", ")).filter { it.isNotBlank() }.joinToString(" · "))
        FinanceStore(context).use { finance ->
            require(finance.getByGe360Id(record.ge360Id) == null) { "Differenza già registrata: correggila in Spese" }
            finance.save(record, "Differenza confermata nella quadratura")
        }
        FireflyFinanceSync.syncAsync(context, record)
    }

    /**
     * Confirms that [selected] are exactly what the invoice bills. No expense is added: [amounts]
     * corrects the DDT, and an expense the invoice had by mistake is removed. Safe to repeat.
     * [acceptDeliveries]: the invoice is wrong, the DDT stay as they are and the choice is kept with the links.
     */
    internal fun square(context: Context, invoice: ScannerDocument, selected: List<ScannerDocument>, amounts: Map<String, Long>, paid: Boolean,
                        acceptDeliveries: Boolean = false) {
        require(selected.isNotEmpty()) { "Scegli almeno un DDT" }
        val ids = selected.map { it.ge360Id }.toSet()
        val reason = "Adeguato alla fattura " + invoice.documentNumber
        amounts.filterKeys { it in ids }.forEach { (id, cents) -> setDeliveryCost(context, id, cents, reason) }
        DocumentStore(context).use { documents -> FinanceStore(context).use { finance ->
            fun fresh() = documents.getByGe360Id(invoice.ge360Id) ?: error("Fattura non disponibile")
            val rows = documents.list().filter { it.ge360Id in ids }
            val expenses = finance.all()
            val statement = InvoiceSquare.statement(fresh(), rows, DocumentExpensePolicy.Ledger(expenses))
            require(statement.balanced || (acceptDeliveries && statement.withoutAmount.isEmpty() && statement.totalCents != null)) {
                "Non quadra ancora: controlla gli importi dei DDT"
            }
            val accepted = statement.totalCents?.takeIf { acceptDeliveries && !statement.balanced }
                ?.let { DocumentReconciliation.Accepted(statement.sumCents, it) }
            // Linked first: if the next step stops, the invoice is reported as counted twice, never lost.
            documents.confirmDdtLinks(fresh(), rows, accepted)
            val current = fresh()
            expenses.filter { row -> row.ge360Id == current.expenseGe360Id || InvoicePaymentLink.refs(row.note).any { it.documentId == current.ge360Id } }
                .forEach { row ->
                    InvoicePaymentLink.refs(row.note).singleOrNull()?.let { finance.unlinkInvoicePayment(row.ge360Id, it, row.updatedAt) }
                    finance.delete(row.id)
                    FireflyFinanceSync.deleteAsync(context, row.fireflyId)
                }
            if (current.expenseGe360Id.isNotBlank()) documents.markWithoutExpense(current.ge360Id, false)
            documents.markInvoicePaid(current.ge360Id, paid)
        } }
    }
}
