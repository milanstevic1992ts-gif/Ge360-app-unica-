package it.edilmilan.ge360.scanner

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.spese.FinanceStore
import java.io.File
import java.text.NumberFormat
import java.util.Locale

class SupplierDirectoryActivity : AppCompatActivity() {
    private var selected = ""
    private var scope = ""
    private val loader = GeReadLoader<Snapshot>()
    private data class Snapshot(val all: List<ScannerDocument>, val profiles: List<SupplierIntelligence.Profile>,
                                val payments: List<it.edilmilan.ge360.spese.FinanceRecord>)
    private lateinit var body: LinearLayout
    private var snapshot: Snapshot? = null
    private fun money(cents: Long) = NumberFormat.getCurrencyInstance(Locale.ITALY).format(EconomicEngine.euros(cents))
    private fun toast(value: String) = Toast.makeText(this,value,Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getString("supplier").orEmpty().ifBlank { intent.getStringExtra(EXTRA_SUPPLIER_KEY).orEmpty() }
        scope = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(context=this,title="Fornitori",
            subtitle=if(scope.isBlank()) "Storico documenti e acquisti" else "Vista cantiere · documenti collegati",onBack={finish()}))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("supplier",selected)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        snapshot=null; body.removeAllViews()
        body.addView(geSignatureText("Lettura archivio in corso…",GeType.BODY_SM))
        val app=applicationContext
        loader.submit(work={
            val all=DocumentStore(app).use { it.list() }
            val payments=FinanceStore(app).use { it.search("[GE360-INVOICE:",FinanceStore.FILTER_ALL) }
            Snapshot(all,SupplierIntelligence.profiles(all.filter { scope.isBlank() || it.jobsiteId==scope }),payments)
        }) { result ->
            if (!isFinishing && !isDestroyed) result.onSuccess { snapshot=it; render() }
                .onFailure {
                    body.removeAllViews()
                    body.addView(geSignatureText("Archivio non disponibile: dati non verificati",GeType.H3,true))
                    body.addView(geSecondaryButton("Riapri") { recreate() })
                }
        }
    }
    override fun onStop() { loader.cancel(); super.onStop() }
    private fun render() {
        val data=snapshot ?: return
        body.removeAllViews()
        val p=data.profiles.firstOrNull { it.key==selected }
        body.addView(geSecondaryButton("Cerca / scegli fornitore ("+data.profiles.size+")") {
            if(data.profiles.isEmpty()) toast("Nessun fornitore registrato")
            else geSearchChoice("Fornitori",data.profiles.map { it.displayName+" · "+(it.vat ?: "nome non verificato") }) { index ->
                selected=data.profiles[index].key; render()
            }
        })
        if (p==null) {
            data.profiles.take(30).forEach { profile ->
                body.addView(geSecondaryButton(profile.displayName+" · "+profile.documents.size+" documenti") {
                    selected=profile.key; render()
                })
            }
            if(data.profiles.isEmpty()) body.addView(geSignatureText("Scansiona una fattura o DDT e indica il fornitore.",GeType.BODY_SM))
            return
        }
        body.addView(geSignatureText(p.displayName,GeType.TITLE,true))
        body.addView(geSignatureText(p.vat?.let { "P.IVA confermata: "+it } ?: "Raggruppamento per nome · identità da verificare",GeType.BODY_SM))
        if(p.aliases.size>1) body.addView(geSignatureText("Denominazioni nei documenti: "+p.aliases.joinToString(" · "),GeType.BODY_SM))
        val summary=SupplierIntelligence.summary(p,data.all,data.payments)
        body.addView(geSignatureText(summary.invoices.toString()+" fatture · "+summary.ddt+" DDT · "+summary.jobs+" cantieri",GeType.H3,true))
        body.addView(geSignatureText("Solo fatture calcolabili ("+summary.counted+"/"+summary.invoices+"): "+money(summary.billed),GeType.BODY_SM))
        body.addView(geStatRow(
            geStatTile("Uscite collegate") { value,detail -> value.text=money(summary.linkedPaid); detail.text="Non prova bancaria" },
            geStatTile("Residuo stimato") { value,detail -> value.text=money(summary.residual); detail.text="Fatture calcolabili" }
        ))
        if(summary.excluded>0) body.addView(geSignatureText(summary.excluded.toString()+" fatture escluse dal calcolo: dati mancanti, duplicati o condizioni particolari. Totale debito non completo.",GeType.BODY_SM))
        body.addView(geSignatureText("Storico documenti",GeType.H3,true))
        p.documents.take(60).forEach { d ->
            val details=listOf(d.type,d.documentNumber,d.documentDate,d.jobsiteTitle).filter{it.isNotBlank()}.joinToString(" · ")
            body.addView(geSignatureText(details,GeType.BODY_SM))
            body.addView(geActionBar(geSecondaryButton("PDF") { openPdf(d) },geSecondaryButton("Scheda") {
                if(d.type=="FATTURA") startActivity(Intent(this,InvoiceReviewActivity::class.java).putExtra(InvoiceReviewActivity.EXTRA_DOCUMENT_ID,d.ge360Id))
                else openPdf(d)
            }))
        }
        if(p.documents.size>60) body.addView(geSignatureText("Altri documenti disponibili nel Centro documenti.",GeType.BODY_SM))
        val materialRows=mutableListOf<String>()
        p.documents.take(60).forEach { d ->
            if(materialRows.size<50 && d.type=="DDT") DdtLineParser.parse(d.ocrText).lines.take(50-materialRows.size).forEach {
                materialRows += d.documentDate+" · "+it.description+" · "+it.quantity.toPlainString()+" "+it.unit
            }
            if(materialRows.size<50 && d.type=="FATTURA") InvoiceIntelligence.extract(d.ocrText).lines.take(50-materialRows.size).forEach {
                materialRows += d.documentDate+" · "+it.description+" · "+it.quantity.toPlainString()+" "+it.unit+" · totale riga "+money(it.lineTotal)
            }
        }
        if(materialRows.isNotEmpty()){
            val detail=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
            materialRows.forEach { detail.addView(geSignatureText(it,GeType.BODY_SM)) }
            geAdvancedSection(body,detail,false,"Righe OCR recenti · non verificate")
        }
    }
    private fun openPdf(d: ScannerDocument) {
        runCatching {
            val file=File(d.pdfPath); require(file.isFile) { "PDF non disponibile" }
            val uri=FileProvider.getUriForFile(this,"$packageName.scanner.files",file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply{
                setDataAndType(uri,"application/pdf"); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },"Apri PDF"))
        }.onFailure { toast(it.message ?: "PDF non disponibile") }
    }
    companion object { const val EXTRA_SUPPLIER_KEY="ge360_supplier_key" }
}
