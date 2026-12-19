package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceStore
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How much each supplier delivered in a month, before and after its invoice arrives. */
class DeliveryMonthActivity : BaseGeActivity() {
    private val loader = GeReadLoader<List<InvoiceSquare.SupplierMonth>>()
    private lateinit var body: LinearLayout
    private lateinit var label: com.google.android.material.button.MaterialButton
    private var month = YearMonth.now()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("month")?.let { saved -> runCatching { YearMonth.parse(saved) }.getOrNull()?.let { month = it } }
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(this, "DDT del mese", "Quanto aspettarsi in fattura da ogni fornitore", onBack = { finish() }))
        label = geSecondaryButton("") { month = YearMonth.now(); reload() }
        root.addView(geCompactRow(geSecondaryButton("‹") { month = month.minusMonths(1); reload() }, label,
            geSecondaryButton("›") { month = month.plusMonths(1); reload() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); reload() }
    override fun onStop() { loader.cancel(); super.onStop() }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("month", month.toString()); super.onSaveInstanceState(outState) }

    private fun reload() {
        label.text = month.atDay(1).format(DateTimeFormatter.ofPattern("MMM yyyy", Locale.ITALY))
        val app = applicationContext
        val selected = month
        loader.submit(work = {
            val all = DocumentStore(app).use { it.list() }
            InvoiceSquare.month(selected, all, DocumentExpensePolicy.Ledger(FinanceStore(app).use { it.all() }), LocalDate.now())
        }) { result ->
            if (geIsAlive()) result.onSuccess { render(it) }.onFailure {
                body.removeAllViews()
                body.addView(geEmptyState("DDT non leggibili", "Nessun dato è stato modificato.", "Riprova") { reload() })
            }
        }
    }

    private fun render(rows: List<InvoiceSquare.SupplierMonth>) {
        body.removeAllViews()
        if (rows.isEmpty()) { body.addView(geEmptyState("Nessun DDT", "In questo mese non ci sono DDT archiviati.")); return }
        body.addView(geSignatureText("Totale DDT: " + money(rows.sumOf { it.sumCents }), GeType.H2, true))
        rows.forEach { row ->
            body.addView(geSectionCard { box ->
                box.addView(geSignatureText(row.supplier, GeType.H3, true))
                box.addView(geSignatureText("${row.deliveries.size} DDT · " + money(row.sumCents), GeType.BODY, true))
                if (row.withoutAmount > 0) box.addView(geSignatureText("Senza importo: ${row.withoutAmount}", GeType.BODY_SM, true)
                    .apply { setTextColor(Ge360Brand.Danger) })
                box.addView(geSignatureText(row.state.label, GeType.BODY_SM, true).apply {
                    setTextColor(when (row.state) {
                        InvoiceSquare.MonthState.SQUARED -> Ge360Brand.Success
                        InvoiceSquare.MonthState.WAITING -> Ge360Brand.Text
                        else -> Ge360Brand.Danger
                    })
                })
                val list = geSecondaryButton("Vedi i DDT") { showDeliveries(row) }
                val invoice = row.invoices.lastOrNull()
                box.addView(if (invoice == null) geCompactRow(list) else geCompactRow(
                    gePrimaryButton(if (row.state == InvoiceSquare.MonthState.SQUARED) "Vedi fattura" else "Quadra") {
                        startActivity(Intent(this, InvoiceSquareActivity::class.java).putExtra(InvoiceSquareActivity.EXTRA_INVOICE_ID, invoice.ge360Id))
                    }, list))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        }
    }

    private fun showDeliveries(row: InvoiceSquare.SupplierMonth) {
        MaterialAlertDialogBuilder(this).setTitle(row.supplier)
            .setItems(row.deliveries.map { "${it.documentDate.takeLast(2)} · n. ${it.documentNumber.ifBlank { "—" }} · " +
                (InvoiceIntelligence.stored(it.totalAmount)?.let { cents -> money(cents) } ?: "senza importo") }.toTypedArray()) { _, index ->
                startActivity(Intent(this, ScannerActivity::class.java).putExtra(ScannerActivity.EXTRA_OPEN_DOCUMENT_ID, row.deliveries[index].ge360Id))
            }.setNegativeButton("Chiudi", null).show()
    }

    private fun money(cents: Long): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))
}
