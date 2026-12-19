package it.edilmilan.ge360.scanner

import android.app.Activity
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.MoneyInput
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.PossibleDuplicateExpense
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale

/** Confirms the cost of one document. [done] runs only after it is in Spese. */
internal fun Activity.geDocumentExpenseDialog(item: DocumentExpensePolicy.Item, usualRate: Int? = null, done: () -> Unit) {
    fun money(cents: Long) = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))
    fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    val doc = item.document
    val invoice = doc.type == "FATTURA"
    if (item.need == DocumentNeed.IDENTITY) { toast("Completa prima fornitore, numero e data nel documento"); return }
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), dp(GeSpace.SM))
    }
    val amount = geMoneyInput(item.proposedCents)
    root.geLabeledField(if (item.proposedCents == null) "Totale in euro" else if (invoice) "Pagato in euro (anche solo un acconto)" else "Importo in euro", amount)
    var date = runCatching { LocalDate.parse(doc.documentDate) }.getOrNull()?.takeIf { !invoice && !it.isAfter(LocalDate.now()) } ?: LocalDate.now()
    root.addView(geDateButton(if (invoice) "Pagata il " else "Data: ", date) { date = it })
    val proposed = DocumentExpensePolicy.category(doc)
    val categories = (listOf(proposed) + FinanceStore.BUSINESS_EXPENSE_CATEGORIES).distinct()
    val category = Spinner(this).apply {
        adapter = ArrayAdapter(this@geDocumentExpenseDialog, android.R.layout.simple_spinner_dropdown_item, categories)
    }
    root.addView(geFieldLabel("Categoria"))
    root.addView(category, LinearLayout.LayoutParams(-1, dp(52)))
    // Prices on a DDT are usually without VAT, the cost is with it.
    val rates = InvoiceSquare.rateChoices
    var vatRate: Int? = if (invoice || item.proposedCents != null) null else usualRate
    val preview = geSignatureText("", GeType.BODY, true)
    fun gross(): Long? = MoneyInput.cents(amount.text.toString())?.takeIf { it > 0 }
        ?.let { net -> vatRate?.let { Math.addExact(net, InvoiceSquare.vat(net, it)) } ?: net }
    fun refresh() { preview.text = gross()?.let { "Spesa: " + money(it) } ?: "Scrivi l'importo, per esempio 120,50" }
    if (!invoice) {
        root.addView(geFilterRow(rates.map { it.first }, rates.first { it.second == vatRate }.first) { choice ->
            vatRate = rates.first { it.first == choice }.second
            refresh()
        })
    }
    root.addView(preview)
    amount.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    })
    refresh()
    val dialog = MaterialAlertDialogBuilder(this).setTitle(if (invoice) "Registra pagamento" else "Registra in Spese")
        .setMessage(listOf(doc.supplier, doc.type + " n. " + doc.documentNumber.ifBlank { "—" }, doc.documentDate, doc.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · "))
        .setView(ScrollView(this).apply { addView(root) })
        .setNegativeButton("Annulla", null).setPositiveButton("Registra", null).create()
    dialog.setCanceledOnTouchOutside(false)
    dialog.setOnShowListener {
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun attempt(reason: String?) {
            val cents = gross()
            if (cents == null) { amount.error = "Importo non valido"; return }
            val limit = item.proposedCents
            if (invoice && limit != null && cents > limit) { amount.error = "Restano da pagare " + money(limit); return }
            if (!save.isEnabled) return
            save.isEnabled = false
            val app = applicationContext
            val chosen = category.selectedItem.toString()
            val rate = vatRate
            val day = date
            geLoad({ DocumentExpenses.register(app, doc, cents, day, chosen, reason, rate) }) { result ->
                save.isEnabled = true
                val error = result.exceptionOrNull()
                when (error) {
                    null -> { dialog.dismiss(); toast("Registrato in Spese aziendali · " + money(cents)); done() }
                    is PossibleDuplicateExpense -> MaterialAlertDialogBuilder(this).setTitle("Già in Spese?")
                        .setMessage("C'è già una spesa con stessa data, importo, categoria e cantiere. Forse l'hai già segnata a mano.")
                        .setNegativeButton("Controllo prima", null)
                        .setPositiveButton("È un'altra spesa") { _, _ -> attempt("Documento distinto confermato dall'operatore") }.show()
                    else -> toast(error?.message ?: "Non registrato")
                }
            }
        }
        save.setOnClickListener { attempt(null) }
    }
    dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dialog.show()
    amount.requestFocus()
    amount.setSelection(amount.text.length)
}
