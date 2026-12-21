package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.app.Activity
import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import java.util.concurrent.Executors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geDateButton
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.applyGe360Input
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.MoneyInput
import it.edilmilan.ge360.spese.InvoicePaymentLink
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.io.File
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale

class ScannerActivity : AppCompatActivity() {
    private lateinit var store: DocumentStore
    private lateinit var jobsiteStore: JobsiteStore
    private lateinit var financeStore: FinanceStore
    private lateinit var listView: ListView
    private lateinit var adapter: DocumentAdapter
    private lateinit var searchInput: EditText
    private lateinit var statusLabel: TextView
    private lateinit var processing: ProgressBar
    private lateinit var archiveStatus: TextView
    private lateinit var filterButton: MaterialButton
    private lateinit var moreButton: MaterialButton
    private val archiveLoader = GeReadLoader<SmartArchivePolicy.Snapshot>()
    private val filterLoader = GeReadLoader<SmartArchivePolicy.Results>()
    private var archiveSnapshot: SmartArchivePolicy.Snapshot? = null
    private var archiveFilter = SmartArchivePolicy.Filter()
    private var archiveLimit = SmartArchivePolicy.PAGE_SIZE
    private var contextJobsite: JobsiteRecord? = null

    private lateinit var drafts: ScanDraftStore
    private lateinit var scanButton: MaterialButton
    private lateinit var importButton: MaterialButton
    private lateinit var draftButton: MaterialButton
    private var acquisitionBusy = false
    private var reviewOpen = false
    private var selectedType = ""
    @Volatile private var closed = false
    private val acquisitionExecutor = Executors.newSingleThreadExecutor()
    private val typesForCapture = listOf("", "FIR", "DDT", "FATTURA", "SCONTRINO", "RICEVUTA", "ALTRO")
    private val pdfLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) { setProcessing(false, "Importazione annullata"); loadDocuments() }
        else ingest(uri)
    }
    private val scanner by lazy {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF
            )
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
    }

    private val scanLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            setProcessing(false, "Scansione annullata")
            loadDocuments()
            return@registerForActivityResult
        }
        val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
        val pdfUri = scan?.pdf?.uri
        if (pdfUri == null) {
            setProcessing(false, "PDF della scansione non disponibile")
            Toast.makeText(this, "PDF della scansione non disponibile", Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        ingest(pdfUri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DocumentStore(this)
        jobsiteStore = JobsiteStore(this)
        financeStore = FinanceStore(this)
        drafts = ScanDraftStore(this)
        selectedType = (savedInstanceState?.getString("scan_type")
            ?: intent.getStringExtra(EXTRA_PREFILL_TYPE).orEmpty()).takeIf { it in typesForCapture }.orEmpty()
        archiveFilter = SmartArchivePolicy.Filter(
            type=savedInstanceState?.getString("archive_type"), site=savedInstanceState?.getString("archive_site"),
            supplier=savedInstanceState?.getString("archive_supplier"), month=savedInstanceState?.getString("archive_month"),
            fir=savedInstanceState?.getString("archive_fir"), issuesOnly=savedInstanceState?.getBoolean("archive_issues") == true)
        contextJobsite = resolveRequestedJobsite()
        if (contextJobsite == null && JobsiteContextPolicy.hasRequest(
                intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty(),
                intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L))) {
            Toast.makeText(this, "Cantiere non disponibile", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContentView(buildScreen())
        searchInput.setText(savedInstanceState?.getString("archive_query").orEmpty())
        loadDocuments()
        if (savedInstanceState == null && intent.hasExtra(EXTRA_OPEN_DOCUMENT_ID)) {
            val id=intent.getStringExtra(EXTRA_OPEN_DOCUMENT_ID).orEmpty()
            val doc=store.getByGe360Id(id)
            if (doc==null || (contextJobsite!=null && doc.jobsiteId!=contextJobsite?.ge360Id)) {
                Toast.makeText(this,"Documento non disponibile nel contesto richiesto",Toast.LENGTH_LONG).show()
                finish()
            } else showDocumentDetail(doc)
            return
        }

        // Arrivo diretto da "Oggi": parte subito la scansione, perche' il gesto
        // quotidiano e' inquadrare uno scontrino, non sfogliare l'archivio.
        if (savedInstanceState == null && (intent.getBooleanExtra(EXTRA_SCAN_NOW, false) || intent.action == Ge360Contracts.ACTION_SCAN_EXPENSE)) {
            startScan()
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) loadDocuments()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("scan_type", selectedType)
        outState.putString("archive_type",archiveFilter.type)
        outState.putString("archive_site",archiveFilter.site)
        outState.putString("archive_supplier",archiveFilter.supplier)
        outState.putString("archive_month",archiveFilter.month)
        outState.putString("archive_fir",archiveFilter.fir)
        outState.putBoolean("archive_issues",archiveFilter.issuesOnly)
        if (::searchInput.isInitialized) outState.putString("archive_query",searchInput.text.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        archiveLoader.cancel()
        filterLoader.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        closed = true
        archiveLoader.cancel()
        filterLoader.cancel()
        acquisitionExecutor.shutdown()
        store.close()
        jobsiteStore.close()
        financeStore.close()
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(
            context = this,
            title = "Centro documenti",
            subtitle = contextJobsite?.let { "${it.code} · ${it.displayTitle()} · PDF · FIR" }
                ?: "PDF · OCR locale · FIR · Spese · Cantieri",
            onBack = { finish() },
            trailingLabel = "Esporta",
            onTrailingClick = { exportMetadata() }
        ))

        scanButton = gePrimaryButton("Scansiona documento") { startScan() }
        importButton = geSecondaryButton("Importa PDF") {
            if (!acquisitionBusy && !reviewOpen) {
                setProcessing(true, "Scegli un PDF…")
                runCatching { pdfLauncher.launch(arrayOf("application/pdf")) }
                    .onFailure { setProcessing(false, "Importazione non disponibile") }
            }
        }
        root.addView(geActionBar(scanButton, importButton))
        val typeButton = geSecondaryButton("Tipo: " + selectedType.ifBlank { "Automatico" } + " ▾") {}
        typeButton.setOnClickListener {
            if (!acquisitionBusy && !reviewOpen) {
                geSearchChoice("Tipo di scansione", typesForCapture.map { it.ifBlank { "Automatico" } },
                    typesForCapture.indexOf(selectedType)) { index ->
                    selectedType = typesForCapture[index]
                    typeButton.text = "Tipo: " + selectedType.ifBlank { "Automatico" } + " ▾"
                }
            }
        }
        val acquisitionOptions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        acquisitionOptions.addView(typeButton)
        draftButton = geSecondaryButton("Bozze da verificare") { showDrafts() }
        acquisitionOptions.addView(geActionBar(draftButton, geSecondaryButton("FIR / Ruderi") {
            if (!acquisitionBusy && !reviewOpen) openFirModule()
        }))

        acquisitionOptions.addView(geSecondaryButton("Fornitori e storico acquisti") {
            if (!acquisitionBusy && !reviewOpen) startActivity(Intent(this,SupplierDirectoryActivity::class.java).apply {
                contextJobsite?.let { putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,it.ge360Id) }
            })
        })
        geAdvancedSection(root,acquisitionOptions,false,"Tipo scansione, bozze e fornitori")
        processing = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        root.addView(processing, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))

        statusLabel = TextView(this).apply {
            setPadding(dp(4), dp(8), dp(4), dp(8))
            textSize = 13f
        }
        root.addView(statusLabel)

        searchInput = EditText(this).apply {
            applyGe360Input()
            hint = "Cerca FIR, DDT, fattura, cantiere, OCR…"
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    archiveLimit=SmartArchivePolicy.PAGE_SIZE
                    applyArchiveFilter(180)
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(searchInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        filterButton=geSecondaryButton("Filtri archivio") { showArchiveFilters() }
        root.addView(geActionBar(filterButton,geSecondaryButton("Fascicoli") { showArchiveFolders() }))
        archiveStatus=geSignatureText("Caricamento archivio…",GeType.BODY_SM)
        root.addView(archiveStatus)
        moreButton=geSecondaryButton("Mostra altri documenti") {
            archiveLimit += SmartArchivePolicy.PAGE_SIZE
            applyArchiveFilter(0)
        }.apply { visibility=View.GONE }
        adapter = DocumentAdapter()
        listView = ListView(this).apply {
            dividerHeight = 0
            adapter = this@ScannerActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                if (!acquisitionBusy && !reviewOpen) this@ScannerActivity.adapter.items.getOrNull(position)?.entry?.doc?.let(::showDocumentDetail)
            }
        }
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(moreButton)

        return root
    }

    private fun startScan() {
        if (acquisitionBusy || reviewOpen || closed) return
        setProcessing(true, "Apertura scanner…")
        scanner.getStartScanIntent(this)
            .addOnSuccessListener { sender ->
                if (!closed && !isFinishing && !isDestroyed) {
                    runCatching { scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
                        .onFailure { setProcessing(false, "Scanner non disponibile") }
                }
            }
            .addOnFailureListener { error ->
                if (!closed && !isFinishing && !isDestroyed) {
                    setProcessing(false, "Scanner non disponibile")
                    Toast.makeText(this, "Scanner non disponibile: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun ingest(pdfUri: Uri) {
        if (closed || isFinishing || isDestroyed) return
        setProcessing(true, "Conservazione PDF originale…")
        val type = selectedType
        val job = contextJobsite
        acquisitionExecutor.execute {
            val result = runCatching { drafts.capture(pdfUri, type, job?.ge360Id.orEmpty(),
                job?.code.orEmpty(), job?.displayTitle().orEmpty()) }
            result.onSuccess { draft ->
                if (!closed) readDraft(draft)
            }.onFailure { error ->
                runOnUiThread {
                    if (!closed && !isFinishing && !isDestroyed) {
                        setProcessing(false, "Acquisizione non riuscita")
                        Toast.makeText(this, error.message ?: "PDF non acquisito", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /** Worker-only OCR. The durable draft survives closing/recreating the Activity. */
    private fun readDraft(draft: ScanDraftStore.Draft) {
        val report = UniversalScannerEngine.read(File(draft.pdfPath), { closed }) { page, count ->
            runOnUiThread {
                if (!closed && !isFinishing && !isDestroyed) {
                    processing.isIndeterminate = false
                    processing.max = minOf(count, ScanQualityPolicy.MAX_OCR_PAGES).coerceAtLeast(1)
                    processing.progress = page
                    statusLabel.text = "OCR pagina $page di $count"
                }
            }
        }
        runOnUiThread {
            if (!closed && !isFinishing && !isDestroyed) {
                setProcessing(false, report.summary())
                finishOcr(draft, report)
            }
        }
    }

    private fun showDrafts() {
        if (acquisitionBusy || reviewOpen) return
        val rows = drafts.list(contextJobsite?.ge360Id.orEmpty()).filter { draft ->
            if (store.getByGe360Id(draft.id) != null) { drafts.complete(draft); false } else true
        }
        if (rows.isEmpty()) {
            Toast.makeText(this, "Nessuna bozza da verificare", Toast.LENGTH_SHORT).show()
            return
        }
        val format = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY)
        geSearchChoice("Bozze da verificare", rows.map {
            format.format(java.util.Date(it.createdAt)) + " · " +
                it.requestedType.ifBlank { "Automatico" } + " · " + it.jobsiteTitle.ifBlank { "Senza cantiere" }
        }) { index ->
            val draft = rows[index]
            MaterialAlertDialogBuilder(this).setTitle("Bozza non archiviata")
                .setItems(arrayOf("Riprendi lettura OCR", "Apri PDF originale", "Elimina bozza")) { _, action ->
                    when (action) {
                        0 -> { setProcessing(true, "Lettura PDF…"); acquisitionExecutor.execute { readDraft(draft) } }
                        1 -> openPdf(ScannerDocument(pdfPath = draft.pdfPath))
                        2 -> MaterialAlertDialogBuilder(this).setTitle("Eliminare la bozza?")
                            .setMessage("Il PDF non ancora archiviato verrà eliminato.")
                            .setNegativeButton("Annulla", null).setPositiveButton("Elimina") { _, _ ->
                                runCatching { drafts.discard(draft, store.getByGe360Id(draft.id) != null) }
                                    .onFailure { Toast.makeText(this, it.message ?: "Errore", Toast.LENGTH_LONG).show() }
                                loadDocuments()
                            }.show()
                    }
                }.setNegativeButton("Chiudi", null).show()
        }
    }

    private fun finishOcr(draft: ScanDraftStore.Draft, report: ScanQualityPolicy.Report) {
        if (store.getByGe360Id(draft.id) != null) { drafts.complete(draft); loadDocuments(); return }
        // Persist page boundaries with the raw OCR so later edits/restores can repeat classification.
        val ocrText = report.pages.sortedBy { it.index }.joinToString("\n\u000C\n") { it.text }
        val requestedType = draft.requestedType
        val classification = DocumentClassificationEngine.classifyPages(report.pages
            .sortedBy { it.index }.map { it.text })
        val parsed = if (DocumentClassificationEngine.canPrefill(classification, requestedType))
            DocumentParser.parseRecognized(ocrText, classification) else ParsedDocument()
        val reviewRequired = DocumentClassificationEngine.needsExplicitReview(classification, requestedType, report.incomplete)
        val record = ScannerDocument(
            ge360Id = draft.id,
            type = if (classification.state == DocumentClassificationEngine.State.MIXED) "ALTRO"
                else requestedType.ifBlank { classification.type },
            documentDate = parsed.documentDate.orEmpty(),
            documentNumber = parsed.documentNumber.orEmpty(),
            supplier = parsed.supplier.orEmpty(),
            category = parsed.category.orEmpty(),
            taxableAmount = parsed.taxableAmount,
            vatAmount = parsed.vatAmount,
            // On a FIR or a DDT a number is often a weight or a quantity: the amount is confirmed by hand.
            totalAmount = parsed.totalAmount.takeUnless { classification.type in setOf("FIR", "DDT") || requestedType in setOf("FIR", "DDT") },
            confidence = parsed.confidence,
            ocrText = ocrText,
            pdfPath = draft.pdfPath,
            jobsiteId = draft.jobsiteId, jobsiteCode = draft.jobsiteCode, jobsiteTitle = draft.jobsiteTitle
        )
        if (record.jobsiteId.isBlank()) {
            val suggested = parsed.suggestedJob?.lowercase(Locale.ITALY).orEmpty()
            if (suggested.isNotBlank()) {
                jobsiteStore.list().filter {
                    val address = it.address.lowercase(Locale.ITALY).trim()
                    val title = it.displayTitle().lowercase(Locale.ITALY).trim()
                    (address.isNotBlank() && (address in suggested || suggested in address)) ||
                        (title.isNotBlank() && title in suggested)
                }.singleOrNull()?.let { applyJobsite(record, it) }
            }
        }
        val mismatch = if (requestedType.isNotBlank() && classification.type != requestedType)
            "\nTipo selezionato: $requestedType. Nessun campo precompilato da un tipo discordante." else ""
        val printed = parsed.totalAmount?.takeIf { record.totalAmount == null }?.let {
            "\nTotale letto sul PDF: " + euro(it) + ". Se è giusto scrivilo nell'importo." }.orEmpty()
        showReview(record, draft, report.summary() + "\n" + classification.summary() + mismatch + printed,
            classification, reviewRequired)
    }

    private fun showReview(source: ScannerDocument, draft: ScanDraftStore.Draft? = null, quality: String? = null,
                           classification: DocumentClassificationEngine.Decision? = null, reviewRequired: Boolean = false) {
        if (source.id > 0L && ToolWarrantyArchive.isWarrantyReceipt(source)) {
            startActivity(Intent(this, ToolWarrantyActivity::class.java).apply {
                putExtra(ToolWarrantyActivity.EXTRA_DOCUMENT_ID, source.id)
            })
            return
        }
        if (reviewOpen) return
        reviewOpen = true
        archiveLoader.cancel()
        filterLoader.cancel()
        val record = source.copy()
        val reviewClassification = classification ?: source.ocrText.takeIf { it.isNotBlank() }
            ?.let(DocumentClassificationEngine::classify)
        val linkedExpense = record.expenseGe360Id.takeIf { it.isNotBlank() }?.let(financeStore::getByGe360Id)
        val staleExpenseLink = record.expenseGe360Id.isNotBlank() && linkedExpense == null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        fun label(value: String) = TextView(this).apply {
            text = value
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, 0)
        }
        fun field(value: String, hintValue: String = ""): EditText = EditText(this).apply {
            applyGe360Input()
            setText(value)
            hint = hintValue
            isSingleLine = true
        }.also { content.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }

        if (quality != null) {
            content.addView(geSignatureText(quality, GeType.H3, true))
            content.addView(geSignatureText("Testo rilevato non significa dato corretto. Verifica il PDF e correggi i campi.", GeType.BODY_SM))
        }
        content.addView(label("Tipo documento"))
        val types = listOf("FIR", "FATTURA", "DDT", "SCONTRINO", "RICEVUTA", "ALTRO")
        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ScannerActivity, android.R.layout.simple_spinner_dropdown_item, types)
            setSelection(types.indexOf(record.type).takeIf { it >= 0 } ?: types.lastIndex)
        }
        content.addView(typeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        val verifiedType = CheckBox(this).apply {
            text = "Ho verificato il PDF, il tipo e i campi"
            isChecked = false
            visibility = if (reviewRequired) View.VISIBLE else View.GONE
        }
        content.addView(verifiedType)

        val archive = store.list()
        // The VAT number printed on the PDF finds the supplier already known, with the name used until now.
        val known = if (draft == null) null else SupplierIntelligence.suggestions(SupplierIntelligence.profiles(archive),
            record.supplier, SupplierIntelligence.vatCandidates(record.ocrText)).singleOrNull()
        content.addView(label("Fornitore")); val supplier = field(known?.displayName ?: record.supplier)
        val supplierVat = field(record.supplierVat, "Partita IVA fornitore (facoltativa)")
        val verifyVat = CheckBox(this).apply { text = "Ho verificato che questa P.IVA appartiene al fornitore sul PDF" }
        content.addView(verifyVat)
        val supplierChoice = geSecondaryButton("Scegli fornitore già usato") {
            if (typeSpinner.selectedItem.toString() !in setOf("FATTURA","DDT","SCONTRINO","RICEVUTA")) {
                Toast.makeText(this,"Non è un documento di acquisto",Toast.LENGTH_SHORT).show()
            } else {
                val candidates = SupplierIntelligence.vatCandidates(record.ocrText)
                val profiles = SupplierIntelligence.profiles(archive)
                val suggested = SupplierIntelligence.suggestions(profiles,supplier.text.toString(),candidates)
                val options = (suggested + profiles).distinctBy { it.key }
                val labels = candidates.map { "P.IVA OCR da verificare · " + it } +
                    options.map { it.displayName + " · " + (it.vat ?: "identità non verificata") }
                if (labels.isEmpty()) Toast.makeText(this,"Nessun fornitore precedente",Toast.LENGTH_SHORT).show()
                else geSearchChoice("Scegli dopo confronto col PDF",labels) { index ->
                    if (index < candidates.size) supplierVat.setText(candidates[index])
                    else {
                        val choice = options[index-candidates.size]
                        // Historical names define ledger keys. Do not silently rewrite them.
                        if (source.id <= 0) supplier.setText(choice.displayName)
                        supplierVat.setText(choice.vat.orEmpty())
                    }
                    verifyVat.isChecked = false
                }
            }
        }
        content.addView(supplierChoice)
        content.addView(label("Numero documento")); val number = field(record.documentNumber)
        val date = field(record.documentDate)
        content.removeView(date)
        val printedDate = runCatching { LocalDate.parse(record.documentDate) }.getOrNull()
        content.addView(geDateButton("Data: ", printedDate ?: LocalDate.now()) { date.setText(it.toString()) }
            .apply { if (printedDate == null) text = "Scegli la data del documento" })
        content.addView(label("Importo in euro")); val total = field(record.totalAmount?.toString()?.replace('.', ',').orEmpty()).apply {
            val value = text.toString()
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            setText(value)
        }
        val rates = InvoiceSquare.rateChoices
        var vatRate: Int? = if (record.totalAmount != null) null else InvoiceSquare.usualRate(record.copy(supplier = supplier.text.toString()), archive)
        val vatRow = geFilterRow(rates.map { it.first }, rates.first { it.second == vatRate }.first) { choice ->
            vatRate = rates.first { it.first == choice }.second
        }
        vatRow.visibility = if (record.type == "DDT" && linkedExpense == null) View.VISIBLE else View.GONE
        content.addView(vatRow)
        content.addView(label("Categoria Spesa"))
        // Purchase documents are company costs: personal expenses are typed in Spese.
        val categories = (listOf(record.category).filter { it.isNotBlank() } + FinanceStore.BUSINESS_EXPENSE_CATEGORIES).distinct()
        val categorySpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ScannerActivity, android.R.layout.simple_spinner_dropdown_item, categories)
            val idx = categories.indexOf(record.category)
            setSelection(if (idx >= 0) idx else categories.indexOf("Altro"))
        }
        content.addView(categorySpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        content.addView(label("Cantiere"))
        val jobsites = jobsiteStore.list()
        val missingJob = record.jobsiteId.isNotBlank() && jobsites.none { it.ge360Id == record.jobsiteId }
        val fixedLabels = if (missingJob) listOf("Nessun cantiere", "Mantieni collegamento non disponibile")
            else listOf("Nessun cantiere")
        val jobsiteLabels = fixedLabels + jobsites.map { "${it.code} · ${it.displayTitle()}" }
        val jobsiteSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@ScannerActivity, android.R.layout.simple_spinner_dropdown_item, jobsiteLabels)
            val idx = jobsites.indexOfFirst { it.ge360Id == record.jobsiteId }
            setSelection(if (idx >= 0) idx + fixedLabels.size else if (missingJob) 1 else 0)
        }
        content.addView(jobsiteSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        val firChoice = geSecondaryButton("FIR / pesa: scegli numero dal registro") {
            if (typeSpinner.selectedItem.toString() != "FIR") {
                Toast.makeText(this, "Seleziona prima il tipo FIR", Toast.LENGTH_SHORT).show()
            } else {
                val position = jobsiteSpinner.selectedItemPosition
                val jobId = if (position >= fixedLabels.size) jobsites.getOrNull(position - fixedLabels.size)?.ge360Id.orEmpty() else ""
                if (jobId.isBlank()) Toast.makeText(this, "Seleziona prima il cantiere", Toast.LENGTH_SHORT).show()
                else {
                    val candidates = FirStore(this).use { it.forJobsite(jobId) }.filter { it.firNumber.isNotBlank() }
                    if (candidates.isEmpty()) Toast.makeText(this, "Nessun FIR nel cantiere", Toast.LENGTH_SHORT).show()
                    else geSearchChoice("FIR esistente", candidates.map { it.firNumber + " · " + it.issueDate + " · " + it.status }) { index ->
                        number.setText(candidates[index].firNumber)
                    }
                }
            }
        }

        val createExpense = CheckBox(this).apply {
            text = when {
                linkedExpense != null -> "Aggiorna anche la voce Uscita collegata in Spese"
                staleExpenseLink -> "Ricrea la voce Uscita mancante in Spese"
                else -> "Registra il costo nelle Spese aziendali"
            }
            // A new scan goes to Spese by itself; an old document only on request.
            isChecked = if (linkedExpense == null) draft != null && record.type != "ALTRO" else DocumentAuditPolicy.mayUpdateExpense(record.type,record.type,reviewClassification?.type)
            setPadding(0, dp(10), 0, dp(4))
        }
        content.addView(createExpense)
        if (linkedExpense != null && record.type in setOf("FIR","DDT","FATTURA")) createExpense.isEnabled = false
        val expenseHint = geSignatureText("", GeType.BODY_SM)
        content.addView(expenseHint)
        if (linkedExpense == null) {
            var chosenByHand = false
            createExpense.setOnClickListener { chosenByHand = true }
            typeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val type = types[position]
                    if (draft != null && !chosenByHand) createExpense.isChecked = type != "ALTRO"
                    createExpense.text = if (type == "FATTURA") "Già pagata: registrala nelle Spese aziendali" else "Registra il costo nelle Spese aziendali"
                    vatRow.visibility = if (type == "DDT") View.VISIBLE else View.GONE
                    expenseHint.text = when (type) {
                        "FATTURA" -> "Se riguarda DDT già registrati, li controlla e non aggiunge spese. Altrimenti togli la spunta se non è ancora pagata."
                        "DDT" -> "La spesa è di oggi, dal DDT. I prezzi di solito sono senza IVA: scegli l'aliquota. La fattura mensile controllerà soltanto."
                        "FIR" -> "Scrivi il costo dello smaltimento, se c'è. Altrimenti lo completi dopo da Spese."
                        else -> ""
                    }
                }
            }
        }
        if (record.type == "FIR") content.addView(TextView(this).apply {
            text = "♻ Per EER, quantità, trasportatore, destinatario e stato usa il modulo FIR / Smaltimento ruderi. Qui resta archiviato il PDF/scansione."
            textSize = 12f
        })
        if (staleExpenseLink) content.addView(TextView(this).apply {
            text = "⚠ La Spesa precedentemente collegata non esiste più. Puoi ricrearla oppure lasciare la casella vuota per rimuovere il collegamento non valido."
            textSize = 12f
        })
        // Everything that is not needed every day stays one tap away.
        val extra = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listOf<View>(supplierVat, verifyVat).forEach { content.removeView(it); extra.addView(it) }
        extra.addView(firChoice)
        geAdvancedSection(content, extra, false, "Partita IVA e registro FIR")
        fun reveal() { if (extra.visibility != View.VISIBLE) content.getChildAt(content.indexOfChild(extra) - 1).performClick() }
        content.addView(TextView(this).apply {
            text = "Stima riconoscimento campi: ${(record.confidence * 100).toInt()}% · Non è una misura di accuratezza. Controlla il PDF."
            textSize = 12f
        })

        val dialog = GeSheetBuilder(this)
            .setTitle(if (record.id > 0) "Modifica documento" else "Controlla scansione")
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton("Salva", null)
            .setNegativeButton(if (draft == null) "Annulla" else "Tieni bozza") { _, _ ->
                if (draft == null) cleanupUnsavedPdf(record)
            }
            .setNeutralButton("Apri PDF", null)
            .create()
        dialog.setOnCancelListener { if (draft == null) cleanupUnsavedPdf(record) }
        dialog.setOnDismissListener { reviewOpen = false; loadDocuments() }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { openPdf(record) }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (draft != null && store.getByGe360Id(draft.id) != null) {
                    drafts.complete(draft)
                    dialog.dismiss()
                    Toast.makeText(this, "Documento già archiviato", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (draft != null && !File(draft.pdfPath).isFile) {
                    Toast.makeText(this, "PDF della bozza non disponibile: ripeti la scansione", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val chosenType = typeSpinner.selectedItem.toString()
                val typeChanged = chosenType != source.type
                val updating = linkedExpense != null
                if (updating && createExpense.isChecked && !DocumentAuditPolicy.mayUpdateExpense(source.type,chosenType,reviewClassification?.type)) {
                    Toast.makeText(this, "Il documento ha già una spesa: correggila in Spese", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (reviewClassification != null && (draft != null || source.type == "ALTRO" || typeChanged) &&
                    !DocumentClassificationEngine.canArchiveType(reviewClassification, chosenType)) {
                    Toast.makeText(this, "Fascicolo misto: conserva come ALTRO oppure scansiona separatamente", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (draft != null && (reviewRequired || typeChanged) && !verifiedType.isChecked) {
                    verifiedType.visibility = View.VISIBLE
                    verifiedType.error = "Conferma dopo aver verificato il PDF"
                    return@setOnClickListener
                }
                // A credit note or a mixed file is archived, but its amount is not a new cost.
                val register = createExpense.isChecked && !updating &&
                    reviewClassification?.state != DocumentClassificationEngine.State.MIXED && reviewClassification?.creditNote != true
                val parsedDate = date.text.toString().trim()
                if (parsedDate.isNotBlank() && runCatching { LocalDate.parse(parsedDate) }.isFailure) {
                    Toast.makeText(this, "Scegli la data del documento", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (draft != null && chosenType in setOf("DDT","FATTURA")) {
                    // Supplier, number and date are what lets the monthly invoice find its DDT.
                    if (supplier.text.isBlank()) { supplier.error = "Serve per quadrare DDT e fatture"; return@setOnClickListener }
                    if (number.text.isBlank()) { number.error = "Serve per quadrare DDT e fatture"; return@setOnClickListener }
                    if (parsedDate.isBlank()) {
                        Toast.makeText(this, "Scegli la data del documento", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                }
                val rawAmount = total.text.toString().trim()
                val unchangedLegacyAmount = source.id > 0 && rawAmount == source.totalAmount?.toString()?.replace('.', ',')
                    && source.totalAmount?.isFinite() == true && !createExpense.isChecked
                val typed = if(unchangedLegacyAmount) source.totalAmount
                    else MoneyInput.cents(rawAmount)?.let { runCatching { EconomicEngine.euroDouble(it) }.getOrNull() }
                val addedRate = vatRate?.takeIf { chosenType == "DDT" && linkedExpense == null && typed != null && !unchangedLegacyAmount }
                val amount = if (addedRate == null || typed == null) typed
                    else EconomicEngine.cents(typed).let { net -> EconomicEngine.euroDouble(Math.addExact(net, InvoiceSquare.vat(net, addedRate))) }
                if (rawAmount.isNotBlank() && (amount == null || !amount.isFinite())) {
                    total.error = "Importo non leggibile: correggi o lascia vuoto"
                    return@setOnClickListener
                }
                if (createExpense.isChecked && (updating || amount != null) && (amount == null || !amount.isFinite() || amount <= 0.0 ||
                        !runCatching { EconomicEngine.euroDouble(EconomicEngine.cents(amount)) == amount }.getOrDefault(false))) {
                    total.error = "Serve un totale valido per creare/aggiornare la Spesa"
                    return@setOnClickListener
                }
                record.type = chosenType
                if (draft != null && (typeChanged || chosenType in setOf("FIR", "DDT"))) {
                    record.taxableAmount = null
                    record.vatAmount = null
                }
                record.supplier = supplier.text.toString().trim()
                val rawVat = supplierVat.text.toString().trim()
                val newVat = if (rawVat.isBlank()) "" else SupplierIntelligence.vat(rawVat)
                if (newVat == null) {
                    reveal(); supplierVat.error = "Partita IVA italiana non valida"
                    return@setOnClickListener
                }
                if (newVat.isNotBlank() && (record.supplier.isBlank() ||
                    chosenType !in setOf("FATTURA","DDT","SCONTRINO","RICEVUTA"))) {
                    reveal(); supplierVat.error = "Indica il fornitore e un documento di acquisto"
                    return@setOnClickListener
                }
                if (newVat.isNotBlank() && (newVat != source.supplierVat || record.supplier != source.supplier) && !verifyVat.isChecked) {
                    reveal(); verifyVat.error = "Conferma la partita IVA sul PDF"
                    return@setOnClickListener
                }
                record.supplierVat = newVat
                record.documentNumber = number.text.toString().trim()
                record.documentDate = parsedDate
                if (draft != null && SupplierIntelligence.supported(record) &&
                    store.list().any { SupplierIntelligence.possibleDuplicate(record,it) } && !verifiedType.isChecked) {
                    verifiedType.visibility = View.VISIBLE
                    verifiedType.error = "Possibile documento duplicato: controlla l'archivio prima di confermare"
                    return@setOnClickListener
                }
                record.totalAmount = amount
                if (addedRate != null && typed != null && amount != null) {
                    record.taxableAmount = typed
                    record.vatAmount = EconomicEngine.euroDouble(EconomicEngine.cents(amount) - EconomicEngine.cents(typed))
                }
                record.category = categorySpinner.selectedItem.toString()
                val position = jobsiteSpinner.selectedItemPosition
                if (position == 0) clearJobsite(record)
                else if (position >= fixedLabels.size) {
                    val chosen = jobsites.getOrNull(position - fixedLabels.size)
                        ?.let { jobsiteStore.getByGe360Id(it.ge360Id) }
                    if (chosen == null) {
                        Toast.makeText(this, "Cantiere non disponibile: scegli di nuovo", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                    applyJobsite(record, chosen)
                }
                // Position 1 with missingJob preserves the original UUID/code/title.
                if (contextJobsite != null && record.jobsiteId != contextJobsite?.ge360Id) {
                    Toast.makeText(this,"Per cambiare cantiere usa l'archivio generale",Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (source.id > 0) {
                    val markers = financeStore.search(source.ge360Id, FinanceStore.FILTER_ALL).filter {
                        InvoicePaymentLink.refs(it.note).any { ref -> ref.documentId == source.ge360Id }
                    }
                    if (markers.isNotEmpty() && (record.type != source.type || record.supplier != source.supplier ||
                        record.documentNumber != source.documentNumber || record.documentDate != source.documentDate ||
                        record.totalAmount != source.totalAmount || record.jobsiteId != source.jobsiteId)) {
                        Toast.makeText(this, "Scollega prima i pagamenti dalla scheda fattura", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                }
                if (staleExpenseLink && !createExpense.isChecked && DocumentAuditPolicy.mayUpdateExpense(source.type,chosenType,reviewClassification?.type)) {
                    record.expenseGe360Id = ""
                    record.status = ScannerDocument.STATUS_REVIEWED
                }
                var documentSaved = false
                var movementSaved = false
                try {
                store.save(record, reconcileFir = false, expected = source)
                documentSaved = true
                draft?.let { drafts.complete(it) }

                val newInvoice = draft != null && chosenType == "FATTURA" &&
                    reviewClassification?.state != DocumentClassificationEngine.State.MIXED && reviewClassification?.creditNote != true
                val outcome = if (!register && !newInvoice) null
                    else DocumentExpenses.registerAutomatically(applicationContext, record.ge360Id, invoicePaid = register)
                if (linkedExpense != null && createExpense.isChecked && amount != null && amount > 0.0) {
                    val tx = linkedExpense.copy()
                    tx.type = FinanceType.EXPENSE
                    tx.amount = amount
                    tx.category = record.category.ifBlank { "Altro" }
                    tx.note = listOf(record.supplier, record.type, record.documentNumber).filter { it.isNotBlank() }.joinToString(" · ")
                    tx.date = record.documentDate.ifBlank { LocalDate.now().toString() }
                    tx.scope = FinanceScope.BUSINESS
                    tx.jobsiteId = record.jobsiteId
                    tx.jobsiteCode = record.jobsiteCode
                    tx.jobsiteTitle = record.jobsiteTitle
                    financeStore.save(tx)
                    movementSaved = true
                    store.markExpenseCreated(record.id, tx.ge360Id)
                }
                dialog.dismiss()
                loadDocuments()
                Toast.makeText(this, when {
                    outcome != null -> outcome.message
                    movementSaved -> "Documento e spesa salvati"
                    else -> "Documento salvato"
                }, Toast.LENGTH_LONG).show()
                if (record.type == "FIR") offerFirReview(record)
                else if (record.type == "FATTURA" && outcome?.cents == null && outcome?.squared != true) MaterialAlertDialogBuilder(this).setTitle("Fattura archiviata")
                    .setMessage("Non è ancora nelle Spese: controlla importi e pagamento.")
                    .setNegativeButton("Più tardi", null)
                    .setPositiveButton("Apri") { _, _ -> openInvoiceReview(record) }.show()
                else if (record.type == "DDT") MaterialAlertDialogBuilder(this).setTitle("DDT archiviato")
                    .setMessage("Verifica le righe dei materiali prima di un eventuale carico.")
                    .setNegativeButton("Più tardi", null)
                    .setPositiveButton("Verifica materiali") { _, _ -> openDdtReview(record) }.show()
                } catch (error: Exception) {
                    if (documentSaved) {
                        dialog.dismiss()
                        loadDocuments()
                        val message = if (movementSaved) "Spesa registrata, collegamento da riprovare riaprendo il documento."
                            else "Documento archiviato. Da completare in Spese: " + (error.message ?: "controlla i dati")
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    } else Toast.makeText(this, "Documento non salvato: " + (error.message ?: "riprova"), Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }

    private fun cleanupUnsavedPdf(record: ScannerDocument) {
        if (record.id > 0 || record.pdfPath.isBlank()) return
        runCatching { File(record.pdfPath).takeIf { it.exists() }?.delete() }
    }

    private fun showDocumentDetail(record: ScannerDocument) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        fun info(label: String, value: String) {
            body.addView(TextView(this).apply {
                text = "$label · ${value.ifBlank { "—" }}"
                setPadding(0, dp(5), 0, 0)
            })
        }
        val linkedExists = record.expenseGe360Id.isNotBlank() && financeStore.getByGe360Id(record.expenseGe360Id) != null
        val warrantyReceipt = ToolWarrantyArchive.isWarrantyReceipt(record)
        body.addView(TextView(this).apply {
            text = if (warrantyReceipt) record.toolName.ifBlank { "Scontrino garanzia" }
            else record.supplier.ifBlank { record.type }
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
        })
        info("Tipo", if (warrantyReceipt) "Scontrino garanzia" else record.type)
        if (warrantyReceipt) {
            info("Attrezzo", record.toolName)
            if (record.toolType.isNotBlank()) info("Tipo attrezzo", record.toolType)
            info("Garanzia", record.warrantyLabel())
            info("Data acquisto", record.documentDate)
            info("Negozio", record.supplier)
            info("Cartella", ToolWarrantyArchive.ROOT_FOLDER)
        } else {
            info("Numero", record.documentNumber)
            if (record.supplierVat.isNotBlank()) info("P.IVA fornitore",record.supplierVat)
            info("Data", record.documentDate)
            info("Categoria", record.category)
            info("Cantiere", listOf(record.jobsiteCode, record.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · "))
            info("Spese", when {
                linkedExists -> "Movimento collegato"
                record.expenseGe360Id.isNotBlank() -> "Collegamento non valido · Spesa mancante"
                record.status == ScannerDocument.STATUS_NO_EXPENSE -> "Nessun costo proprio"
                else -> "Non registrata"
            })
        }
        info("Totale", record.totalAmount?.let(::euro).orEmpty())
        info("Riconoscimento campi", "${(record.confidence * 100).toInt()}% · stima del parser, non accuratezza OCR")

        if (record.type == "FIR") body.addView(gePrimaryButton("Verifica dati e pesi FIR") { openFirReview(record) })
        if (record.type == "DDT") body.addView(gePrimaryButton("Verifica materiali DDT") { openDdtReview(record) })
        if (record.type == "FATTURA") body.addView(gePrimaryButton("Importi e pagamenti fattura") { openInvoiceReview(record) })
        if (SmartArchivePolicy.fir(record).isNotBlank()) {
            body.addView(geSecondaryButton("Fascicolo FIR: tutti i PDF") {
                selectFolder(SmartArchivePolicy.Filter(type="FIR",fir=SmartArchivePolicy.folder(record)))
                Toast.makeText(this,"Chiudi la scheda per vedere il fascicolo",Toast.LENGTH_SHORT).show()
            })
        }
        if (record.type in setOf("FATTURA","DDT") || record.ddtReconciliation.isNotBlank())
            body.addView(geSecondaryButton("Collegamenti fattura / DDT") {
                startActivity(Intent(this,DocumentReconciliationActivity::class.java)
                    .putExtra(DocumentReconciliationActivity.EXTRA_DOCUMENT_ID,record.ge360Id))
            })
        SupplierIntelligence.key(record)?.let { key ->
            body.addView(geSecondaryButton("Scheda fornitore") {
                startActivity(Intent(this,SupplierDirectoryActivity::class.java).apply {
                    putExtra(SupplierDirectoryActivity.EXTRA_SUPPLIER_KEY,key)
                    contextJobsite?.let { putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,it.ge360Id) }
                })
            })
        }
        body.addView(MaterialButton(this).apply {
            text = "Apri PDF"
            setOnClickListener { openPdf(record) }
        })
        body.addView(MaterialButton(this).apply {
            text = if (warrantyReceipt) "Modifica dati garanzia" else "Modifica / registra in Spese"
            setOnClickListener {
                if (warrantyReceipt) {
                    startActivity(Intent(this@ScannerActivity, ToolWarrantyActivity::class.java).apply {
                        putExtra(ToolWarrantyActivity.EXTRA_DOCUMENT_ID, record.id)
                    })
                } else {
                    showReview(store.get(record.id) ?: record)
                }
            }
        })
        body.addView(MaterialButton(this).apply {
            text = "Elimina documento"
            setOnClickListener { confirmDelete(record) }
        })

        GeSheetBuilder(this)
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Chiudi", null)
            .show()
    }

    private fun confirmDelete(record: ScannerDocument) {
        if (financeStore.search(record.ge360Id, FinanceStore.FILTER_ALL).any {
                InvoicePaymentLink.refs(it.note).any { ref -> ref.documentId == record.ge360Id }
            }) {
            Toast.makeText(this, "Scollega prima i pagamenti dalla scheda fattura", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Elimina documento")
            .setMessage("Eliminare il documento e il PDF locale? L'eventuale movimento Spese collegato non verrà cancellato automaticamente.")
            .setPositiveButton("Elimina") { _, _ ->
                val removed = runCatching {
                    require(financeStore.search(record.ge360Id,FinanceStore.FILTER_ALL).none {
                        InvoicePaymentLink.refs(it.note).any { ref -> ref.documentId == record.ge360Id }
                    }) { "Scollega prima i pagamenti" }
                    store.deleteUnlinked(record)
                }
                if (removed.isFailure) {
                    Toast.makeText(this, removed.exceptionOrNull()?.message ?: "Eliminazione non riuscita", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val cleaned=runCatching { store.removeUnreferencedPdf(record.pdfPath) }.getOrDefault(false)
                if(!cleaned) Toast.makeText(this,"Scheda eliminata; PDF conservato perché condiviso o non eliminabile",Toast.LENGTH_LONG).show()
                if (ToolWarrantyArchive.isWarrantyReceipt(record)) {
                    ToolWarrantyArchive.writeIndex(this, store.list())
                }
                loadDocuments()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun openPdf(record: ScannerDocument) {
        runCatching {
            val file = File(record.pdfPath)
            require(file.exists()) { "PDF non trovato" }
            val uri = FileProvider.getUriForFile(this, "$packageName.scanner.files", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Apri PDF"))
        }.onFailure { Toast.makeText(this, it.message ?: "Impossibile aprire PDF", Toast.LENGTH_LONG).show() }
    }

    private fun applyJobsite(record: ScannerDocument, jobsite: JobsiteRecord) {
        record.jobsiteId = jobsite.ge360Id
        record.jobsiteCode = jobsite.code
        record.jobsiteTitle = jobsite.displayTitle()
    }

    private fun clearJobsite(record: ScannerDocument) {
        record.jobsiteId = ""
        record.jobsiteCode = ""
        record.jobsiteTitle = ""
    }

    private fun resolveRequestedJobsite(): JobsiteRecord? {
        val uuid = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val localId = intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L)
        return JobsiteContextPolicy.resolve(uuid, localId, jobsiteStore::getByGe360Id, jobsiteStore::get)
    }

    private fun openInvoiceReview(record: ScannerDocument) {
        startActivity(Intent(this, InvoiceReviewActivity::class.java).putExtra(InvoiceReviewActivity.EXTRA_DOCUMENT_ID, record.ge360Id))
    }

    private fun openDdtReview(record: ScannerDocument) {
        val target = Intent(Ge360Contracts.ACTION_REVIEW_DDT).setPackage(packageName)
            .putExtra(Ge360Contracts.EXTRA_DDT_DOCUMENT_ID, record.ge360Id)
        if (record.jobsiteId.isNotBlank()) target.putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, record.jobsiteId)
        runCatching { startActivity(target) }.onFailure {
            Toast.makeText(this, "Verifica materiali non disponibile", Toast.LENGTH_LONG).show()
        }
    }

    private fun offerFirReview(record: ScannerDocument) {
        MaterialAlertDialogBuilder(this).setTitle("PDF FIR archiviato")
            .setMessage("Verifica i dati e i pesi prima di aggiornare il registro smaltimenti.")
            .setNegativeButton("Più tardi", null)
            .setPositiveButton("Verifica FIR") { _, _ -> openFirReview(record) }.show()
    }

    private fun openFirReview(record: ScannerDocument) {
        if (record.jobsiteId.isBlank() || record.documentNumber.isBlank()) {
            Toast.makeText(this, "Indica prima cantiere e numero FIR nel documento", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(Intent(this, FirActivity::class.java).apply {
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, record.jobsiteId)
            putExtra(FirActivity.EXTRA_REVIEW_DOCUMENT_ID, record.ge360Id)
        })
    }

    private fun openFirModule() {
        startActivity(Intent(this, FirActivity::class.java).apply {
            contextJobsite?.let {
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, it.ge360Id)
                putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, it.id)
                putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, it.code)
            }
        })
    }

    private fun loadDocuments() {
        if (!::adapter.isInitialized || acquisitionBusy || reviewOpen || closed) return
        archiveSnapshot=null
        filterLoader.cancel()
        adapter.items=emptyList()
        adapter.notifyDataSetChanged()
        moreButton.visibility=View.GONE
        archiveStatus.text="Caricamento archivio…"
        val app=applicationContext
        val scope=contextJobsite?.ge360Id.orEmpty()
        archiveLoader.submit(work={
            val all=DocumentStore(app).use { it.list() }
            val paymentRows=runCatching { FinanceStore(app).use { it.all() } }.getOrNull()
            val ids=all.map { it.ge360Id }.toSet()
            val pending=ScanDraftStore(app).list(scope).count { it.id !in ids }
            SmartArchivePolicy.build(all,paymentRows,scope,pending) { it.pdfPath.isNotBlank() && File(it.pdfPath).isFile }
        }) { result ->
            if (!closed && !acquisitionBusy && !reviewOpen && !isFinishing && !isDestroyed) {
                result.onSuccess {
                    archiveSnapshot=it
                    draftButton.text="Bozze da verificare ("+it.drafts+")"
                    applyArchiveFilter(0)
                }.onFailure {
                    archiveStatus.text="Archivio non disponibile. Riapri o aggiorna dai filtri."
                }
            }
        }
    }

    private fun applyArchiveFilter(delay: Long) {
        if (!::adapter.isInitialized || acquisitionBusy || reviewOpen || closed) return
        val snapshot=archiveSnapshot ?: return
        val query=searchInput.text.toString()
        val filter=archiveFilter
        val limit=archiveLimit
        filterButton.text="Filtri ("+filter.count()+")"
        // Do not display rows from a previous query while new results are loading.
        if (delay>0 || limit==SmartArchivePolicy.PAGE_SIZE) {
            adapter.items=emptyList(); adapter.notifyDataSetChanged()
        }
        moreButton.visibility=View.GONE
        archiveStatus.text="Ricerca…"
        filterLoader.submit(delayMs=delay,work={ SmartArchivePolicy.filter(snapshot,query,filter,limit) }) { result ->
            if (!closed && !acquisitionBusy && !reviewOpen && !isFinishing && !isDestroyed) result.onSuccess { found ->
                adapter.items=found.hits
                adapter.notifyDataSetChanged()
                archiveStatus.text=found.total.toString()+" documenti · "+found.issues+" con segnalazioni · "+
                    "mostrati "+found.hits.size + (if (!snapshot.financeAvailable) " · Spese non verificabili" else "") +
                    (if (snapshot.drafts>0) " · "+snapshot.drafts+" bozze" else "")
                moreButton.visibility=if(found.hits.size<found.total) View.VISIBLE else View.GONE
            }.onFailure {
                adapter.items=emptyList(); adapter.notifyDataSetChanged()
                archiveStatus.text="Ricerca non riuscita. Riprova dai filtri."
            }
        }
    }

    private fun changeArchiveFilter(next: SmartArchivePolicy.Filter) {
        archiveFilter=next; archiveLimit=SmartArchivePolicy.PAGE_SIZE
        filterButton.text="Filtri ("+next.count()+")"
        applyArchiveFilter(0)
    }

    private fun showArchiveFilters() {
        if(acquisitionBusy || reviewOpen) return
        val rows=archiveSnapshot?.entries?.map { it.doc }.orEmpty()
        val actions=listOf("Tipologia: "+(archiveFilter.type ?: "Tutte"),
            "Fornitore / soggetto", "Cantiere", "Mese documento",
            if(archiveFilter.issuesOnly) "Mostra anche documenti senza segnalazioni" else "Solo documenti con segnalazioni",
            "Azzera filtri", "Aggiorna archivio", "Solo FIR: rimuovi fascicolo")
        geSearchChoice("Filtri archivio",actions) { index ->
            when(index){
                0 -> {
                    val types=(listOf("FIR","DDT","FATTURA","SCONTRINO","RICEVUTA","ALTRO")+rows.map{it.type}).distinct()
                    geSearchChoice("Tipologia",listOf("Tutte")+types) { n -> changeArchiveFilter(archiveFilter.copy(type=types.getOrNull(n-1))) }
                }
                1 -> chooseSupplier(rows)
                2 -> chooseSite(rows)
                3 -> {
                    val months=rows.map(SmartArchivePolicy::month).distinct().sortedDescending()
                    geSearchChoice("Mese documento",listOf("Tutti")+months.map{it.ifBlank{"Data assente / non valida"}}) { n ->
                        changeArchiveFilter(archiveFilter.copy(month=months.getOrNull(n-1)))
                    }
                }
                4 -> changeArchiveFilter(archiveFilter.copy(issuesOnly=!archiveFilter.issuesOnly))
                5 -> changeArchiveFilter(SmartArchivePolicy.Filter())
                6 -> loadDocuments()
                7 -> changeArchiveFilter(archiveFilter.copy(fir=null))
            }
        }
    }
    private fun selectFolder(filter: SmartArchivePolicy.Filter) {
        archiveFilter=filter
        searchInput.setText("")
        changeArchiveFilter(filter)
    }
    private fun chooseSupplier(rows: List<ScannerDocument>, folder: Boolean = false) {
        val groups=rows.groupBy(SmartArchivePolicy::supplier).entries.sortedBy { it.value.first().supplier }
        geSearchChoice("Fornitore / soggetto",listOf("Tutti")+groups.map{ g ->
            g.value.first().supplier.ifBlank{"Non indicato"}+" · "+
                (if(g.key.startsWith("vat:")) "P.IVA "+g.key.removePrefix("vat:") else "nome")+
                " · "+g.value.size+" documenti"
        }) { n ->
            val key=groups.getOrNull(n-1)?.key
            if(folder) selectFolder(SmartArchivePolicy.Filter(supplier=key))
            else changeArchiveFilter(archiveFilter.copy(supplier=key))
        }
    }
    private fun chooseSite(rows: List<ScannerDocument>, folder: Boolean = false) {
        if(contextJobsite!=null){ Toast.makeText(this,"Vista del cantiere corrente",Toast.LENGTH_SHORT).show(); return }
        val groups=rows.groupBy{it.jobsiteId}.entries.sortedBy{it.value.first().jobsiteTitle}
        geSearchChoice("Cantiere",listOf("Tutti")+groups.map{g ->
            listOf(g.value.first().jobsiteCode,g.value.first().jobsiteTitle).filter{it.isNotBlank()}.joinToString(" · ")
                .ifBlank{if(g.key.isBlank()) "Senza cantiere" else g.key}+" · "+g.value.size+" documenti"
        }) { n ->
            val key=groups.getOrNull(n-1)?.key
            if(folder) selectFolder(SmartArchivePolicy.Filter(site=key))
            else changeArchiveFilter(archiveFilter.copy(site=key))
        }
    }
    private fun showArchiveFolders() {
        if(acquisitionBusy || reviewOpen) return
        val rows=archiveSnapshot?.entries?.map{it.doc} ?: run {
            Toast.makeText(this,"Archivio in caricamento o non disponibile",Toast.LENGTH_SHORT).show()
            return
        }
        geSearchChoice("Fascicoli virtuali",listOf("Per cantiere","Per fornitore / soggetto","Per numero FIR")) { index ->
            // Change the view only when the user explicitly selects a folder.
            when(index){
                0 -> if(contextJobsite!=null) selectFolder(SmartArchivePolicy.Filter()) else chooseSite(rows,true)
                1 -> chooseSupplier(rows,true)
                2 -> {
                    val groups=rows.filter{SmartArchivePolicy.fir(it).isNotBlank()}.groupBy(SmartArchivePolicy::folder).entries.toList()
                    if(groups.isEmpty()) Toast.makeText(this,"Nessun fascicolo FIR",Toast.LENGTH_SHORT).show()
                    else geSearchChoice("Fascicoli FIR",listOf("Tutti")+groups.map{g ->
                        g.value.first().documentNumber+" · "+g.value.first().jobsiteTitle.ifBlank{"Senza cantiere"}+
                            " · "+g.value.size+" PDF"
                    }) { n -> selectFolder(SmartArchivePolicy.Filter(type="FIR",fir=groups.getOrNull(n-1)?.key)) }
                }
            }
        }
    }

    private fun setProcessing(active: Boolean, message: String) {
        acquisitionBusy = active
        if (active) {
            archiveLoader.cancel(); filterLoader.cancel()
            if (::archiveStatus.isInitialized) archiveStatus.text="Archivio temporaneamente sospeso durante l'acquisizione"
        }
        processing.isIndeterminate = true
        processing.visibility = if (active) View.VISIBLE else View.GONE
        scanButton.isEnabled = !active
        importButton.isEnabled = !active
        draftButton.isEnabled = !active
        statusLabel.text = message
        if (!active && ::adapter.isInitialized && !closed) loadDocuments()
    }

    private fun exportMetadata() {
        if (acquisitionBusy || reviewOpen) return
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "ge360-scanner-metadata.json")
        }, REQ_EXPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_EXPORT || resultCode != Activity.RESULT_OK || data?.data == null) return
        runCatching {
            contentResolver.openOutputStream(data.data!!, "wt")?.bufferedWriter()?.use { it.write(store.exportJson()) }
                ?: error("Destinazione non scrivibile")
        }.onSuccess { Toast.makeText(this, "Metadati Scanner esportati", Toast.LENGTH_SHORT).show() }
            .onFailure { Toast.makeText(this, "Export fallito: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    private inner class DocumentAdapter : BaseAdapter() {
        var items: List<SmartArchivePolicy.Hit> = emptyList()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].entry.doc.id
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val hit=items[position]
            val d = hit.entry.doc
            val card = MaterialCardView(this@ScannerActivity).apply {
                applyGe360Card()
            }
            card.addView(LinearLayout(this@ScannerActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                addView(TextView(this@ScannerActivity).apply {
                    text = if (ToolWarrantyArchive.isWarrantyReceipt(d)) {
                        d.toolName.ifBlank { "Scontrino garanzia" }
                    } else {
                        d.supplier.ifBlank { d.type }
                    }
                    setTypeface(typeface, Typeface.BOLD)
                    textSize = 16f
                })
                addView(TextView(this@ScannerActivity).apply {
                    val total = d.totalAmount?.let(::euro) ?: if (d.type == "FIR") "smaltimento rifiuti" else "totale da verificare"
                    val expense = hit.entry.expense.takeIf { it.isNotBlank() }?.let { " · "+it }.orEmpty()
                    val jobsite = if (d.jobsiteCode.isBlank()) "" else " · ${d.jobsiteCode}"
                    text = if (ToolWarrantyArchive.isWarrantyReceipt(d)) {
                        "${d.warrantyLabel()} · ${d.documentDate.ifBlank { "senza data" }} · $total"
                    } else {
                        listOf(d.type,d.documentNumber,d.documentDate.ifBlank { "senza data" },total).filter{it.isNotBlank()}.joinToString(" · ")+jobsite+expense
                    }
                    textSize = 12f
                    setPadding(0, dp(4), 0, 0)
                })
                if(hit.entry.relation.isNotBlank()) addView(geSignatureText(hit.entry.relation,GeType.BODY_SM))
                if(hit.entry.issues.isNotEmpty()) addView(geSignatureText("Da verificare: "+hit.entry.issues.joinToString(" · "),GeType.BODY_SM))
                if(hit.snippet.isNotBlank()) addView(geSignatureText("OCR: "+hit.snippet,GeType.BODY_SM))
            })
            return LinearLayout(this@ScannerActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                addView(card)
            }
        }
    }

    private fun euro(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_PREFILL_TYPE = "ge360_scanner_prefill_type"
        const val EXTRA_OPEN_DOCUMENT_ID = "ge360_scanner_open_document_uuid"

        /** Avvia la scansione appena la schermata si apre. */
        const val EXTRA_SCAN_NOW = "ge360_scanner_scan_now"

        private const val REQ_EXPORT = 601
    }
}
