package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.MoneyInput
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceStore
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One invoice against its DDT: what matches, what is missing and how to make it square. */
class InvoiceSquareActivity : BaseGeActivity() {
    private data class Data(val invoice: ScannerDocument, val need: DocumentNeed?, val candidates: List<ScannerDocument>,
                            val proposed: Set<String>, val ledger: DocumentExpensePolicy.Ledger, val archive: List<ScannerDocument>,
                            val panel: PanelDecisions.Decision?)

    private val loader = GeReadLoader<Data>()
    private lateinit var body: LinearLayout
    private var invoiceId = ""
    private var data: Data? = null
    /** Null until the operator changes the proposed DDT. */
    private var chosen: MutableSet<String>? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        invoiceId = intent.getStringExtra(EXTRA_INVOICE_ID).orEmpty()
        chosen = savedInstanceState?.getStringArrayList("chosen")?.toMutableSet()
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(this, "Quadratura fattura", "La fattura controlla i DDT, non aggiunge spese", onBack = { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) {
        chosen?.let { outState.putStringArrayList("chosen", ArrayList(it)) }
        super.onSaveInstanceState(outState)
    }

    private fun reload() {
        val app = applicationContext
        val id = invoiceId
        loader.submit(work = {
            val all = DocumentStore(app).use { it.list() }
            val invoice = all.firstOrNull { it.ge360Id == id && it.type == "FATTURA" } ?: error("Fattura non disponibile")
            val ledger = DocumentExpensePolicy.Ledger(FinanceStore(app).use { it.all() })
            Data(invoice, DocumentExpensePolicy.evaluate(invoice, all, ledger)?.need, InvoiceSquare.candidates(invoice, all),
                InvoiceSquare.proposed(invoice, all).map { it.ge360Id }.toSet(), ledger, all,
                PanelDecisions.saved(app).firstOrNull { it.invoiceId == id })
        }) { result ->
            if (geIsAlive()) result.onSuccess { data = it; render() }.onFailure {
                body.removeAllViews()
                body.addView(geEmptyState("Fattura non leggibile", it.message ?: "Nessun dato è stato modificato.", "Riprova") { reload() })
            }
        }
    }

    private fun render() {
        val current = data ?: return
        val invoice = current.invoice
        val ids = chosen ?: current.proposed
        val selected = current.candidates.filter { it.ge360Id in ids }
        val statement = InvoiceSquare.statement(invoice, selected, current.ledger)
        body.removeAllViews()
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText(invoice.supplier.ifBlank { "Fornitore da indicare" }, GeType.TITLE, true))
            box.addView(text("Fattura n. ${invoice.documentNumber.ifBlank { "—" }} del ${date(invoice.documentDate)}"))
            val total = statement.totalCents
            box.addView(geSignatureText(if (total == null) "Totale da inserire" else "Totale fattura " + money(total), GeType.H2, true))
            box.addView(text("DDT scelti: ${selected.size} · " + money(statement.sumCents) +
                if (statement.extraCents > 0) " (con differenza già registrata " + money(statement.extraCents) + ")" else ""))
            verdict(box, statement)
        })
        if (statement.totalCents == null) {
            body.addView(gePrimaryButton("Inserisci il totale") {
                startActivity(Intent(this, InvoiceReviewActivity::class.java).putExtra(InvoiceReviewActivity.EXTRA_DOCUMENT_ID, invoice.ge360Id))
            }, spaced())
            return
        }
        actions(current, selected, statement)
        body.addView(geSectionLabel("DDT di questa fattura"))
        if (current.candidates.isEmpty()) body.addView(text(
            "Nessun DDT libero di questo fornitore. Controlla che i DDT abbiano lo stesso fornitore, un numero e una data non successiva alla fattura."))
        val others = InvoiceSquare.otherNames(invoice, current.archive)
        if (others.isNotEmpty() && InvoiceSquare.linkedIds(invoice).isEmpty() && !statement.balanced)
            body.addView(geSecondaryButton("Cerca DDT con un altro nome") { chooseOtherName(invoice, others) }, spaced())
        current.candidates.forEach { ddt -> deliveryCard(current, ddt, ddt.ge360Id in ids) }
        body.addView(geSecondaryButton("Confronta le quantità") {
            startActivity(Intent(this, DocumentReconciliationActivity::class.java).putExtra(DocumentReconciliationActivity.EXTRA_DOCUMENT_ID, invoice.ge360Id))
        }, spaced())
    }

    /** First the conclusion, then the most likely reason. */
    private fun verdict(box: LinearLayout, statement: InvoiceSquare.Statement) {
        val gap = statement.gapCents ?: return
        if (statement.balanced) {
            box.addView(geSignatureText("Quadra", GeType.H2, true).apply { setTextColor(Ge360Brand.Success) })
            if (gap != 0L) box.addView(text("Differenza di " + money(Math.abs(gap)) +
                if (Math.abs(gap) <= statement.toleranceCents) ": solo arrotondamenti." else ": piccola, si può ignorare."))
        } else if (statement.ddtAccepted) {
            box.addView(geSignatureText("Valgono i DDT", GeType.H2, true).apply { setTextColor(Ge360Brand.Success) })
            box.addView(text("Hai scelto i DDT: ${money(statement.sumCents)}. In fattura ci sono ${money(Math.abs(gap))} ${if (gap > 0) "in più" else "in meno"}."))
        } else if (statement.rows.isNotEmpty()) {
            box.addView(warning(if (gap >= 0) "Mancano " + money(gap) + " per arrivare alla fattura" else "I DDT superano la fattura di " + money(-gap)))
        }
        if (statement.missing.isNotEmpty()) box.addView(warning("DDT citati in fattura ma non trovati: " + statement.missing.joinToString(", ")))
        if (statement.withoutAmount.isNotEmpty()) box.addView(warning("DDT senza importo: " +
            statement.withoutAmount.joinToString(", ") { it.document.documentNumber }))
        statement.vatRate?.let { box.addView(text("La differenza è esattamente l'IVA al $it%: i DDT erano registrati senza IVA.")) }
        val quoting = statement.rows.any { it.quoted }
        val extra = statement.rows.filter { !it.quoted }
        if (quoting && extra.isNotEmpty()) box.addView(text("Non citati in fattura: " + extra.joinToString(", ") { it.document.documentNumber } +
            ". Forse vanno nella prossima."))
    }

    private fun actions(current: Data, selected: List<ScannerDocument>, statement: InvoiceSquare.Statement) {
        val invoice = current.invoice
        val confirmed = InvoiceSquare.linkedIds(invoice) == selected.map { it.ge360Id }.toSet() && selected.isNotEmpty()
        if (confirmed && statement.settled && current.need != DocumentNeed.DOUBLE) {
            val paid = invoice.status == ScannerDocument.STATUS_INVOICE_PAID
            body.addView(geSignatureText(if (paid) "Quadratura confermata · fattura pagata" else "Quadratura confermata · fattura da pagare", GeType.BODY, true), spaced())
            body.addView(geSecondaryButton(if (paid) "Segna come non pagata" else "Segna come pagata") {
                write("Aggiornata. Nessuna spesa aggiunta") { app -> DocumentStore(app).use { it.markInvoicePaid(invoice.ge360Id, !paid) } }
            }, spaced())
            return
        }
        if (statement.balanced) {
            body.addView(gePrimaryButton("Conferma: quadra") { confirm(current, selected, statement, emptyMap()) }, spaced())
            return
        }
        val amounts = InvoiceSquare.correction(statement)?.takeIf { it.isNotEmpty() }
        val total = statement.totalCents
        if (statement.vatRate == null && selected.isNotEmpty() && statement.withoutAmount.isEmpty() && total != null) {
            // Figma, «Fattura o DDT»: tre scelte alla pari, decide l'operatore.
            // Una scelta gia' fatta nel pannello del server mette in evidenza il suo tasto.
            val panel = current.panel?.takeIf { PanelDecisions.holds(it, invoice, selected, statement) }?.choice
            fun choice(label: String, chosenThere: Boolean, action: () -> Unit) =
                body.addView(if (chosenThere) gePrimaryButton(label) { action() } else geSecondaryButton(label) { action() }, spaced())
            body.addView(geSectionLabel("Quale importo vale?"))
            panel?.let { body.addView(text(PanelDecisions.label(it))) }
            if (amounts != null) choice("Vale la fattura · " + money(total), panel == PanelDecisions.Choice.INVOICE) { confirm(current, selected, statement, amounts) }
            choice("Valgono i DDT · " + money(statement.sumCents), panel == PanelDecisions.Choice.DDT) {
                confirm(current, selected, statement, emptyMap(), acceptDeliveries = true)
            }
            body.addView(geSecondaryButton("Da chiarire col fornitore") { toast("Resta tra le fatture da quadrare"); finish() }, spaced())
        } else if (amounts != null) {
            body.addView(gePrimaryButton(if (statement.vatRate != null) "Aggiungi l'IVA ai DDT" else "Adegua i DDT alla fattura") {
                confirm(current, selected, statement, amounts)
            }, spaced())
        }
        val gap = statement.gapCents ?: 0L
        if (gap > statement.toleranceCents && statement.missing.isNotEmpty() && statement.withoutAmount.isEmpty() && statement.extraCents == 0L)
            body.addView(geSecondaryButton("Registra la differenza dei DDT mancanti") {
                MaterialAlertDialogBuilder(this).setTitle("Registrare " + money(gap) + "?")
                    .setMessage("Prima cerca e scansiona i DDT mancanti: " + statement.missing.joinToString(", ") +
                        ".\n\nSolo se non li hai più, la differenza entra come una spesa unica, senza cantiere. Se poi li ritrovi non verranno contati di nuovo.")
                    .setNegativeButton("Li cerco", null)
                    .setPositiveButton("Non li ho più: registra") { _, _ ->
                        write("Differenza registrata in Spese") { app -> DocumentExpenses.registerDifference(app, invoice, gap, statement.missing) }
                    }.show()
            }, spaced())
        if (InvoiceSquare.linkedIds(invoice).isEmpty() && current.need == DocumentNeed.RECONCILE)
            body.addView(geSecondaryButton("Questa fattura non riguarda DDT") {
                if (DocumentExpensePolicy.identity(invoice) == null) { toast("Completa prima fornitore, numero e data"); return@geSecondaryButton }
                geDocumentExpenseDialog(DocumentExpensePolicy.Item(invoice, DocumentNeed.TO_PAY, statement.totalCents)) { finish() }
            }, spaced())
    }

    private fun deliveryCard(current: Data, ddt: ScannerDocument, included: Boolean) {
        val row = InvoiceSquare.statement(current.invoice, listOf(ddt), current.ledger).rows.single()
        body.addView(geSectionCard { box ->
            box.addView(CheckBox(this).apply {
                text = "n. ${ddt.documentNumber} · ${date(ddt.documentDate)}"
                textSize = GeType.H3
                isChecked = included
                setOnCheckedChangeListener { _, checked ->
                    val next = (chosen ?: current.proposed.toMutableSet()).toMutableSet()
                    if (checked) next += ddt.ge360Id else next -= ddt.ge360Id
                    chosen = next
                    render()
                }
            })
            box.addView(geSignatureText(row.cents?.let { "In Spese " + money(it) } ?: "Manca l'importo", GeType.BODY, true)
                .apply { if (row.cents == null) setTextColor(Ge360Brand.Danger) })
            box.addView(text(listOf(ddt.jobsiteTitle.ifBlank { "Senza cantiere" }, if (row.quoted) "citato in fattura" else "",
                row.billedNet?.let { "in fattura " + money(it) + " + IVA" } ?: "").filter { it.isNotBlank() }.joinToString(" · ")))
            box.addView(geCompactRow(
                geSecondaryButton(if (row.cents == null) "Scrivi importo" else "Correggi") { editAmount(current, ddt, row) },
                geSecondaryButton("Apri") {
                    startActivity(Intent(this, ScannerActivity::class.java).putExtra(ScannerActivity.EXTRA_OPEN_DOCUMENT_ID, ddt.ge360Id))
                }))
        }, spaced())
    }

    private fun chooseOtherName(invoice: ScannerDocument, others: Map<String, List<ScannerDocument>>) {
        val names = others.entries.sortedByDescending { it.value.size }
        geSearchChoice("Qual è lo stesso fornitore?", names.map { it.key + " · " + it.value.size + " DDT" }) { index ->
            val (name, deliveries) = names[index]
            MaterialAlertDialogBuilder(this).setTitle("Sono lo stesso fornitore?")
                .setMessage("$name e ${invoice.supplier}.\n\nI ${deliveries.size} DDT liberi di questo periodo prenderanno il nome della fattura. Importi e spese non cambiano.")
                .setNegativeButton("No", null)
                .setPositiveButton("Sì, unisci") { _, _ ->
                    chosen = null
                    write("DDT uniti a ${invoice.supplier}") { app -> DocumentExpenses.unifySupplier(app, invoice, deliveries) }
                }.show()
        }
    }

    private fun editAmount(current: Data, ddt: ScannerDocument, row: InvoiceSquare.Row) {
        if (row.cents == null) {
            geDocumentExpenseDialog(DocumentExpensePolicy.Item(ddt, DocumentNeed.AMOUNT, InvoiceIntelligence.stored(ddt.totalAmount)),
                InvoiceSquare.usualRate(ddt, current.archive)) { reload() }
            return
        }
        val input = geMoneyInput(row.cents)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), 0)
        }
        root.geLabeledField("Importo con IVA in euro", input)
        GeSheetBuilder(this).setTitle("DDT n. " + ddt.documentNumber).setView(root)
            .setMessage("Corregge la spesa già registrata, non ne crea un'altra.")
            .setNegativeButton("Annulla", null).setPositiveButton("Correggi") { _, _ ->
                val cents = MoneyInput.cents(input.text.toString())
                if (cents == null || cents <= 0) toast("Importo non valido")
                else write("DDT corretto") { app -> DocumentExpenses.setDeliveryCost(app, ddt.ge360Id, cents, "Corretto nella quadratura") }
            }.show()
    }

    private fun confirm(current: Data, selected: List<ScannerDocument>, statement: InvoiceSquare.Statement, amounts: Map<String, Long>,
                        acceptDeliveries: Boolean = false) {
        val changes = statement.rows.mapNotNull { row ->
            amounts[row.document.ge360Id]?.let { "n. ${row.document.documentNumber}: " + (row.cents?.let { old -> money(old) } ?: "senza importo") + " → " + money(it) }
        }
        val message = buildString {
            if (acceptDeliveries) append("Il costo resta quello dei DDT: ${money(statement.sumCents)}. La fattura dice ${money(statement.totalCents ?: 0L)}: " +
                "chiedi al fornitore di correggerla. Se cambia un importo te lo richiedo.")
            else append("Fattura ${money(statement.totalCents ?: 0L)} = ${selected.size} DDT. Non viene aggiunta nessuna spesa.")
            if (changes.isNotEmpty()) append("\n\nImporti corretti in Spese:\n" + changes.take(MAX_CHANGES).joinToString("\n") +
                if (changes.size > MAX_CHANGES) "\n… e altri ${changes.size - MAX_CHANGES}" else "")
            if (statement.missing.isNotEmpty()) append("\n\nAttenzione: in fattura ci sono DDT non trovati (${statement.missing.joinToString(", ")}). " +
                "Se mancano davvero, correggere gli altri darebbe costi sbagliati ai cantieri.")
            if (current.need == DocumentNeed.DOUBLE) append("\n\nLa spesa della sola fattura viene tolta, perché il costo è già nei DDT.")
        }
        var paid = false
        val box = LinearLayout(this).apply {
            setPadding(dp(GeSpace.XL), 0, dp(GeSpace.XL), 0)
            addView(CheckBox(this@InvoiceSquareActivity).apply {
                text = "La fattura è già pagata"
                setOnCheckedChangeListener { _, checked -> paid = checked }
            })
        }
        GeSheetBuilder(this).setTitle(if (acceptDeliveries) "Valgono i DDT?" else if (changes.isEmpty()) "Confermi la quadratura?" else "Adeguare i DDT?")
            .setMessage(message).setView(box).setNegativeButton("Annulla", null)
            .setPositiveButton("Conferma") { _, _ ->
                val settled = paid
                write(if (acceptDeliveries) "Scelti i DDT: nessuna spesa cambiata" else "Quadrata con ${selected.size} DDT: nessuna spesa aggiunta") { app ->
                    DocumentExpenses.square(app, current.invoice, selected, amounts, settled, acceptDeliveries)
                }
            }.show()
    }

    private fun write(done: String, action: (android.content.Context) -> Unit) {
        if (busy) return
        busy = true
        val app = applicationContext
        geLoad({ action(app) }) { result ->
            busy = false
            toast(if (result.isSuccess) done else result.exceptionOrNull()?.message ?: "Non salvato")
            reload()
        }
    }

    private fun text(value: String) = geSignatureText(value, GeType.BODY_SM)
    private fun warning(value: String) = geSignatureText(value, GeType.BODY, true).apply { setTextColor(Ge360Brand.Danger) }
    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) }
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
    private fun money(cents: Long): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))
    private fun date(value: String): String = runCatching { LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }.getOrDefault(value)

    companion object {
        const val EXTRA_INVOICE_ID = "ge360_square_invoice_uuid"
        private const val MAX_CHANGES = 12
    }
}
