package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import java.text.NumberFormat
import java.util.Locale

/** Purchase documents whose cost is not in Spese yet, each with the one thing that is missing. */
class DocumentExpensesActivity : BaseGeActivity() {
    private val loader = GeReadLoader<List<DocumentExpensePolicy.Item>>()
    private lateinit var body: LinearLayout
    private var includeOld = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        includeOld = savedInstanceState?.getBoolean("old") ?: false
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(this, "Documenti e spese", "DDT, fatture, FIR e scontrini da completare", onBack = { finish() }))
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
        loader.submit(work = { DocumentExpenses.pending(app, old) }) { result ->
            if (geIsAlive()) result.onSuccess { render(it) }.onFailure {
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
        items.take(MAX_CARDS).forEach { item ->
            val doc = item.document
            body.addView(geSectionCard { box ->
                box.addView(geSignatureText(listOf(title(doc), doc.supplier).filter { it.isNotBlank() }.joinToString(" · "), GeType.H3, true))
                box.addView(geSignatureText(listOf(doc.documentNumber.takeIf { it.isNotBlank() }?.let { "n. $it" }, doc.documentDate, doc.jobsiteTitle)
                    .filterNotNull().filter { it.isNotBlank() }.joinToString(" · "), GeType.BODY_SM))
                box.addView(geSignatureText(item.need.label + (item.proposedCents?.let { " · " + money(it) } ?: ""), GeType.BODY, true)
                    .apply { setTextColor(Ge360Brand.Danger) })
                box.addView(geCompactRow(
                    if (item.need == DocumentNeed.IDENTITY) gePrimaryButton("Completa") { openDocument(doc) }
                    else gePrimaryButton(if (doc.type == "FATTURA") "Pagata" else "Registra") { geDocumentExpenseDialog(item) { reload() } },
                    geSecondaryButton("Nessun costo") { withoutCost(doc) },
                    geSecondaryButton("Apri") { openDocument(doc) }))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        }
        if (items.size > MAX_CARDS) body.addView(geSignatureText("Mostrati i primi $MAX_CARDS di ${items.size}.", GeType.BODY_SM))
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

    private fun money(cents: Long): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))

    private companion object { const val MAX_CARDS = 60 }
}
