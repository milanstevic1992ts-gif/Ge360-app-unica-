package it.edilmilan.ge360.attrezzi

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
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.scanner.DdtLineParser
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.scanner.SupplierIntelligence
import java.io.File

class DdtReviewActivity : AppCompatActivity() {
    private lateinit var document: ScannerDocument
    private lateinit var inventory: MaterialInventoryStore
    private lateinit var rowsBody: LinearLayout
    private val entries = mutableListOf<Row>()
    private data class Row(val container: LinearLayout, val description: EditText, val qty: EditText,
                           val unit: EditText, var item: MaterialStockItem? = null)
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getStringExtra(Ge360Contracts.EXTRA_DDT_DOCUMENT_ID).orEmpty()
        val scope = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val doc = runCatching { DocumentStore(this).use { it.getByGe360Id(id) } }.getOrNull()
        if (doc == null || doc.type != "DDT" || (scope.isNotBlank() && scope != doc.jobsiteId)) {
            toast("DDT non disponibile o cantiere discordante")
            finish()
            return
        }
        document = doc
        inventory = MaterialInventoryStore(this)
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(context = this, title = "Materiali DDT",
            subtitle = listOf(doc.supplier, doc.documentNumber, doc.documentDate).filter { it.isNotBlank() }.joinToString(" · "),
            onBack = { finish() }))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(geSignatureText("Cantiere: " + doc.jobsiteTitle.ifBlank { "Non indicato" }, GeType.BODY_SM))
        body.addView(geSecondaryButton("Apri PDF originale") { openPdf() })
        val report = DdtLineParser.parse(doc.ocrText)
        body.addView(geSignatureText(if (report.blocked) "OCR non classificato con certezza come DDT: carico non disponibile."
            else report.lines.size.toString() + " righe suggerite. Controlla tutte le pagine del PDF.", GeType.H3, true))
        if (report.unparsed.isNotEmpty()) {
            val unknown = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            report.unparsed.forEach { unknown.addView(geSignatureText(it, GeType.BODY_SM)) }
            geAdvancedSection(body, unknown, false, "Righe da controllare (" + report.unparsed.size + ")")
        }
        rowsBody = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(rowsBody)
        if (!report.blocked) {
            report.lines.forEach { addRow(it.description, it.quantity.toPlainString().replace('.', ','), it.unit,
                "Pag. " + it.page + " · " + it.articleCode.ifBlank { "codice non isolato" } + " · " + it.original) }
            body.addView(geSecondaryButton("+ Aggiungi riga dal PDF") { addRow("", "", "", "Riga manuale") })
        }
        val checked = CheckBox(this).apply {
            text = "Ho verificato intestazione, tutte le righe e la merce fisicamente entrata in magazzino. Non è già stata caricata."
        }
        body.addView(checked)
        body.addView(geSignatureText("Solo carichi reali: si usa il costo medio esistente, non il prezzo della fattura. Per consegne dirette al cantiere conserva il PDF senza caricare.", GeType.BODY_SM))
        body.addView(gePrimaryButton("Conferma carico magazzino") {
            if (report.blocked) toast("Classificazione non verificata")
            else if (!checked.isChecked) toast("Conferma prima la verifica e l'ingresso fisico")
            else confirm()
        }.apply { isEnabled = !report.blocked })
        body.addView(geSecondaryButton("Solo archivio PDF · nessun carico") { finish() })
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }
    private fun addRow(name: String, quantity: String, unit: String, evidence: String) {
        if (entries.size >= 100) { toast("Massimo 100 righe per carico"); return }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0,12,0,12) }
        card.addView(geSignatureText(evidence, GeType.BODY_SM))
        fun field(value: String, hintValue: String) = EditText(this).apply {
            applyGe360Input(); hint = hintValue; setText(value); isSingleLine = true
        }.also { card.addView(it, LinearLayout.LayoutParams(-1,-2)) }
        val description = field(name, "Descrizione dal DDT")
        val qty = field(quantity, "Quantità").apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val units = field(unit, "Unità di misura")
        val row = Row(card, description, qty, units)
        val choose = geSecondaryButton("Associa articolo magazzino") {}
        choose.setOnClickListener {
            val stock = inventory.list().filter { DdtDeliveryPolicy.sameUnit(it.unit, units.text.toString()) }
            if (stock.isEmpty()) toast("Nessun articolo con questa unità. Controlla unità o crea articolo in Materiali.")
            else geSearchChoice("Articoli con unità compatibile", stock.map { it.name + " · " + it.unit }) { index ->
                row.item = stock[index]; choose.text = stock[index].name + " · " + stock[index].unit
            }
        }
        card.addView(choose)
        card.addView(geSecondaryButton("Escludi questa riga dal carico") {
            entries.remove(row); rowsBody.removeView(card)
        })
        entries += row
        rowsBody.addView(card)
    }

    private fun confirm() {
        val lines = runCatching {
            require(document.supplier.isNotBlank() && document.documentNumber.isNotBlank() &&
                document.documentDate.isNotBlank()) { "Completa fornitore, numero e data nei Documenti" }
            require(entries.isNotEmpty()) { "Nessuna riga da caricare" }
            entries.map { row ->
                val item = row.item ?: error("Associa ogni riga a un articolo")
                require(row.description.text.isNotBlank()) { "Descrizione mancante" }
                val qty = DdtLineParser.quantity(row.qty.text.toString()) ?: error("Quantità non valida o ambigua")
                require(DdtDeliveryPolicy.sameUnit(item.unit, row.unit.text.toString())) { "Unità discordante: nessuna conversione automatica" }
                DdtDeliveryPolicy.Line(item.ge360Id, row.unit.text.toString(), qty)
            }.also { DdtDeliveryPolicy.grouped(it) }
        }.getOrElse { toast(it.message ?: "Controlla le righe"); return }
        val identity = DdtDeliveryPolicy.Identity(document.ge360Id, document.supplier, document.documentNumber, document.documentDate)
        MaterialAlertDialogBuilder(this).setTitle("Registra carico DDT?")
            .setMessage(lines.size.toString() + " righe selezionate. Carico unico per questo DDT: le righe escluse non saranno caricabili successivamente da questo flusso. Nessuna spesa verrà creata. Confermi l'ingresso reale?")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Registra carico") { _, _ ->
                runCatching {
                    val latest = DocumentStore(this).use { it.getByGe360Id(document.ge360Id) }
                    require(latest == document && File(document.pdfPath).isFile) { "DDT cambiato o PDF assente: riapri il documento" }
                    require(DocumentStore(this).use { store -> store.list().none {
                        SupplierIntelligence.possibleDuplicate(document,it)
                    } }) { "Possibile DDT duplicato: controlla prima il Centro documenti" }
                    if (document.jobsiteId.isNotBlank()) require(JobsiteStore(this).use {
                        it.getByGe360Id(document.jobsiteId) != null
                    }) { "Cantiere non disponibile" }
                    inventory.recordDdtDelivery(identity, lines, document.jobsiteId, document.jobsiteCode, document.jobsiteTitle)
                }.onSuccess { toast("Carico registrato: " + it.size + " articoli"); finish() }
                    .onFailure { toast(it.message ?: "Carico non registrato") }
            }.show()
    }
    private fun openPdf() {
        runCatching {
            val file = File(document.pdfPath)
            require(file.isFile) { "PDF non disponibile" }
            val uri = FileProvider.getUriForFile(this, "$packageName.scanner.files", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri,"application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Apri PDF"))
        }.onFailure { toast(it.message ?: "PDF non disponibile") }
    }
    override fun onDestroy() {
        if (::inventory.isInitialized) inventory.close()
        super.onDestroy()
    }
}
