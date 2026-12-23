package it.edilmilan.ge360.scanner

import android.content.Context
import it.edilmilan.ge360.spese.FinanceStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Fattura o DDT" chosen on the server panel, brought back to the phone.
 *
 * The DDT choice changes no expense, so it is applied by itself. The invoice choice corrects amounts in
 * Spese: it is only prepared, and the operator confirms it in the usual screen. A choice is about two
 * amounts and a set of DDT: if anything is different here, it is ignored.
 */
object PanelDecisions {
    enum class Choice { INVOICE, DDT, DISPUTE }
    internal data class Decision(val invoiceId: String, val choice: Choice, val invoiceCents: Long, val ddtCents: Long, val ddtIds: Set<String>)

    private const val PREFS = "ge360_panel_decisions"
    private const val KEY = "rows"

    internal fun parse(raw: String): List<Decision> = runCatching {
        val rows = JSONArray(raw)
        (0 until rows.length()).mapNotNull { i ->
            runCatching {
                val o = rows.getJSONObject(i)
                val ids = o.getJSONArray("ddtIds")
                Decision(o.getString("invoiceId"), Choice.valueOf(o.getString("choice").uppercase()), o.getLong("invoiceCents"),
                    o.getLong("ddtCents"), (0 until ids.length()).map { ids.getString(it) }.toSet())
            }.getOrNull()?.takeIf { it.invoiceId.isNotBlank() && it.ddtIds.isNotEmpty() }
        }.distinctBy { it.invoiceId }
    }.getOrDefault(emptyList())

    /** Same invoice, same DDT, same two amounts, and still open on this phone. */
    internal fun holds(decision: Decision, invoice: ScannerDocument, selected: List<ScannerDocument>, statement: InvoiceSquare.Statement): Boolean =
        invoice.ge360Id == decision.invoiceId && invoice.type == "FATTURA" && selected.map { it.ge360Id }.toSet() == decision.ddtIds &&
            statement.withoutAmount.isEmpty() && statement.totalCents == decision.invoiceCents && statement.sumCents == decision.ddtCents && !statement.settled

    internal fun saved(context: Context): List<Decision> =
        parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]").orEmpty())

    /** Replaces the whole list, so a choice withdrawn on the server disappears here too. Never on the main thread. */
    fun receive(context: Context, response: JSONObject): Int {
        val raw = response.getJSONArray("decisions").toString()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, raw).apply()
        val decisions = parse(raw).filter { it.choice == Choice.DDT }
        if (decisions.isEmpty()) return 0
        return decisions.count { runCatching { accept(context, it) }.getOrDefault(false) }
    }

    /** One choice that cannot be applied stays visible in the screen, and does not stop the others. */
    private fun accept(context: Context, decision: Decision): Boolean {
        val all = DocumentStore(context).use { it.list() }
        val invoice = all.singleOrNull { it.ge360Id == decision.invoiceId } ?: return false
        val ledger = DocumentExpensePolicy.Ledger(FinanceStore(context).use { it.all() })
        val selected = InvoiceSquare.proposed(invoice, all)
        if (!holds(decision, invoice, selected, InvoiceSquare.statement(invoice, selected, ledger))) return false
        // An invoice also recorded as a cost needs an expense removed: that is for the operator.
        if (DocumentExpensePolicy.evaluate(invoice, all, ledger)?.need == DocumentNeed.DOUBLE) return false
        DocumentExpenses.square(context, invoice, selected, emptyMap(), invoice.status == ScannerDocument.STATUS_INVOICE_PAID, acceptDeliveries = true)
        return true
    }

    internal fun label(choice: Choice): String = when (choice) {
        Choice.INVOICE -> "Nel pannello hai scelto: vale la fattura. Conferma per correggere i DDT."
        Choice.DDT -> "Nel pannello hai scelto: valgono i DDT. Conferma qui."
        Choice.DISPUTE -> "Nel pannello l'hai segnata da chiarire col fornitore."
    }
}
