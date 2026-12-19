package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.InvoicePaymentLink
import java.io.File
import java.text.NumberFormat
import java.util.Locale

/** Review archived supplier invoice; only already recorded cash movements may be attached. */
class InvoiceReviewActivity : AppCompatActivity() {
    private lateinit var documents: DocumentStore
    private lateinit var finance: FinanceStore
    private var uuid = ""
    private fun toast(value: String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    private fun money(cents: Long) = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uuid = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
        documents = DocumentStore(this)
        finance = FinanceStore(this)
    }
    override fun onResume() {
        super.onResume()
        runCatching { render() }.onFailure { toast(it.message ?: "Fattura non disponibile"); finish() }
    }
    private fun render() {
        val doc = documents.getByGe360Id(uuid)
        if (doc == null || doc.type != "FATTURA") { toast("Fattura non disponibile"); finish(); return }
        val proposal = InvoiceIntelligence.extract(doc.ocrText)
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(context=this, title="Fattura e pagamenti",
            subtitle=listOf(doc.supplier,doc.documentNumber,doc.documentDate).filter { it.isNotBlank() }.joinToString(" · "),onBack={finish()}))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(geSecondaryButton("Apri PDF originale") { openPdf(doc) })
        body.addView(geSecondaryButton("Riconcilia DDT e materiali") {
            startActivity(Intent(this,DocumentReconciliationActivity::class.java)
                .putExtra(DocumentReconciliationActivity.EXTRA_DOCUMENT_ID,doc.ge360Id))
        })
        body.addView(geSignatureText("Cantiere: " + doc.jobsiteTitle.ifBlank { "Non indicato" }, GeType.BODY_SM))
        fun field(label: String, value: Double?, suggested: Long?): EditText {
            body.addView(geSignatureText(label, GeType.H3, true))
            return EditText(this).apply {
                applyGe360Input()
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(value?.let { InvoiceIntelligence.stored(it)?.let { n -> EconomicEngine.euros(n).toPlainString().replace('.', ',') } ?: it.toString() }.orEmpty())
                hint = suggested?.let { "OCR: " + money(it) } ?: "Non rilevato"
            }.also { body.addView(it, LinearLayout.LayoutParams(-1,-2)) }
        }
        val taxable = field("Imponibile", doc.taxableAmount, proposal.taxable)
        val vat = field("IVA",doc.vatAmount,proposal.vat)
        val total = field("Totale fattura",doc.totalAmount,proposal.total)
        if (!proposal.blocked) body.addView(geSecondaryButton("Proponi valori OCR nei campi vuoti") {
            listOf(taxable to proposal.taxable,vat to proposal.vat,total to proposal.total).forEach { (edit,n) ->
                if (edit.text.isBlank() && n != null) edit.setText(EconomicEngine.euros(n).toPlainString().replace('.', ','))
            }
        })
        proposal.warnings.forEach { body.addView(geSignatureText(it,GeType.BODY_SM)) }
        proposal.payable?.let { body.addView(geSignatureText("Da pagare indicato nel PDF: "+money(it)+" · non equivale a pagamento",GeType.BODY_SM)) }
        if (proposal.vatIds.isNotEmpty()) body.addView(geSignatureText("Partite IVA rilevate (verifica il soggetto): "+proposal.vatIds.joinToString(", "),GeType.BODY_SM))
        if (proposal.dueDates.isNotEmpty()) body.addView(geSignatureText("Scadenze OCR da verificare: "+proposal.dueDates.joinToString(", "),GeType.BODY_SM))
        if (proposal.lines.isNotEmpty()) {
            val detail = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            proposal.lines.forEach { line -> detail.addView(geSignatureText("Pag. "+line.page+" · "+line.original,GeType.BODY_SM)) }
            geAdvancedSection(body, detail,false,"Righe OCR ("+proposal.lines.size+")")
        }
        val ref = runCatching { InvoicePaymentLink.identity(doc.ge360Id,doc.supplier,doc.documentNumber,doc.documentDate) }.getOrNull()
        val allMarked = finance.search("[GE360-INVOICE:",FinanceStore.FILTER_ALL)
        val marked = if (ref != null) InvoicePaymentLink.linked(allMarked,ref)
            else allMarked.filter { row -> InvoicePaymentLink.refs(row.note).any { it.documentId == doc.ge360Id } }
        val duplicate = documents.list().any {
            SupplierIntelligence.possibleDuplicate(doc,it) ||
                (ref != null && it.type == "FATTURA" && it.ge360Id != doc.ge360Id && runCatching {
                    InvoicePaymentLink.identity(it.ge360Id,it.supplier,it.documentNumber,it.documentDate).key == ref.key
                }.getOrDefault(false))
        }
        val oldLink = doc.expenseGe360Id.takeIf { it.isNotBlank() }?.let(finance::getByGe360Id)
        val legacyUnverified = doc.expenseGe360Id.isNotBlank() && (oldLink == null ||
            ref == null || InvoicePaymentLink.refs(oldLink.note) != listOf(ref))
        val due = InvoiceIntelligence.stored(doc.totalAmount)
        val balance = if (ref != null && due != null) runCatching {
            InvoicePaymentLink.balance(due,marked,ref,doc.jobsiteId)
        }.getOrNull() else null
        val special = !File(doc.pdfPath).isFile || (proposal.payable != null && due != null && proposal.payable != due) ||
            (doc.taxableAmount != null && doc.vatAmount != null && due != null &&
                !InvoiceIntelligence.coherent(InvoiceIntelligence.stored(doc.taxableAmount),InvoiceIntelligence.stored(doc.vatAmount),due)) ||
            proposal.warnings.any { it.startsWith("Totale fattura:") || it.startsWith("Da pagare:") }
        val verified = CheckBox(this).apply { text = "Ho confrontato PDF, fornitore, numero, data, importi e condizioni di pagamento" }
        body.addView(verified)
        body.addView(gePrimaryButton("Salva importi verificati") {
            if (!verified.isChecked) { toast("Conferma la verifica del PDF"); return@gePrimaryButton }
            runCatching {
                fun value(edit: EditText): Long? = if (edit.text.isBlank()) null
                    else InvoiceIntelligence.cents(edit.text.toString()) ?: error("Importo non valido")
                val a = value(taxable); val v = value(vat); val t = value(total)
                require(t != null && t > 0) { "Totale positivo obbligatorio" }
                require(marked.isEmpty()) { "Scollega prima i pagamenti per correggere gli importi" }
                require(documents.getByGe360Id(uuid) == doc && File(doc.pdfPath).isFile) { "Documento cambiato o PDF assente" }
                documents.save(doc.copy(taxableAmount=a?.let(EconomicEngine::euroDouble),
                    vatAmount=v?.let(EconomicEngine::euroDouble),totalAmount=EconomicEngine.euroDouble(t)),reconcileFir=false,expected=doc)
            }.onSuccess { toast("Importi salvati"); render() }.onFailure { toast(it.message ?: "Salvataggio non riuscito") }
        })
        body.addView(geSignatureText("Pagamenti registrati",GeType.H3,true))
        if (duplicate) body.addView(geSignatureText("Possibile fattura duplicata: nessun nuovo collegamento.",GeType.BODY_SM))
        if (legacyUnverified) body.addView(geSignatureText("Vecchio collegamento a Spese da verificare: non è automaticamente prova di pagamento.",GeType.BODY_SM))
        if (special) body.addView(geSignatureText("Importi discordanti o condizioni particolari: residuo non determinato automaticamente.",GeType.BODY_SM))
        if (balance != null && !duplicate && !legacyUnverified && !special && !proposal.blocked) {
            val state = when {
                balance.overpayment > 0 -> "Eccedenza da verificare"
                balance.remaining == 0L -> "Saldata nei movimenti collegati"
                balance.paid > 0L -> "Parzialmente saldata"
                else -> "Nessun pagamento collegato"
            }
            body.addView(geSignatureText(state,GeType.H3,true))
            body.addView(geStatRow(
                geStatTile("Collegato") { value, detail -> value.text = money(balance.paid); detail.text = "Uscite collegate" },
                geStatTile("Residuo") { value, detail -> value.text = money(balance.remaining); detail.text = "Totale meno uscite" }
            ))
        } else body.addView(geSignatureText("Saldo non verificato",GeType.H3,true))
        marked.forEach { row ->
            body.addView(geSignatureText(row.date+" · "+money(InvoiceIntelligence.stored(row.amount) ?: 0)+" · "+row.note.substringBefore("[GE360-INVOICE:"),GeType.BODY_SM))
            val own = InvoicePaymentLink.refs(row.note).singleOrNull()?.takeIf { it.documentId == doc.ge360Id }
            if (own != null) body.addView(geSecondaryButton("Scollega pagamento") {
                MaterialAlertDialogBuilder(this).setTitle("Scollegare il pagamento?")
                    .setMessage("L'uscita rimane registrata in Spese. Viene rimosso soltanto il riferimento alla fattura.")
                    .setNegativeButton("Annulla",null).setPositiveButton("Scollega") { _,_ ->
                        runCatching { finance.unlinkInvoicePayment(row.ge360Id,own,row.updatedAt) }
                            .onSuccess { render() }.onFailure { toast(it.message ?: "Operazione non riuscita") }
                    }.show()
            })
        }
        val linkAllowed = ref != null && balance != null && balance.remaining > 0 && !duplicate && !special && !proposal.blocked &&
            (!legacyUnverified || oldLink != null)
        // The cost of these invoices is already in their DDT: paying them must not create another expense.
        val need = DocumentExpensePolicy.evaluate(doc, documents.list(), DocumentExpensePolicy.Ledger(finance.all()))?.need
        val fromDeliveries = InvoiceSquare.linkedIds(doc).isNotEmpty() || need in setOf(DocumentNeed.RECONCILE, DocumentNeed.DOUBLE)
        if (fromDeliveries) {
            body.addView(geSignatureText((need?.label ?: "Quadra con i DDT · pagata") + ". Il costo è quello dei DDT: la fattura non aggiunge spese.", GeType.BODY, true))
            body.addView(gePrimaryButton("Quadra con i DDT") {
                startActivity(Intent(this, InvoiceSquareActivity::class.java).putExtra(InvoiceSquareActivity.EXTRA_INVOICE_ID, doc.ge360Id))
            })
        }
        if (linkAllowed && balance != null && !fromDeliveries) body.addView(gePrimaryButton("Registra pagamento in Spese") {
            if (!verified.isChecked) { toast("Verifica prima il PDF e gli importi"); return@gePrimaryButton }
            geDocumentExpenseDialog(DocumentExpensePolicy.Item(doc, DocumentNeed.TO_PAY, balance.remaining)) { render() }
        })
        if (!fromDeliveries) body.addView(geSecondaryButton("Collega pagamento già registrato") {
            if (!verified.isChecked) { toast("Verifica prima il PDF e gli importi"); return@geSecondaryButton }
            if (ref == null || due == null || !linkAllowed) return@geSecondaryButton
            if (InvoiceIntelligence.cents(total.text.toString()) != due ||
                (taxable.text.isNotBlank() && InvoiceIntelligence.cents(taxable.text.toString()) != InvoiceIntelligence.stored(doc.taxableAmount)) ||
                (vat.text.isNotBlank() && InvoiceIntelligence.cents(vat.text.toString()) != InvoiceIntelligence.stored(doc.vatAmount))) {
                toast("Salva prima gli importi modificati"); return@geSecondaryButton
            }
            choosePayment(doc,ref,due,if (legacyUnverified) oldLink else null)
        }.apply { isEnabled = linkAllowed })
        body.addView(geSignatureText(if (fromDeliveries) "" else "Registra qui acconti e saldo: finiscono da soli nelle Spese aziendali. Se il pagamento è già in Spese, collegalo e non verrà contato due volte.",GeType.BODY_SM))
        root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }
    private fun choosePayment(doc: ScannerDocument, ref: InvoicePaymentLink.Ref, total: Long, legacy: FinanceRecord?) {
        val otherLinks = documents.list().filter { it.ge360Id != doc.ge360Id }.map { it.expenseGe360Id }.filter { it.isNotBlank() }.toSet()
        val rows = (legacy?.let { listOf(it) } ?: finance.search("","Uscite azienda",doc.jobsiteId))
            .filter { InvoicePaymentLink.eligible(it,doc.jobsiteId) && !InvoicePaymentLink.hasMarker(it.note) && it.ge360Id !in otherLinks }
        if (rows.isEmpty()) { toast("Nessuna uscita compatibile non collegata"); return }
        geSearchChoice("Seleziona pagamento effettivo",rows.map { it.date+" · "+money(InvoiceIntelligence.stored(it.amount) ?: 0)+" · "+it.note }) { index ->
            val row = rows[index]
            MaterialAlertDialogBuilder(this).setTitle("Confermi questo pagamento?")
                .setMessage(row.date+" · "+money(InvoiceIntelligence.stored(row.amount) ?: 0)+"\n"+row.note+"\nConfronta la prova di pagamento: nessuna nuova uscita sarà creata.")
                .setNegativeButton("Annulla",null).setPositiveButton("Collega") { _,_ ->
                    runCatching {
                        require(documents.getByGe360Id(uuid) == doc && File(doc.pdfPath).isFile) { "Fattura cambiata o PDF assente" }
                        require(documents.list().none { other ->
                            other.ge360Id != doc.ge360Id && (SupplierIntelligence.possibleDuplicate(doc,other) ||
                                other.expenseGe360Id == row.ge360Id ||
                                (other.type == "FATTURA" && runCatching {
                                    InvoicePaymentLink.identity(other.ge360Id,other.supplier,other.documentNumber,other.documentDate).key == ref.key
                                }.getOrDefault(false)))
                        }) { "Uscita collegata ad altro documento o fattura duplicata" }
                        finance.linkInvoicePayment(row.ge360Id,ref,total,doc.jobsiteId,row.updatedAt)
                    }.onSuccess { toast("Pagamento collegato"); render() }.onFailure { toast(it.message ?: "Collegamento non riuscito") }
                }.show()
        }
    }
    private fun openPdf(doc: ScannerDocument) {
        runCatching {
            val file = File(doc.pdfPath); require(file.isFile) { "PDF non disponibile" }
            val uri = FileProvider.getUriForFile(this,"$packageName.scanner.files",file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri,"application/pdf"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },"Apri PDF"))
        }.onFailure { toast(it.message ?: "PDF non disponibile") }
    }
    override fun onDestroy() {
        if (::documents.isInitialized) documents.close()
        if (::finance.isInitialized) finance.close()
        super.onDestroy()
    }
    companion object { const val EXTRA_DOCUMENT_ID = "ge360_invoice_document_uuid" }
}
