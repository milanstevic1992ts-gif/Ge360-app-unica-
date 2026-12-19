package it.edilmilan.ge360.scanner

import android.content.Context
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import it.edilmilan.ge360.spese.FireflyFinanceSync
import it.edilmilan.ge360.spese.InvoicePaymentLink
import java.time.LocalDate
import java.util.UUID

/** What a purchase document still needs before its cost is in Spese. */
internal enum class DocumentNeed(val label: String) {
    READY("Pronto da registrare"),
    AMOUNT("Manca l'importo"),
    TO_PAY("Fattura da pagare"),
    BALANCE("Resta un saldo da pagare"),
    IDENTITY("Completa fornitore, numero e data"),
    DUPLICATE("Sembra lo stesso documento già archiviato"),
    DELIVERY_OVERLAP("Contiene DDT già registrati in Spese")
}

/**
 * Which documents are a company cost and which would be counted twice.
 *
 * A DDT and its invoice are the same purchase: once the invoice covers it, the DDT is not a cost.
 */
internal object DocumentExpensePolicy {
    private const val DELIVERY_WINDOW_DAYS = 60L

    data class Item(val document: ScannerDocument, val need: DocumentNeed, val proposedCents: Long?,
                    val deliveries: List<ScannerDocument>)

    /** Expenses by identifier, and cents already paid for each invoice. */
    class Ledger(expenses: List<FinanceRecord>) {
        private val ids = expenses.map { it.ge360Id }.toSet()
        private val paid = expenses.flatMap { row -> InvoicePaymentLink.refs(row.note).map { it.documentId to EconomicEngine.cents(row.amount) } }
            .groupBy({ it.first }, { it.second }).mapValues { EconomicEngine.sum(it.value) }
        fun has(id: String) = id.isNotBlank() && id in ids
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

    /** The invoice that already contains this delivery: confirmed by hand or quoted in its text. */
    fun coveredBy(ddt: ScannerDocument, all: List<ScannerDocument>): ScannerDocument? {
        if (ddt.type != "DDT") return null
        val number = DocumentReconciliation.number(ddt.documentNumber)
        return all.firstOrNull { it.type == "FATTURA" && contains(it, ddt, number) }
    }

    private fun contains(invoice: ScannerDocument, ddt: ScannerDocument, number: String): Boolean = linked(invoice, ddt) ||
        (number.isNotBlank() && DocumentReconciliation.sameSupplier(invoice, ddt) && number in DocumentReconciliation.references(invoice.ocrText))

    private fun linked(invoice: ScannerDocument, ddt: ScannerDocument): Boolean =
        runCatching { DocumentReconciliation.decode(invoice.ddtReconciliation) }.getOrNull()?.deliveries?.any { it.id == ddt.ge360Id } == true

    /** Deliveries already in Spese that this invoice probably bills again. */
    fun overlapping(invoice: ScannerDocument, all: List<ScannerDocument>, ledger: Ledger): List<ScannerDocument> {
        if (invoice.type != "FATTURA") return emptyList()
        val day = runCatching { LocalDate.parse(invoice.documentDate) }.getOrNull()
        return all.filter { ddt ->
            ddt.type == "DDT" && ledger.has(ddt.expenseGe360Id) && (contains(invoice, ddt, DocumentReconciliation.number(ddt.documentNumber)) ||
                (DocumentReconciliation.sameSupplier(invoice, ddt) && coveredBy(ddt, all).let { it == null || it.ge360Id == invoice.ge360Id } &&
                    day != null && runCatching { LocalDate.parse(ddt.documentDate) }.getOrNull()
                        ?.let { !it.isAfter(day) && !it.isBefore(day.minusDays(DELIVERY_WINDOW_DAYS)) } == true))
        }
    }

    /** Null when nothing has to be done: already registered, not a purchase, or marked without cost. */
    fun evaluate(doc: ScannerDocument, all: List<ScannerDocument>, ledger: Ledger): Item? {
        if (!purchase(doc) || doc.status == ScannerDocument.STATUS_NO_EXPENSE) return null
        val total = InvoiceIntelligence.stored(doc.totalAmount)?.takeIf { it > 0 }
        val paid = ledger.paidCents(doc.ge360Id)
        if (doc.type != "FATTURA") {
            if (ledger.has(doc.expenseGe360Id) || coveredBy(doc, all) != null) return null
        } else if ((paid == 0L && ledger.has(doc.expenseGe360Id)) || (total != null && paid >= total)) return null
        if (doc.ocrText.isNotBlank() && DocumentClassificationEngine.classify(doc.ocrText).creditNote) return null
        val deliveries = if (paid == 0L) overlapping(doc, all, ledger) else emptyList()
        val need = when {
            total == null -> DocumentNeed.AMOUNT
            DocumentReconciliation.duplicates(all, doc) -> DocumentNeed.DUPLICATE
            doc.type != "FATTURA" -> DocumentNeed.READY
            identity(doc) == null -> DocumentNeed.IDENTITY
            deliveries.isNotEmpty() -> DocumentNeed.DELIVERY_OVERLAP
            paid > 0 -> DocumentNeed.BALANCE
            else -> DocumentNeed.TO_PAY
        }
        return Item(doc, need, total?.let { it - paid }, deliveries)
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

    fun pendingCount(context: Context): Int = pending(context, includeOld = false).size

    /** [cents] is null when nothing was registered; [message] always says why. */
    internal data class Outcome(val cents: Long?, val message: String)

    /** Right after a scan, or when asked from the document: registers only what is certain. */
    internal fun registerAutomatically(context: Context, documentId: String): Outcome {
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
            if (DocumentExpensePolicy.coveredBy(doc, all) != null)
                return Outcome(null, "Archiviato. È già compreso in una fattura: nessuna nuova spesa")
            val item = DocumentExpensePolicy.evaluate(doc, all, DocumentExpensePolicy.Ledger(FinanceStore(context).use { it.all() }))
                ?: return Outcome(null, "Archiviato. Nessuna nuova spesa da registrare")
            if (item.need != DocumentNeed.READY && item.need != DocumentNeed.TO_PAY) return waiting(item.need.label.lowercase())
            if (doc.type == "FATTURA") {
                val proposal = InvoiceIntelligence.extract(doc.ocrText)
                // Withholdings or an uncertain reading: what was really paid is known only by the operator.
                if (proposal.blocked || (proposal.payable != null && proposal.payable != total)) return waiting("controlla l'importo pagato")
            }
            cents = item.proposedCents ?: return waiting("manca l'importo")
        } else cents = total ?: return Outcome(null, "Documento salvato senza importo: nessuna spesa")
        val day = runCatching { LocalDate.parse(doc.documentDate) }.getOrNull()?.takeIf { !it.isAfter(LocalDate.now()) } ?: LocalDate.now()
        register(context, doc, cents, day, DocumentExpensePolicy.category(doc), emptyList(), null)
        return Outcome(cents, "Archiviato e registrato nelle Spese aziendali")
    }

    /**
     * Writes one company expense for [expected] and links it.
     * [replaced] are deliveries billed by this invoice: their own expenses are removed afterwards.
     */
    internal fun register(context: Context, expected: ScannerDocument, cents: Long, date: LocalDate, category: String,
                          replaced: List<ScannerDocument>, duplicateReason: String?) {
        require(cents > 0) { "Importo non valido" }
        require(!date.isAfter(LocalDate.now())) { "La data del pagamento è nel futuro" }
        DocumentStore(context).use { documents -> FinanceStore(context).use { finance ->
            var doc = documents.getByGe360Id(expected.ge360Id) ?: error("Documento non disponibile")
            require(doc.updatedAt == expected.updatedAt) { "Documento cambiato: riapri l'elenco" }
            if (InvoiceIntelligence.stored(doc.totalAmount)?.takeIf { it > 0 } == null) {
                // The amount typed for a document without one is its total.
                documents.save(doc.copy(totalAmount = EconomicEngine.euroDouble(cents)), expected = doc)
                doc = documents.getByGe360Id(doc.ge360Id) ?: error("Documento non disponibile")
            }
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
            replaced.forEach { delivery ->
                finance.getByGe360Id(delivery.expenseGe360Id)?.let { row ->
                    finance.delete(row.id)
                    FireflyFinanceSync.deleteAsync(context, row.fireflyId)
                }
                documents.markWithoutExpense(delivery.ge360Id, true)
            }
            finance.getByGe360Id(record.ge360Id)?.let { FireflyFinanceSync.syncAsync(context, it) }
        } }
    }
}
