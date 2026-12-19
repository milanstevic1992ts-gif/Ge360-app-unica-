package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Purchase documents whose cost is not in Spese yet, each with the one thing that is missing. */
class DocumentExpensesActivity : BaseGeActivity() {
    private val loader = GeReadLoader<Pair<List<DocumentExpensePolicy.Item>, List<ScannerDocument>>>()
    private var archive: List<ScannerDocument> = emptyList()
    private lateinit var body: LinearLayout
    private var includeOld = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        includeOld = savedInstanceState?.getBoolean("old") ?: false
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(this, "Documenti e spese", "DDT, fatture, FIR e scontrini da completare", onBack = { finish() }))
        root.addView(geSecondaryButton("DDT del mese per fornitore") { startActivity(Intent(this, DeliveryMonthActivity::class.java)) })
        root.addView(CheckBox(this).apply {
            text = "Mostra anche i documenti vecchi"
            isChecked = includeOld
            setOnCheckedChangeListener { _, checked -> includeOld = checked; reload() }
        })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putBoolean("old", includeOld); super.onSaveInstanceState(outState) }

    private fun reload() {
        val app = applicationContext
        val old = includeOld
        loader.submit(work = { DocumentExpenses.pending(app, old) to DocumentStore(app).use { it.list() } }) { result ->
            if (geIsAlive()) result.onSuccess { (items, documents) -> archive = documents; render(items) }.onFailure {
                body.removeAllViews()
                body.addView(geEmptyState("Documenti non leggibili", "Nessun dato è stato modificato.", "Riprova") { reload() })
            }
        }
    }

    private fun render(items: List<DocumentExpensePolicy.Item>) {
        body.removeAllViews()
        if (items.isEmpty()) {
            body.addView(geEmptyState("Tutto registrato", "Ogni documento d'acquisto ha la sua spesa."))
            return
        }
        if (includeOld) body.addView(geSignatureText(
            "Attenzione: i documenti vecchi potresti averli già segnati a mano in Spese. Controlla prima di registrarli.", GeType.BODY_SM, true))
        val missing = items.filter { it.need == DocumentNeed.AMOUNT && it.document.type != "FATTURA" }
        if (missing.size > 1) body.addView(gePrimaryButton("Scrivi gli importi uno dopo l'altro (${missing.size})") { complete(missing) }, spaced())
        val today = LocalDate.now()
        DocumentGroup.values().forEach { group ->
            val due = if (group == DocumentGroup.PAY) items.associate { it.document.ge360Id to InvoiceSquare.dueDate(it.document) } else emptyMap()
            val rows = items.filter { it.need.group == group }.sortedWith(compareBy<DocumentExpensePolicy.Item>(
                { due[it.document.ge360Id] ?: LocalDate.MAX }, { it.document.documentDate }))
            if (rows.isEmpty()) return@forEach
            val total = if (group == DocumentGroup.PAY) " · " + money(EconomicEngine.sum(rows.map { it.proposedCents ?: 0L })) else ""
            body.addView(geSectionLabel("${group.title} · ${rows.size}$total"))
            rows.take(MAX_CARDS).forEach { card(it, due[it.document.ge360Id], today) }
            if (rows.size > MAX_CARDS) body.addView(geSignatureText("Mostrati i primi $MAX_CARDS di ${rows.size}.", GeType.BODY_SM))
        }
    }

    private fun card(item: DocumentExpensePolicy.Item, due: LocalDate?, today: LocalDate) {
        val doc = item.document
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText(doc.supplier.ifBlank { "Fornitore da indicare" }, GeType.H3, true))
            box.addView(geSignatureText(listOf(title(doc), doc.documentNumber.takeIf { it.isNotBlank() }?.let { "n. $it" }, date(doc.documentDate), doc.jobsiteTitle)
                .filterNotNull().filter { it.isNotBlank() }.joinToString(" · "), GeType.BODY_SM))
            val amount = item.proposedCents?.let { money(it) }
            // The section title already says what is missing: repeat the reason only where it varies.
            val reason = item.need.label.takeIf { item.need.group != DocumentGroup.AMOUNT && item.need != DocumentNeed.TO_PAY }
            listOfNotNull(amount, reason).joinToString(" · ").takeIf { it.isNotBlank() }?.let { box.addView(geSignatureText(it, GeType.BODY, true)) }
            if (due != null) box.addView(geSignatureText((if (due.isBefore(today)) "Scaduta il " else "Scade il ") + date(due.toString()), GeType.BODY_SM, true)
                .apply { if (due.isBefore(today)) setTextColor(Ge360Brand.Danger) })
            val actions = mutableListOf(mainAction(item))
            // An invoice already checked has its cost in the DDT: "no cost" would only hide a payment.
            if (item.need != DocumentNeed.SETTLE && item.need.group != DocumentGroup.SQUARE) actions += geSecondaryButton("Nessun costo") { withoutCost(doc) }
            actions += geSecondaryButton("Apri") { openDocument(doc) }
            box.addView(geCompactRow(*actions.toTypedArray()))
        }, spaced())
    }

    private fun mainAction(item: DocumentExpensePolicy.Item): MaterialButton {
        val doc = item.document
        return when (item.need) {
            DocumentNeed.IDENTITY -> gePrimaryButton("Completa") { openDocument(doc) }
            DocumentNeed.RECONCILE, DocumentNeed.MISMATCH, DocumentNeed.DOUBLE -> gePrimaryButton("Quadra") {
                startActivity(Intent(this, InvoiceSquareActivity::class.java).putExtra(InvoiceSquareActivity.EXTRA_INVOICE_ID, doc.ge360Id))
            }
            DocumentNeed.SETTLE -> gePrimaryButton("Pagata") { markPaid(doc) }
            else -> when {
                doc.type != "FATTURA" -> gePrimaryButton(if (item.need == DocumentNeed.AMOUNT) "Scrivi importo" else "Registra") { register(item) { reload() } }
                item.proposedCents == null -> gePrimaryButton("Completa") { openInvoice(doc) }
                else -> gePrimaryButton("Pagata") { register(item) { reload() } }
            }
        }
    }

    private fun register(item: DocumentExpensePolicy.Item, done: () -> Unit) =
        geDocumentExpenseDialog(item, InvoiceSquare.usualRate(item.document, archive), done)

    /** One amount after the other: cancelling a form ends the series, what was written stays. */
    private fun complete(items: List<DocumentExpensePolicy.Item>) {
        val next = items.firstOrNull()
        if (next == null) { reload(); return }
        register(next) { reload(); complete(items.drop(1)) }
    }

    /** The cost is already in the expenses of its DDT: only the state of the invoice changes. */
    private fun markPaid(doc: ScannerDocument) {
        val app = applicationContext
        geLoad({ DocumentStore(app).use { it.markInvoicePaid(doc.ge360Id, true) } }) { result ->
            Toast.makeText(this, if (result.isSuccess) "Segnata come pagata: nessuna spesa aggiunta" else "Non salvato", Toast.LENGTH_LONG).show()
            reload()
        }
    }

    private fun openInvoice(doc: ScannerDocument) {
        startActivity(Intent(this, InvoiceReviewActivity::class.java).putExtra(InvoiceReviewActivity.EXTRA_DOCUMENT_ID, doc.ge360Id))
    }

    private fun withoutCost(doc: ScannerDocument) {
        MaterialAlertDialogBuilder(this).setTitle("Nessun costo da registrare?")
            .setMessage("Per esempio un DDT già compreso in una fattura, o un FIR pagato con un'altra fattura. Il documento resta in archivio.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Conferma") { _, _ ->
                val app = applicationContext
                geLoad({ DocumentStore(app).use { it.markWithoutExpense(doc.ge360Id, true) } }) { result ->
                    result.onFailure { Toast.makeText(this, it.message ?: "Non salvato", Toast.LENGTH_LONG).show() }
                    reload()
                }
            }.show()
    }

    private fun openDocument(doc: ScannerDocument) {
        startActivity(Intent(this, ScannerActivity::class.java).putExtra(ScannerActivity.EXTRA_OPEN_DOCUMENT_ID, doc.ge360Id))
    }

    private fun title(doc: ScannerDocument): String = when {
        ToolWarrantyArchive.isWarrantyReceipt(doc) -> "Scontrino attrezzo"
        doc.type == "FATTURA" -> "Fattura"
        doc.type == "SCONTRINO" -> "Scontrino"
        doc.type == "RICEVUTA" -> "Ricevuta"
        else -> doc.type
    }

    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) }
    private fun date(value: String): String =
        runCatching { LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }.getOrDefault(value)

    private fun money(cents: Long): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))

    private companion object { const val MAX_CARDS = 60 }
}
