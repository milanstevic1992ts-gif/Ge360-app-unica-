package it.edilmilan.ge360.scanner

import android.app.Activity
import android.widget.ArrayAdapter
import android.widget.CheckBox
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
internal fun Activity.geDocumentExpenseDialog(item: DocumentExpensePolicy.Item, done: () -> Unit) {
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
    var replace = item.deliveries.isNotEmpty()
    if (item.deliveries.isNotEmpty()) {
        root.addView(geSignatureText("Questi DDT dello stesso fornitore sono già in Spese:\n" + item.deliveries.joinToString("\n") {
            "n. " + it.documentNumber.ifBlank { "—" } + " · " + it.documentDate + " · " + (InvoiceIntelligence.stored(it.totalAmount)?.let(::money) ?: "")
        }, GeType.BODY_SM))
        root.addView(CheckBox(this).apply {
            text = "La fattura li comprende: togli i DDT dalle Spese"
            isChecked = true
            setOnCheckedChangeListener { _, checked -> replace = checked }
        })
    }
    val dialog = MaterialAlertDialogBuilder(this).setTitle(if (invoice) "Registra pagamento" else "Registra in Spese")
        .setMessage(listOf(doc.supplier, doc.type, doc.documentNumber, doc.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · "))
        .setView(ScrollView(this).apply { addView(root) })
        .setNegativeButton("Annulla", null).setPositiveButton("Registra", null).create()
    dialog.setCanceledOnTouchOutside(false)
    dialog.setOnShowListener {
        val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        fun attempt(reason: String?) {
            val cents = MoneyInput.cents(amount.text.toString())
            if (cents == null || cents <= 0) { amount.error = "Importo non valido"; return }
            val limit = item.proposedCents
            if (invoice && limit != null && cents > limit) { amount.error = "Restano da pagare " + money(limit); return }
            if (!save.isEnabled) return
            save.isEnabled = false
            val app = applicationContext
            val chosen = category.selectedItem.toString()
            val replaced = if (replace) item.deliveries else emptyList()
            val day = date
            geLoad({ DocumentExpenses.register(app, doc, cents, day, chosen, replaced, reason) }) { result ->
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
    dialog.show()
}
