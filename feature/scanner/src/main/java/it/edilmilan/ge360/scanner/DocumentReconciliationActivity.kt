package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.*
import java.io.File

class DocumentReconciliationActivity : AppCompatActivity() {
    private lateinit var body: LinearLayout
    private val loader = GeReadLoader<List<ScannerDocument>>()
    private var rows: List<ScannerDocument>? = null
    private var uuid = ""
    private val pending = linkedSetOf<String>()
    private fun toast(value: String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        uuid = savedInstanceState?.getString("uuid") ?: intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(context=this,title="Fatture e DDT",
            subtitle="Riconciliazione documentale · nessun movimento automatico",onBack={finish()}))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("uuid",uuid); super.onSaveInstanceState(outState) }
    override fun onResume() { super.onResume(); if (rows == null) reload() }
    override fun onStop() { loader.cancel(); super.onStop() }

    private fun reload() {
        rows=null; pending.clear(); body.removeAllViews()
        body.addView(geSignatureText("Caricamento archivio…",GeType.BODY_SM))
        val app=applicationContext
        loader.submit(work={ DocumentStore(app).use { it.list() } }) { result ->
            if (!isFinishing && !isDestroyed) result.onSuccess { all ->
                rows=all
                val current=all.singleOrNull { it.ge360Id==uuid }
                runCatching { DocumentReconciliation.decode(current?.ddtReconciliation.orEmpty()) }
                    .getOrNull()?.deliveries?.forEach { pending += it.id }
                render()
            }.onFailure { body.removeAllViews(); body.addView(geSignatureText("Archivio non disponibile",GeType.H3,true))
                body.addView(geSecondaryButton("Riprova") { reload() }) }
        }
    }
    private fun title(d: ScannerDocument) = listOf(d.type,d.documentNumber,d.documentDate,d.supplier,
        d.jobsiteTitle.ifBlank { "Senza cantiere" }).filter { it.isNotBlank() }.joinToString(" · ")
    private fun line(value: String) { body.addView(geSignatureText(value,GeType.BODY_SM)) }
    private fun render() {
        val all=rows ?: return
        val doc=all.singleOrNull { it.ge360Id==uuid }
        body.removeAllViews()
        body.addView(geSecondaryButton("Aggiorna archivio (annulla selezione)") { reload() })
        if(doc==null){ line("Documento non disponibile"); return }
        body.addView(geSignatureText(title(doc),GeType.H3,true))
        body.addView(geSecondaryButton("Apri PDF originale") { openPdf(doc) })
        if(doc.type=="DDT" && doc.ddtReconciliation.isBlank()){
            val owners=runCatching { DocumentReconciliation.owners(all,doc.ge360Id) }.getOrElse {
                line("Archivio collegamenti non leggibile: nessuna nuova associazione"); return
            }
            if(owners.isNotEmpty()) {
                line("Fatture che contengono questo DDT (anche da ricontrollare)")
                owners.forEach { owner -> body.addView(geSecondaryButton(title(owner)) { uuid=owner.ge360Id; reload() }) }
            } else {
                line("Nessuna fattura collegata")
                val candidates=all.filter { DocumentReconciliation.compatible(it,doc) }
                body.addView(geSecondaryButton("Scegli fattura compatibile") {
                    if(candidates.isEmpty()) toast("Nessuna fattura compatibile dello stesso fornitore")
                    else geSearchChoice("Fatture",candidates.map(::title)) { i -> uuid=candidates[i].ge360Id; reload() }
                })
            }
            return
        }
        val savedResult=runCatching { DocumentReconciliation.decode(doc.ddtReconciliation) }
        if(savedResult.isFailure || doc.type!="FATTURA"){
            line("Collegamento non leggibile o tipo documento cambiato. Nessuna nuova associazione.")
            if(doc.ddtReconciliation.isNotBlank()) clearButton(doc)
            return
        }
        val saved=savedResult.getOrNull()
        val valid=runCatching { DocumentReconciliation.validLinks(doc,all) }.getOrDefault(false)
        line(when { saved==null -> "Nessun DDT collegato"; valid -> "Collegamenti confermati · dati invariati"
            else -> "Collegamenti da verificare: dati modificati, duplicati o documenti mancanti" })
        val refs=DocumentReconciliation.references(doc.ocrText)
        if(refs.isNotEmpty()) line("Riferimenti DDT OCR da controllare: "+refs.sorted().joinToString(", "))
        val currentIds=saved?.deliveries?.map { it.id }.orEmpty().toSet()
        line("DDT selezionati: "+pending.size+" · Confermati: "+currentIds.size)
        pending.toList().forEach { id ->
            val d=all.singleOrNull { it.ge360Id==id }
            body.addView(geSignatureText(d?.let(::title) ?: "DDT non disponibile · "+id,GeType.BODY_SM))
            if(d!=null) body.addView(geSecondaryButton("Apri DDT PDF") { openPdf(d) })
            body.addView(geSecondaryButton("Rimuovi dalla selezione") { pending.remove(id); render() })
        }
        body.addView(geSecondaryButton("+ Scegli DDT") {
            val candidates=runCatching {
                all.filter { d -> d.ge360Id !in pending && DocumentReconciliation.compatible(doc,d) &&
                    DocumentReconciliation.owners(all,d.ge360Id).all { it.ge360Id==doc.ge360Id } }
                    .sortedWith(compareByDescending<ScannerDocument> { DocumentReconciliation.number(it.documentNumber) in refs }
                        .thenByDescending { it.documentDate })
            }.getOrElse { toast("Collegamenti non leggibili: verifica archivio"); return@geSecondaryButton }
            if(pending.size>=DocumentReconciliation.MAX_DDTS) toast("Massimo ${DocumentReconciliation.MAX_DDTS} DDT per fattura")
            else if(candidates.isEmpty()) toast("Nessun DDT compatibile disponibile")
            else geSearchChoice("DDT dello stesso fornitore",candidates.map {
                (if(DocumentReconciliation.number(it.documentNumber) in refs) "Riferimento OCR · " else "")+title(it)
            }) { i -> pending += candidates[i].ge360Id; render() }
        })
        val selected=pending.mapNotNull { id -> all.singleOrNull { it.ge360Id==id } }
        if(selected.isNotEmpty()) {
            val report=DocumentReconciliation.compare(doc,selected)
            body.addView(geSignatureText("Confronto quantità OCR",GeType.H3,true))
            report.warnings.forEach(::line)
            report.rows.take(100).forEach { row ->
                val status=when(row.difference){
                    DocumentReconciliation.Difference.SAME -> "Coincidenza OCR"
                    DocumentReconciliation.Difference.DIFFERENT -> "Quantità diversa"
                    DocumentReconciliation.Difference.ONLY_DELIVERY -> "Solo DDT rilevato"
                    DocumentReconciliation.Difference.ONLY_INVOICE -> "Solo fattura rilevata"
                }
                line(row.description+" · "+row.unit+" · DDT "+(row.delivered?.toPlainString() ?: "—")+
                    " / fattura "+(row.billed?.toPlainString() ?: "—")+" · "+status)
            }
            if(report.rows.size>100) line("Altre differenze non mostrate: controllare i PDF completi.")
        }
        if(refs.isNotEmpty()) {
            val missing=refs-selected.map { DocumentReconciliation.number(it.documentNumber) }.toSet()
            if(missing.isNotEmpty()) line("Riferimenti non selezionati: "+missing.sorted().joinToString(", "))
        }
        allocationSection(doc,all)
        body.addView(gePrimaryButton("Conferma collegamenti") {
            if(selected.isEmpty() || selected.size!=pending.size) { toast("Seleziona DDT validi oppure scollega tutti"); return@gePrimaryButton }
            MaterialAlertDialogBuilder(this).setTitle("Confermi la riconciliazione?")
                .setMessage("Ho confrontato i PDF completi, i riferimenti e il fornitore. Le differenze OCR non attestano una consegna né un debito. Confermando sostituisco i collegamenti con quelli selezionati; nessuna spesa, giacenza o quantità registrata verrà modificata.")
                .setNegativeButton("Annulla",null).setPositiveButton("Conferma") { _,_ ->
                    runCatching { DocumentStore(this).use { it.confirmDdtLinks(doc,selected) } }
                        .onSuccess { toast("Collegamenti confermati"); reload() }
                        .onFailure { toast(it.message ?: "Conferma non riuscita") }
                }.show()
        })
        if(doc.ddtReconciliation.isNotBlank()) clearButton(doc)
        body.addView(geSecondaryButton("Quadra gli importi") {
            startActivity(Intent(this,InvoiceSquareActivity::class.java).putExtra(InvoiceSquareActivity.EXTRA_INVOICE_ID,doc.ge360Id))
        })
        body.addView(geSecondaryButton("Importi e pagamenti fattura") {
            startActivity(Intent(this,InvoiceReviewActivity::class.java).putExtra(InvoiceReviewActivity.EXTRA_DOCUMENT_ID,doc.ge360Id))
        })
        line("Qui confronti le quantità. Per gli importi usa la quadratura. Un DDT può stare in una sola fattura.")
    }
    private fun euro(cents: Long) = "€ %,.2f".format(java.util.Locale.ITALY, cents / 100.0)

    /** Fattura di fine mese: anteprima della ripartizione sui cantieri tramite i DDT richiamati. */
    private fun allocationSection(doc: ScannerDocument, all: List<ScannerDocument>) {
        val result = runCatching { MonthlyInvoiceAllocation.allocate(doc, all) }.getOrElse {
            line("Ripartizione non disponibile: archivio collegamenti non leggibile"); return
        }
        body.addView(geSignatureText("Ripartizione sui cantieri",GeType.H3,true))
        if (result.shares.isEmpty()) line("Nessuna ripartizione possibile per ora.")
        result.shares.forEach { share ->
            line(share.jobsiteTitle.ifBlank { "Senza cantiere" } + " · " + euro(share.taxableCents) +
                " imponibile · DDT " + share.ddtNumbers.joinToString(", "))
        }
        if (result.estimated) line("Stima per numero di DDT: i prodotti non coincidono riga per riga.")
        if (result.missingDdtNumbers.isNotEmpty())
            line("Richiamati in fattura ma non caricati: " + result.missingDdtNumbers.joinToString(", "))
        if (result.unbilled.isNotEmpty())
            line("DDT del periodo non fatturati: " + result.unbilled.joinToString(", ") { it.documentNumber + " del " + it.documentDate })
        result.warnings.forEach(::line)
        val saved = runCatching { InvoiceAllocationStore(this).use { it.forInvoice(doc.ge360Id) } }.getOrDefault(emptyList())
        val stale = saved.isNotEmpty() && saved.first().invoiceFingerprint != DocumentReconciliation.fingerprint(doc)
        when {
            saved.isEmpty() -> line("Non ancora confermata.")
            stale -> line("Confermata, ma la fattura è cambiata dopo: riconferma la ripartizione.")
            else -> line("Confermata il " + java.text.DateFormat.getDateInstance().format(java.util.Date(saved.first().confirmedAt)) +
                " · IVA a credito per cantiere: " + saved.joinToString(" · ") { it.jobsiteTitle.ifBlank { "Senza cantiere" } + " " + euro(it.vatCents) })
        }
        if (result.shares.isNotEmpty()) body.addView(gePrimaryButton(if (saved.isEmpty()) "Conferma ripartizione sui cantieri" else "Riconferma ripartizione") {
            MaterialAlertDialogBuilder(this).setTitle("Confermi la ripartizione?")
                .setMessage(result.shares.joinToString("\n") { (it.jobsiteTitle.ifBlank { "Senza cantiere" }) + ": " + euro(it.taxableCents) } +
                    "\n\nIl costo va sui cantieri per margine e statistiche. Non crea uscite di cassa: i pagamenti della fattura restano a parte.")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Conferma") { _, _ ->
                    runCatching { InvoiceAllocationStore(this).use { it.confirm(doc, result) } }
                        .onSuccess { toast("Ripartizione salvata su ${it.size} cantieri"); render() }
                        .onFailure { toast(it.message ?: "Ripartizione non salvata") }
                }.show()
        })
    }

    private fun clearButton(doc: ScannerDocument) {
        body.addView(geSecondaryButton("Scollega tutti i DDT") {
            MaterialAlertDialogBuilder(this).setTitle("Rimuovere tutti i collegamenti?")
                .setMessage("PDF, fatture, pagamenti e giacenze restano invariati.")
                .setNegativeButton("Annulla",null).setPositiveButton("Scollega") { _,_ ->
                    runCatching { DocumentStore(this).use { it.clearDdtLinks(doc) } }
                        .onSuccess { reload() }.onFailure { toast(it.message ?: "Scollegamento non riuscito") }
                }.show()
        })
    }
    private fun openPdf(d: ScannerDocument) {
        runCatching {
            val f=File(d.pdfPath); require(f.isFile) { "PDF non disponibile" }
            val uri=FileProvider.getUriForFile(this,"$packageName.scanner.files",f)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri,"application/pdf"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },"Apri PDF"))
        }.onFailure { toast(it.message ?: "PDF non disponibile") }
    }
    companion object { const val EXTRA_DOCUMENT_ID="ge360_reconcile_document_uuid" }
}
