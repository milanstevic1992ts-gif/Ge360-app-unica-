package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.app.Activity
import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.result.contract.ActivityResultContracts
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.graphics.drawable.ColorDrawable
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.geHeatDot
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.gePageTitle
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geCompactHeader
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geWorkRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.JarvisContextLink
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.spese.FinanceStore
import java.text.NumberFormat
import java.util.Locale
import it.edilmilan.ge360.preventivi.EstimateDocumentFormatter.customerSummary
import it.edilmilan.ge360.preventivi.EstimateDocumentFormatter.customerItem
import it.edilmilan.ge360.preventivi.EstimateDocumentFormatter.aiPrompt
import it.edilmilan.ge360.core.common.JarvisOperationalCommand
import java.util.UUID

class EstimatesActivity : AppCompatActivity() {
    private lateinit var store: EstimateStore
    private lateinit var clients: ClientStore
    private lateinit var jobsites: JobsiteStore
    private lateinit var finances: FinanceStore
    private lateinit var daily: DailyStore
    private lateinit var search: EditText
    private lateinit var adapter: EstimateAdapter
    private lateinit var statusText: TextView
    private val requestedJobId by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty() }
    private var filter = "Tutti"
    private var archiveRows: List<EstimateArchiveRow> = emptyList()
    private val archiveLoader = GeReadLoader<Pair<List<EstimateArchiveRow>, Map<String, DealBoard.Deal>>>()
    /** Solo gli inviati hanno una temperatura: bozze, accettati e persi non hanno il pallino. */
    private var archiveDeals: Map<String, DealBoard.Deal> = emptyMap()
    private lateinit var archiveEmpty: TextView
    private var archiveReady = false
    private var replaceOnImport = false
    private var pendingEvidenceEstimate = ""
    private var pendingEvidenceEconomics = ""
    private var pendingEvidenceCorrection = ""
    // A speech result belongs only to the live input dialog. Never restore an
    // execution callback after process death or route a transcript to another cart.
    private var voiceResult: ((String) -> Unit)? = null
    private var pendingPdfExport: PreparedEstimatePdf? = null
    private var onGuidePhotos: ((List<android.net.Uri>) -> Unit)? = null
    private val guidePhotos = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { chosen ->
        val callback = onGuidePhotos
        onGuidePhotos = null
        if (chosen.size > 2) toast("Scegli una o due foto") else if (chosen.isNotEmpty()) callback?.invoke(chosen)
    }
    private val pdfExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val prepared = pendingPdfExport
        pendingPdfExport = null
        if (uri != null) {
            if (prepared == null) toast("Esportazione scaduta: riapri il preventivo")
            else runCatching {
                check(EstimatePdfRenderer.hash(prepared.file) == prepared.hash) { "PDF modificato: rigeneralo" }
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    prepared.file.inputStream().use { it.copyTo(out) }
                } ?: error("Destinazione PDF non disponibile")
            }.onSuccess { toast("PDF salvato") }.onFailure { toast(it.message ?: "PDF non salvato") }
        }
    }
    private val estimateSpeechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = voiceResult
        voiceResult = null
        if (callback != null && result.resultCode == Activity.RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (text.isNullOrBlank()) toast("Nessuna dettatura ricevuta: puoi scrivere il lavoro")
            else callback(text)
        }
    }

    private var commandPreview: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = EstimateStore(this)
        clients = ClientStore(this)
        jobsites = JobsiteStore(this)
        finances = FinanceStore(this)
        daily = DailyStore(this)
        if (requestedJobId.isNotBlank() && jobsites.getByGe360Id(requestedJobId) == null) {
            toast("Cantiere non disponibile")
            finish()
            return
        }
        pendingEvidenceEstimate = savedInstanceState?.getString("pending_evidence_estimate").orEmpty()
        pendingEvidenceEconomics = savedInstanceState?.getString("pending_evidence_economics").orEmpty()
        pendingEvidenceCorrection = savedInstanceState?.getString("pending_evidence_correction").orEmpty()
        filter = savedInstanceState?.getString("archive_filter")?.takeIf { it == "Tutti" || it in EstimateStatuses.ALL } ?: "Tutti"
        setContentView(buildScreen())
        search.setText(savedInstanceState?.getString("archive_query").orEmpty())
        if (savedInstanceState?.getBoolean("command_preview_open") == true) toast("Anteprima chiusa. Riapri Jarvis per preparare una nuova bozza.")
        if (savedInstanceState == null) {
            val existingId = intent.getStringExtra(EXTRA_ESTIMATE_ID)?.takeIf { it.isNotBlank() }
            if (existingId != null) {
                store.getByGe360Id(existingId)?.let { current ->
                    if (requestedJobId.isNotBlank() && current.jobsiteId != requestedJobId) {
                        toast("Preventivo non collegato a questo cantiere")
                    } else if (intent.getBooleanExtra(EXTRA_OPEN_PDF, false)) openSavedPdf(current.id)
                    else if (store.isProtected(current)) actions(current) else editItems(current)
                }
            } else if (intent.getBooleanExtra(EXTRA_LUMP_DRAFT, false)) {
                val draft = EstimateRecord(ge360Id = UUID.randomUUID().toString())
                val item = EstimateItem(ge360Id = UUID.randomUUID().toString(), name = "", priceMode = "body")
                val cents = intent.getLongExtra(EXTRA_LUMP_CENTS, -1L)
                val price = cents.takeIf { it >= 0 }?.let {
                    runCatching { EconomicEngine.euroDouble(it) }.getOrNull()
                }
                if (price != null) item.unitPrice = price
                editQuickItem(item, draft, mutableMapOf(), isNew = true, priceMissing = price == null, commandPrice = price) {
                    draft.items.add(item)
                    editHeader(draft)
                }
            } else if (intent.getBooleanExtra(EXTRA_CREATE_NEW, false)) {
                // I nuovi preventivi passano dal flusso semplice; l'archivio non resta sotto.
                newEstimateFromContext()
                finish()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("command_preview_open", commandPreview?.isShowing == true)
        outState.putString("archive_filter", filter)
        outState.putString("archive_query", if (::search.isInitialized) search.text.toString() else "")
        outState.putString("pending_evidence_estimate", pendingEvidenceEstimate)
        outState.putString("pending_evidence_economics", pendingEvidenceEconomics)
        outState.putString("pending_evidence_correction", pendingEvidenceCorrection)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) refresh()
    }

    override fun onStop() {
        archiveLoader.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        voiceResult = null
        pendingPdfExport = null
        archiveLoader.cancel()
        runCatching { store.close() }
        runCatching { clients.close() }
        runCatching { jobsites.close() }
        runCatching { finances.close() }
        runCatching { daily.close() }
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(
            context = this, title = "Preventivi", subtitle = if (requestedJobId.isBlank()) "Cerca, apri, prepara."
                else "Cantiere: " + (jobsites.getByGe360Id(requestedJobId)?.displayTitle() ?: "non disponibile"),
            onBack = { finish() }, trailingLabel = "Dati", onTrailingClick = { dataMenu() }
        ))
        statusText = geSignatureText("Caricamento preventivi…", GeType.BODY_SM)
        root.addView(statusText)
        search = geSearchInput("Cerca cliente, lavoro, numero…").apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderArchive()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(search, lp52())
        root.addView(geFilterRow(listOf("Tutti") + EstimateStatuses.ALL, filter) { selected ->
            filter = selected
            renderArchive()
        })
        adapter = EstimateAdapter()
        archiveEmpty = geSignatureText("Caricamento preventivi…", GeType.H3).apply { gravity = Gravity.CENTER }
        val list = ListView(this).apply {
            divider = null
            dividerHeight = 0
            adapter = this@EstimatesActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                this@EstimatesActivity.adapter.rows.getOrNull(position)?.let { openArchiveRow(it, false) }
            }
            setOnItemLongClickListener { _, _, position, _ ->
                this@EstimatesActivity.adapter.rows.getOrNull(position)?.let { openArchiveRow(it, true) }
                true
            }
        }
        root.addView(android.widget.FrameLayout(this).apply {
            addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(archiveEmpty, android.widget.FrameLayout.LayoutParams(-1, -1))
            list.emptyView = archiveEmpty
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(gePrimaryButton("+ Nuovo preventivo") { newEstimateFromContext() },
            LinearLayout.LayoutParams(-1, dp(GeTouch.COMFORTABLE)))
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(geSecondaryButton("Capitolato") { showStandardCatalog() },
                LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(GeSpace.SM) })
            addView(geSecondaryButton("Prezzario") { showPriceList() },
                LinearLayout.LayoutParams(0, -2, 1f))
        })
        return root
    }

    /** Header-only projection, no financial or item reads while scrolling. */
    private fun refresh() {
        if (!::adapter.isInitialized) return
        val app = applicationContext
        archiveReady = false
        statusText.text = "Aggiornamento preventivi…"
        archiveLoader.submit(work = {
            val reader = EstimateStore(app)
            val rows = try { reader.archiveRows(requestedJobId) } finally { reader.close() }
            rows to ClientFlow.deals(app).orEmpty().associateBy { it.estimateGe360Id }
        }) { result ->
            if (isFinishing || isDestroyed) return@submit
            result.onSuccess {
                archiveRows = it.first
                archiveDeals = it.second
                archiveReady = true
                renderArchive()
            }.onFailure {
                archiveReady = false
                archiveRows = emptyList()
                adapter.rows = emptyList()
                adapter.notifyDataSetChanged()
                statusText.text = "Archivio non disponibile · tocca per riprovare"
                archiveEmpty.text = "Lettura non riuscita"
                statusText.setOnClickListener { refresh() }
            }
        }
    }

    private fun renderArchive() {
        if (!::adapter.isInitialized || !archiveReady) return
        val visible = SmartEstimateArchive.filter(archiveRows, search.text.toString(), filter)
        adapter.rows = visible
        archiveEmpty.text = if (archiveRows.isEmpty()) "Nessun preventivo.\nCrea il primo con + Nuovo preventivo."
            else "Nessun risultato.\nProva un altro filtro."
        statusText.text = "${visible.size} di ${archiveRows.size} preventivi"
        statusText.setOnClickListener(null)
        adapter.notifyDataSetChanged()
    }

    private fun openArchiveRow(row: EstimateArchiveRow, menu: Boolean) {
        runCatching {
            val fresh = store.getByGe360Id(row.uuid) ?: error("Preventivo non disponibile")
            require(fresh.id == row.localId) { "Identità preventivo cambiata" }
            require(requestedJobId.isBlank() || fresh.jobsiteId == requestedJobId) { "Preventivo non più collegato a questo cantiere" }
            if (menu || store.isProtected(fresh)) actions(fresh)
            else editItems(fresh)
        }.onFailure { toast(it.message ?: "Apertura non disponibile"); refresh() }
    }

    private fun actions(r: EstimateRecord) {
        // Sul telefono un elenco di 12 voci non sta in uno schermo: in cima solo
        // le azioni di tutti i giorni, il resto sotto "Altro".
        // In cima, quando il cliente ha detto si': prezzo, lavorazioni, data di inizio e cantiere in una schermata.
        val acceptable = r.status != EstimateStatuses.ACCEPTED && r.status != EstimateStatuses.IN_PROGRESS &&
            r.status != EstimateStatuses.COMPLETED && !store.isProtected(r)
        val main = listOfNotNull(
            if (acceptable) action("✓ Preventivo accettato → cantiere") {
                runCatching {
                    startActivity(Intent().setClassName(packageName, "it.edilmilan.ge360.EstimateAcceptedActivity")
                        .putExtra("it.edilmilan.ge360.extra.ACCEPT_ESTIMATE_ID", r.ge360Id))
                }.onFailure { toast("Schermata di accettazione non disponibile") }
            } else null,
            action("Apri / modifica") { editHeader(r) },
            if (r.clientGe360Id.isBlank()) null else action("Scheda cliente") {
                if (!ClientFlow.openCard(this, r.clientGe360Id, r.ge360Id)) toast("Scheda cliente non disponibile")
            },
            action("Anteprima / PDF") { openSavedPdf(r.id) },
            action("Lavorazioni rapide") { editItems(r) },
            action("Checklist lavori in cantiere") { WorkChecklistActivity.open(this, r.ge360Id) },
            action("Avanza stato (accettato, lavoro iniziato, completato)") { advanceProtectedStatus(r) },
            action("Varianti e versioni collegate") { showIntegrity(r) },
            action("Altro…") { moreActions(r) }
        )
        AlertDialog.Builder(this)
            .setTitle("${r.number} · ${r.clientName.ifBlank { "Senza cliente" }}")
            .setItems(main.map { it.first }.toTypedArray()) { _, i -> main[i].second() }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun moreActions(r: EstimateRecord) {
        val more = listOf(
            action("Economia cantiere") { economics(r) },
            action("Calcola acconto e saldo") { estimateSettlement(r) },
            action("Varianti di metratura") { showMetricVariants(r.ge360Id) },
            action("Duplica") { store.duplicate(r); refresh(); toast("Preventivo duplicato") },
            action("Prompt IA") { textDialog("Prompt preventivo", aiPrompt(r)) },
            action("Chiedi a Jarvis") { JarvisContextLink.open(this, JarvisContextLink.Kind.ESTIMATE, r.ge360Id) },
            action("Elimina preventivo") { deleteConfirm(r) }
        )
        AlertDialog.Builder(this)
            .setTitle("Altro · ${r.number}")
            .setItems(more.map { it.first }.toTypedArray()) { _, i -> more[i].second() }
            .setNegativeButton("Indietro") { _, _ -> actions(r) }
            .show()
    }

    private fun action(label: String, run: () -> Unit): Pair<String, () -> Unit> = label to run

    /** Read-only economic comparison. Only technical acknowledgment is writable. */
    private fun showMetricVariants(estimateGe360Id: String) {
        val variants = store.metricVariants(estimateGe360Id)
        if (variants.isEmpty()) {
            textDialog("Varianti di metratura", "Nessuna variante proposta. " +
                "Dal Rilievo seleziona una nuova revisione della stessa superficie.")
            return
        }
        val economicsRows = store.metricVariantEconomics(estimateGe360Id)
        val economics = economicsRows.associateBy { it.variantGe360Id }
        val allCorrections = store.agreementCorrections(estimateGe360Id)
        val recorded = economicsRows.filter {
            it.status == MetricVariantEconomicsV4.STATUS_EVIDENCE_RECORDED
        }.map { econ ->
            MetricAgreementRevisionChainV6.effectiveSignedAmount(
                econ, allCorrections.filter { it.economicsGe360Id == econ.ge360Id }
            )
        }
        val proposed = economicsRows.filter {
            it.status == MetricVariantEconomicsV4.STATUS_PROPOSED
        }
        fun euro(value: Double) = String.format(Locale.ITALY, "%+.2f €", value)
        val overview = "ACCORDI ESTERNI ANNOTATI (NON CONTABILIZZATI)\n" +
            "Extra: " + euro(recorded.filter { it > 0 }.sum()) +
            " · riduzioni: " + euro(recorded.filter { it < 0 }.sum()) + "\n" +
            "Saldo indicativo accordi annotati (rettifiche una sola volta): " +
            euro(recorded.sum()) + "\n" +
            "Proposte in attesa di accordo: ${proposed.size}" +
            "\nQuesti importi NON sono inclusi nel preventivo, SAL o fatturazione."
        val labels = variants.map { v ->
            val linked = economics[v.ge360Id]
            v.workCode + " · " + v.status + " · " +
                String.format(Locale.ITALY, "%+.2f m²", v.deltaQuantityM2()) +
                (linked?.let {
                    " · " + it.status + " " +
                        String.format(Locale.ITALY, "%+.2f €", it.proposedSignedAmountEuro)
                } ?: " · senza proposta economica")
        }
        AlertDialog.Builder(this).setTitle("Varianti · preventivo invariato")
            .setItems(labels.toTypedArray()) { _, position ->
                reviewMetricVariant(estimateGe360Id, variants[position])
            }
            .setNeutralButton("RIEPILOGO") { _, _ ->
                val events = store.metricVariantEvents(estimateGe360Id)
                val history = events.joinToString("\n\n") { event ->
                    event.action + " · " + event.variantGe360Id.take(8) + "\n" +
                        event.reason
                }.ifBlank { "Nessun evento" }
                val correctionEvents = store.agreementCorrectionEvents(estimateGe360Id)
                    .joinToString("\n\n") { event ->
                        event.action + " · " + event.correctionGe360Id.take(8) +
                            " · " + String.format(Locale.ITALY, "%+.2f €",
                                event.signedAmountEuro) + "\n" + event.reason
                    }.ifBlank { "Nessuna rettifica" }
                val commercialEvents = store.metricVariantEconomicEvents(estimateGe360Id)
                    .joinToString("\n\n") { event ->
                        event.action + " · " + event.economicsGe360Id.take(8) +
                            " · " + String.format(Locale.ITALY, "%+.2f €",
                                event.signedAmountEuro) +
                            (if (event.evidenceReference.isNotBlank())
                                " · " + event.evidenceReference else "") +
                            "\n" + event.reason
                    }.ifBlank { "Nessun evento" }
                textDialog("Riepilogo varianti e accordi",
                    overview + "\n\nSTORICO TECNICO\n" + history +
                        "\n\nSTORICO ECONOMICO\n" + commercialEvents +
                        "\n\nRETTIFICHE\n" + correctionEvents)
            }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun reviewMetricVariant(
        estimateGe360Id: String, variant: MetricVariantV3
    ) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        box.addView(TextView(this).apply {
            text = "Stato: ${variant.status}\n" +
                "Lavorazione: ${variant.workCode} · ${variant.surface}\n" +
                "Quantità originale: " +
                String.format(Locale.ITALY, "%.2f m²", variant.previousQuantityM2) + "\n" +
                "Quantità proposta: " +
                String.format(Locale.ITALY, "%.2f m²", variant.proposedQuantityM2) + "\n" +
                "Differenza: " +
                String.format(Locale.ITALY, "%+.2f m²", variant.deltaQuantityM2()) + "\n" +
                "Prezzo storico: " +
                String.format(Locale.ITALY, "%.2f €/m²", variant.priorUnitPrice) + "\n" +
                "Impatto INDICATIVO: " +
                String.format(Locale.ITALY, "%+.2f €", variant.referenceDeltaEuro()) + "\n" +
                "Motivo proposta: ${variant.reason}\n\n" +
                "La verifica tecnica NON approva corrispettivi e non modifica " +
                "le somme del preventivo, nemmeno se già accettato."
            textSize = 14f
        })
        if (variant.status == MetricVariantV3.STATUS_TECH_REVIEWED) {
            box.addView(TextView(this).apply {
                text = "Verifica tecnica già registrata: " + variant.reviewReason
            })
            GeSheetBuilder(this).setTitle("Variante già verificata")
                .setView(ScrollView(this).apply { addView(box) })
                .setPositiveButton("APRI ECONOMIA") { _, _ ->
                    openMetricVariantEconomics(estimateGe360Id, variant)
                }
                .setNegativeButton("Chiudi", null).show()
            return
        }
        val note = EditText(this).apply {
            hint = "Esito della verifica tecnica e motivo (almeno 8 caratteri)"
            minLines = 3
        }
        val confirm = CheckBox(this).apply {
            text = "Ho controllato le nuove quantità. " +
                "Confermo solo la verifica tecnica, NON l'importo economico."
        }
        box.addView(note)
        box.addView(confirm)
        val dialog = GeSheetBuilder(this)
            .setTitle("Verifica tecnica variante")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Annulla", null)
            .setPositiveButton("CONFERMA VERIFICA", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    require(confirm.isChecked) { "Selezionare la conferma esplicita" }
                    store.reviewMetricVariant(estimateGe360Id,
                        variant.ge360Id, note.text.toString().trim())
                }.onSuccess {
                    dialog.dismiss()
                    toast("Verifica tecnica registrata; nessuna modifica agli importi")
                    showMetricVariants(estimateGe360Id)
                }.onFailure { toast(it.message ?: "Verifica non salvata") }
            }
        }
        dialog.show()
    }

    /** Commercial proposal and manual customer-evidence entry: separate from the quote. */
    private fun openMetricVariantEconomics(
        estimateGe360Id: String, variant: MetricVariantV3
    ) {
        val existing = store.metricVariantEconomics(estimateGe360Id)
            .singleOrNull { it.variantGe360Id == variant.ge360Id }
        if (existing != null) {
            showMetricVariantEconomics(estimateGe360Id, existing)
            return
        }
        if (variant.status != MetricVariantV3.STATUS_TECH_REVIEWED) {
            toast("Serve prima la verifica tecnica delle quantità")
            return
        }
        val quote = store.getByGe360Id(estimateGe360Id) ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(12))
        }
        box.addView(TextView(this).apply {
            text = "Lavorazione: ${variant.workCode}\n" +
                "Variazione: " +
                String.format(Locale.ITALY, "%+.2f m²", variant.deltaQuantityM2()) +
                "\nTipo: " +
                (if (variant.deltaQuantityM2() > 0) "LAVORO AGGIUNTIVO" else "RIDUZIONE") +
                "\nPrezzo storico (solo riferimento): " +
                String.format(Locale.ITALY, "%.2f €/m²", variant.priorUnitPrice) +
                "\nImporto indicativo con prezzo storico: " +
                String.format(Locale.ITALY, "%+.2f €", variant.referenceDeltaEuro()) +
                "\n\nIl prezzo concordabile può essere diverso da quello storico. " +
                "Non viene aggiornato il totale del preventivo."
            textSize = 14f
        })
        val modes = listOf(
            "Prezzo €/m²" to MetricVariantEconomicsV4.MODE_UNIT,
            "Importo a corpo €" to MetricVariantEconomicsV4.MODE_LUMP_SUM
        )
        val mode = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity,
                android.R.layout.simple_spinner_dropdown_item, modes.map { it.first })
        }
        val price = EditText(this).apply {
            hint = "Prezzo unitario o importo a corpo, positivo €"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            isSingleLine = true
        }
        val reason = EditText(this).apply {
            hint = "Motivo e contenuto della proposta economica"
            minLines = 2
        }
        val confirm = CheckBox(this).apply {
            text = "Confermo che si tratta solo di una proposta economica: " +
                "nessun pagamento, addebito o modifica al preventivo originale."
        }
        box.addView(mode)
        box.addView(price)
        box.addView(reason)
        box.addView(confirm)
        val dialog = GeSheetBuilder(this)
            .setTitle("Nuova proposta economica variante")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Annulla", null)
            .setPositiveButton("REGISTRA PROPOSTA", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    require(confirm.isChecked) { "Confermare espressamente la proposta" }
                    val value = parseAmount(price.text.toString())
                    store.proposeMetricVariantEconomics(
                        estimateGe360Id, variant.ge360Id, quote.updatedAt,
                        modes[mode.selectedItemPosition].second, value,
                        reason.text.toString().trim()
                    )
                }.onSuccess {
                    dialog.dismiss()
                    toast("Proposta economica registrata separatamente dal preventivo")
                    showMetricVariantEconomics(estimateGe360Id, it)
                }.onFailure { toast(it.message ?: "Proposta non registrata") }
            }
        }
        dialog.show()
    }

    private fun pickAgreementEvidence(quoteId: String, economicId: String,
        correctionId: String = ""
    ) {
        pendingEvidenceEstimate = quoteId
        pendingEvidenceEconomics = economicId
        pendingEvidenceCorrection = correctionId
        val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                "application/pdf", "image/jpeg", "image/png"
            ))
        }
        startActivityForResult(picker, REQ_EVIDENCE_FILE)
    }

    private fun addAgreementFiles(
        box: LinearLayout, quoteId: String,
        economicId: String, correctionId: String
    ) {
        val files = store.agreementAttachments(quoteId).filter {
            it.economicsGe360Id == economicId &&
                it.correctionGe360Id == correctionId
        }
        box.addView(TextView(this).apply {
            text = "PROVE DOCUMENTALI: ${files.size} copie locali (PDF, JPG, PNG)"
            textSize = 12f
        })
        files.forEach { attachment ->
            box.addView(MaterialButton(this).apply {
                text = "APRI · " + attachment.fileName.take(45)
                setOnClickListener {
                    runCatching {
                        val uri = MetricAgreementFilesV5.contentUri(
                            this@EstimatesActivity, attachment
                        )
                        startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, attachment.mimeType)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        })
                    }.onFailure { toast(it.message ?: "Documento non disponibile") }
                }
            })
        }
        box.addView(MaterialButton(this).apply {
            text = "+ ALLEGA PDF / FOTO ACCORDO"
            setOnClickListener { pickAgreementEvidence(quoteId, economicId, correctionId) }
        })
        box.addView(TextView(this).apply {
            text = "Le prove sono copie private con SHA-256. Allegarle non equivale " +
                "alla firma o all'accettazione dell'accordo."
            textSize = 12f
        })
    }

    private fun showMetricVariantEconomics(
        estimateGe360Id: String, economics: MetricVariantEconomicsV4
    ) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(12))
        }
        box.addView(TextView(this).apply {
            text = "Stato: ${economics.status}\n" +
                "Categoria: " + (if (economics.kind == MetricVariantEconomicsV4.KIND_EXTRA)
                    "LAVORO AGGIUNTIVO" else "RIDUZIONE") + "\n" +
                "Differenza: " +
                String.format(Locale.ITALY, "%+.2f m²", economics.deltaM2) + "\n" +
                "Importo ${if (economics.status == MetricVariantEconomicsV4.STATUS_PROPOSED)
                    "proposto" else "con accordo annotato"}: " +
                String.format(Locale.ITALY, "%+.2f €", economics.proposedSignedAmountEuro) +
                "\nMotivo: ${economics.proposalReason}" +
                (if (economics.externalAgreementReference.isNotBlank())
                    "\nRiferimento esterno: ${economics.externalAgreementReference}" +
                        "\nData accordo: ${economics.externalAgreementDate}" +
                        "\nAnnotazione: ${economics.evidenceNote}"
                else "") +
                "\n\nQuesta scheda NON modifica il totale del preventivo, " +
                "non è una firma e non genera fatture."
            textSize = 14f
        })
        addAgreementFiles(box, estimateGe360Id, economics.ge360Id, "")
        if (economics.status == MetricVariantEconomicsV4.STATUS_EVIDENCE_RECORDED) {
            val corrections = MetricAgreementRevisionChainV6.ordered(
                economics, store.agreementCorrections(estimateGe360Id).filter {
                    it.economicsGe360Id == economics.ge360Id
                }
            )
            val latest = corrections.lastOrNull()
            val effective = MetricAgreementRevisionChainV6.effectiveSignedAmount(
                economics, corrections
            )
            box.addView(TextView(this).apply {
                text = "\nImporto annotato attuale: " +
                    String.format(Locale.ITALY, "%+.2f €", effective) +
                    "\nStorico rettifiche: ${corrections.size}\n" +
                    corrections.mapIndexed { index, row ->
                        "${index + 1}. ${row.status}: " +
                            String.format(Locale.ITALY, "%+.2f → %+.2f €",
                                row.priorSignedAmountEuro, row.correctedSignedAmountEuro)
                    }.joinToString("\n")
                textSize = 14f
            })
            GeSheetBuilder(this).setTitle("Accordo esterno annotato")
                .setView(ScrollView(this).apply { addView(box) })
                .setPositiveButton(if (latest?.status == MetricAgreementCorrectionV5.STATUS_PROPOSED)
                    "APRI PROPOSTA" else "NUOVA RETTIFICA") { _, _ ->
                    if (latest?.status == MetricAgreementCorrectionV5.STATUS_PROPOSED) {
                        showAgreementCorrection(estimateGe360Id, economics, latest)
                    } else {
                        proposeAgreementCorrection(estimateGe360Id, economics)
                    }
                }
                .setNegativeButton("Chiudi", null).show()
            return
        }
        val reference = EditText(this).apply {
            hint = "Riferimento documentale esterno: email, protocollo, file"
            isSingleLine = true
        }
        val date = EditText(this).apply {
            hint = "Data dell'accordo YYYY-MM-DD"
            setText(java.time.LocalDate.now().toString())
            isSingleLine = true
        }
        val note = EditText(this).apply {
            hint = "Dove si trova la prova e come è stata verificata"
            minLines = 2
        }
        val confirm = CheckBox(this).apply {
            text = "Ho effettivamente controllato un accordo esterno con il cliente, " +
                "riferito a questo preciso importo. Sto annotando un'evidenza, " +
                "non generando firma, fattura o pagamento."
        }
        box.addView(reference)
        box.addView(date)
        box.addView(note)
        box.addView(confirm)
        val dialog = GeSheetBuilder(this)
            .setTitle("Annota accordo esterno")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Annulla", null)
            .setPositiveButton("CONFERMA ANNOTAZIONE", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    store.attestMetricVariantAgreement(
                        estimateGe360Id, economics.ge360Id,
                        reference.text.toString(), date.text.toString(),
                        note.text.toString(), confirm.isChecked
                    )
                }.onSuccess {
                    dialog.dismiss()
                    toast("Accordo esterno annotato: nessuna modifica a preventivo e contabilità")
                    showMetricVariantEconomics(estimateGe360Id, it)
                }.onFailure { toast(it.message ?: "Accordo non annotato") }
            }
        }
        dialog.show()
    }

    /** A correction changes the *effective preview*, never historical agreement rows. */
    private fun proposeAgreementCorrection(
        quoteId: String, economics: MetricVariantEconomicsV4
    ) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(12))
        }
        root.addView(TextView(this).apply {
            text = "Accordo precedente: " +
                String.format(Locale.ITALY, "%+.2f €",
                    MetricAgreementRevisionChainV6.effectiveSignedAmount(
                        economics, store.agreementCorrections(quoteId).filter {
                            it.economicsGe360Id == economics.ge360Id
                        }
                    )) +
                "\nLa nuova cifra deve mantenere il segno: un extra resta extra, " +
                "una riduzione resta riduzione. Se devi cambiare tipologia " +
                "occorre un nuovo iter contrattuale, non una rettifica."
            textSize = 14f
        })
        val amount = amountField(
            MetricAgreementRevisionChainV6.effectiveSignedAmount(
                economics, store.agreementCorrections(quoteId).filter {
                    it.economicsGe360Id == economics.ge360Id
                }
            ), "Nuovo importo complessivo con segno €", signed = true
        )
        val reason = EditText(this).apply {
            hint = "Motivo della rettifica (obbligatorio)"
            minLines = 2
        }
        val confirm = CheckBox(this).apply {
            text = "Confermo: salvo una PROPOSTA di rettifica, non sostituisco " +
                "la prova originale e non modifico contabilità, SAL o preventivo."
        }
        root.addView(amount)
        root.addView(reason)
        root.addView(confirm)
        val dialog = GeSheetBuilder(this)
            .setTitle("Proponi rettifica economica")
            .setView(ScrollView(this).apply { addView(root) })
            .setNegativeButton("Annulla", null)
            .setPositiveButton("SALVA RETTIFICA", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    require(confirm.isChecked) { "Conferma obbligatoria" }
                    store.proposeAgreementCorrection(
                        quoteId, economics.ge360Id,
                        parseAmount(amount.text.toString()),
                        reason.text.toString().trim()
                    )
                }.onSuccess {
                    dialog.dismiss()
                    toast("Rettifica proposta, importo precedente conservato")
                    showAgreementCorrection(quoteId, economics, it)
                }.onFailure { toast(it.message ?: "Rettifica non consentita") }
            }
        }
        dialog.show()
    }

    private fun showAgreementCorrection(
        quoteId: String,
        economic: MetricVariantEconomicsV4,
        correction: MetricAgreementCorrectionV5
    ) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(12))
        }
        root.addView(TextView(this).apply {
            text = "STATO: ${correction.status}\n" +
                "Importo precedente annotato: " + String.format(Locale.ITALY, "%+.2f €",
                    correction.priorSignedAmountEuro) + "\n" +
                "Importo rettificato: " + String.format(Locale.ITALY, "%+.2f €",
                    correction.correctedSignedAmountEuro) + "\n" +
                "Variazione rispetto all'importo precedente: " +
                String.format(Locale.ITALY, "%+.2f €", correction.adjustmentEuro()) +
                "\nMotivo: ${correction.reason}\n" +
                (if (correction.status == MetricAgreementCorrectionV5.STATUS_ATTESTED)
                    "\nRiferimento: ${correction.agreementReference}\n" +
                        "Data: ${correction.agreementDateIso}\n" +
                        "Verifica: ${correction.evidenceNote}\n"
                else "Rettifica ancora NON attestata: vale l'accordo precedente.\n") +
                "\nNessuna somma verrà modificata nel preventivo o nella contabilità."
            textSize = 14f
        })
        addAgreementFiles(root, quoteId, economic.ge360Id, correction.ge360Id)
        if (correction.status == MetricAgreementCorrectionV5.STATUS_ATTESTED) {
            GeSheetBuilder(this).setTitle("Rettifica annotata")
                .setView(ScrollView(this).apply { addView(root) })
                .setPositiveButton("NUOVA RETTIFICA") { _, _ ->
                    proposeAgreementCorrection(quoteId, economic)
                }
                .setNegativeButton("Chiudi", null).show()
            return
        }
        val reference = EditText(this).apply {
            hint = "Riferimento documento della rettifica"
            isSingleLine = true
        }
        val date = EditText(this).apply {
            hint = "Data dell'accordo rettificato yyyy-MM-dd"
            setText(java.time.LocalDate.now().toString())
            isSingleLine = true
        }
        val note = EditText(this).apply {
            hint = "Come è stata verificata l'approvazione della rettifica?"
            minLines = 2
        }
        val confirm = CheckBox(this).apply {
            text = "Ho controllato un nuovo accordo esterno e allegato il PDF " +
                "o la foto corrispondente. Annoto solo la prova, non genero " +
                "firma digitale, credito, SAL o fattura."
        }
        root.addView(reference)
        root.addView(date)
        root.addView(note)
        root.addView(confirm)
        val dialog = GeSheetBuilder(this).setTitle("Annota accordo rettificato")
            .setView(ScrollView(this).apply { addView(root) })
            .setNegativeButton("Annulla", null)
            .setPositiveButton("CONFERMA RETTIFICA", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    store.attestAgreementCorrection(
                        quoteId, correction.ge360Id,
                        reference.text.toString(), date.text.toString(),
                        note.text.toString(), confirm.isChecked
                    )
                }.onSuccess {
                    dialog.dismiss()
                    toast("Nuovo accordo annotato. Originale mantenuto nello storico.")
                    showAgreementCorrection(quoteId, economic, it)
                }.onFailure { toast(it.message ?: "Annotazione non consentita") }
            }
        }
        dialog.show()
    }

    /** Nuovo preventivo: cliente, lavori e riepilogo nel flusso semplice, anche da un cantiere. */
    private fun newEstimateFromContext() {
        startActivity(SimpleEstimateActivity.newIntent(this, jobsiteId = requestedJobId))
    }

    private fun editHeader(source: EstimateRecord) {
        if (source.id > 0 && store.isProtected(store.get(source.id) ?: return)) {
            showIntegrity(source)
            return
        }
        val r = source.copy(items = source.items.map { it.copy() }.toMutableList())
        val clientRows = clients.search()
        val allJobs = jobsites.list()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(8))
        }
        fun label(t: String) = TextView(this).apply {
            text = t
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, 0)
        }
        fun input(value: String, hintText: String, lines: Int = 1) = EditText(this).apply {
            setText(value)
            hint = hintText
            if (lines == 1) isSingleLine = true else { minLines = lines; gravity = Gravity.TOP }
        }

        box.addView(label("Cliente GE360"))
        val clientSpin = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item,
                mutableListOf("Nessun cliente").apply { addAll(clientRows.map { it.fullName() }) })
            setSelection(clientRows.indexOfFirst { it.id == r.clientId }.let { if (it >= 0) it + 1 else 0 })
        }
        box.addView(clientSpin, lp52())

        box.addView(label("Cantiere GE360"))
        val jobSpin = Spinner(this)
        var visibleJobs: List<JobsiteRecord> = emptyList()
        fun loadJobs(keep: String = r.jobsiteId) {
            val c = clientRows.getOrNull(clientSpin.selectedItemPosition - 1)
            visibleJobs = if (c == null) allJobs else allJobs.filter { it.clientId == c.id || it.clientGe360Id == c.ge360Id }
            jobSpin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item,
                mutableListOf("Nessun cantiere").apply { addAll(visibleJobs.map { "${it.code} · ${it.displayTitle()}" }) })
            val index = visibleJobs.indexOfFirst { it.ge360Id == keep }
            jobSpin.setSelection(if (index >= 0) index + 1 else 0)
        }
        loadJobs()
        box.addView(jobSpin, lp52())

        // Nome, cognome, via e piano: facoltativi, finiscono nel PDF.
        val linkedClient = clientRows.firstOrNull {
            (r.clientGe360Id.isNotBlank() && it.ge360Id == r.clientGe360Id) || (r.clientId > 0 && it.id == r.clientId)
        }
        val (initialFirst, initialLast) = EstimateParty.initialNames(r, linkedClient)
        val firstName = input(initialFirst, "Nome").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val lastName = input(initialLast, "Cognome").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val workAddress = input(r.workAddress.ifBlank {
            allJobs.firstOrNull { it.ge360Id == r.jobsiteId }?.address?.trim().orEmpty()
        }, "Via e numero civico").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        val workFloor = input(r.workFloor, "Piano / interno")
        box.addView(label("Nome e cognome (facoltativi)"))
        box.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(firstName, LinearLayout.LayoutParams(0, dp(52), 1f))
            addView(lastName, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginStart = dp(8) })
        }, lp52())
        box.addView(label("Luogo dei lavori (facoltativo)"))
        box.addView(workAddress, lp52())
        box.addView(workFloor, lp52())

        var shownClient = clientSpin.selectedItemPosition
        clientSpin.onItemSelectedListener = Selected {
            val keep = visibleJobs.getOrNull(jobSpin.selectedItemPosition - 1)?.ge360Id ?: r.jobsiteId
            loadJobs(keep)
            // Solo quando si sceglie davvero un altro cliente, non all'apertura.
            if (clientSpin.selectedItemPosition != shownClient) {
                shownClient = clientSpin.selectedItemPosition
                clientRows.getOrNull(shownClient - 1)?.let { c ->
                    firstName.setText(c.firstName.trim())
                    lastName.setText(c.lastName.trim())
                    if (workAddress.text.isBlank()) workAddress.setText(c.address.trim())
                }
            }
        }

        val title = input(r.title, "Titolo preventivo")
        val workSpin = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, WORK_TYPES_UI)
            setSelection(WORK_TYPES_UI.indexOf(r.workType).let { if (it >= 0) it else 0 })
        }
        val statusSpin = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, EstimateStatuses.ALL)
            setSelection(EstimateStatuses.ALL.indexOf(r.status).coerceAtLeast(0))
        }
        val docValues = listOf("Provvisorio", "Definitivo", "Variante", "Extra")
        val docSpin = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, docValues)
            setSelection(docValues.indexOf(r.documentType).coerceAtLeast(0))
        }
        val validity = input(r.validityDays.toString(), "Validità giorni").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val description = input(r.generalDescription, "Descrizione generale dell'intervento", 3)
        val materials = input(r.materialsIncluded, "Marca, prodotto e utilizzo dei materiali inclusi", 2)
        val clientMaterials = input(r.materialsClient, "Materiali a carico cliente", 2)
        val exclusions = input(r.exclusions, "Esclusioni", 2)
        val notes = input(r.finalNotes, "Note finali e documentazione concordata", 2)
        box.addView(label("Titolo"))
        box.addView(title, lp52())
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        box.addView(MaterialButton(this).apply {
            text = "Dati e opzioni avanzate"
            setOnClickListener {
                details.visibility = if (details.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }, lp52())
        listOf(
            "Tipo lavoro" to workSpin, "Stato" to statusSpin, "Tipo documento" to docSpin,
            "Validità" to validity, "Descrizione generale" to description, "Materiali inclusi" to materials,
            "Materiali cliente" to clientMaterials, "Esclusioni" to exclusions, "Note" to notes
        ).forEach { (l, v) ->
            details.addView(label(l))
            details.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, if (v is EditText && v.minLines > 1) dp(88) else dp(52)))
        }
        box.addView(details)

        fun collect() {
            val c = clientRows.getOrNull(clientSpin.selectedItemPosition - 1)
            val j = visibleJobs.getOrNull(jobSpin.selectedItemPosition - 1)
            r.clientId = c?.id ?: 0
            r.clientGe360Id = c?.ge360Id.orEmpty()
            if (c != null) r.clientName = c.fullName()
            r.jobsiteId = j?.ge360Id.orEmpty()
            r.jobsiteCode = j?.code.orEmpty()
            r.jobsiteTitle = j?.displayTitle().orEmpty()
            if (c == null && j != null) r.clientName = j.clientName
            r.clientFirstName = firstName.text.toString().trim()
            r.clientLastName = lastName.text.toString().trim()
            r.workAddress = workAddress.text.toString().trim()
            r.workFloor = workFloor.text.toString().trim()
            EstimateParty.syncClientName(r, clearWhenEmpty = false)
            r.title = title.text.toString().trim()
            if (r.workType in WORK_TYPES_UI || r.id == 0L || workSpin.selectedItemPosition != 0) r.workType = workSpin.selectedItem.toString()
            r.status = statusSpin.selectedItem.toString()
            r.documentType = docSpin.selectedItem.toString()
            r.validityDays = validity.text.toString().toIntOrNull()?.coerceIn(1, 365) ?: 30
            r.generalDescription = description.text.toString().trim()
            r.materialsIncluded = materials.text.toString().trim()
            r.materialsClient = clientMaterials.text.toString().trim()
            r.exclusions = exclusions.text.toString().trim()
            r.finalNotes = notes.text.toString().trim()
        }

        val dialog = GeSheetBuilder(this)
            .setTitle(if (r.id > 0) "Modifica ${r.number}" else "Nuovo preventivo")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton(if (r.id == 0L) "Aggiungi lavorazioni" else "Salva", null)
            .setNeutralButton(if (r.id == 0L) "Salva bozza" else "Lavorazioni rapide", null)
            .setNegativeButton("Annulla", null)
            .create()
        dialog.setOnShowListener {
            fun saveHeader() {
                runCatching { collect(); store.save(r) }.onSuccess {
                    dialog.dismiss(); refresh()
                }.onFailure { toast(it.message ?: "Salvataggio non consentito") }
            }
            fun openWorks() { collect(); editItems(r) { dialog.dismiss() } }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (r.id == 0L) openWorks() else saveHeader()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                if (r.id == 0L) saveHeader() else openWorks()
            }
        }
        dialog.show()
    }

    private fun editItems(source: EstimateRecord, afterSave: (() -> Unit)? = null) {
        val fresh = if (source.id > 0) store.get(source.id) else null
        if (source.id > 0 && fresh == null) { toast("Preventivo non disponibile"); return }
        if (fresh != null && store.isProtected(fresh)) { showIntegrity(fresh); return }
        if (fresh != null && (fresh.updatedAt != source.updatedAt || fresh.ge360Id != source.ge360Id)) {
            toast("Preventivo aggiornato: riaprilo prima di modificare")
            refresh()
            return
        }
        // Keep unsaved header edits, but isolate the working copy from cancellation.
        val r = source.copy(items = source.items.map { it.copy() }.toMutableList())
        val metricConfirmations = mutableMapOf<String, String>()
        val roomSession = QuickRoomSession()
        val root = quickPage()
        val dialog = quickPageDialog(root)
        val heading = r.title.ifBlank { r.jobsiteTitle.ifBlank { "Nuovo preventivo" } }
        fun confirmClose() {
            if (!EstimateUxAudit.hasCartEdits(r, source)) {
                dialog.dismiss(); return
            }
            AlertDialog.Builder(this).setTitle("Uscire senza salvare?")
                .setMessage("Le modifiche non salvate a questo preventivo andranno perse.")
                .setNegativeButton("Continua", null)
                .setPositiveButton("Esci") { _, _ -> dialog.dismiss() }.show()
        }
        root.addView(quickHeader("Carrello preventivo", heading, "Chiudi", ::confirmClose))
        val subtitle = quickText("", 13).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END }
        root.addView(subtitle)
        lateinit var changed: () -> Unit
        var roomFilter: String? = null
        fun activePriceCodes() = store.priceList().map { it.code }.toSet()
        val itemAdapter = ItemAdapter(
            edit = { item -> editQuickItem(item, r, metricConfirmations, roomSession = roomSession, done = changed) },
            actions = { item -> showQuickItemActions(item, r, metricConfirmations, activePriceCodes(), roomSession, changed) }
        )
        val roomButton = quickButton("Tutti gli ambienti", secondary = true) {
            val rooms = EstimateCart.rooms(r.items)
            val labels = listOf("Tutti gli ambienti") + rooms.map(EstimateCart::roomLabel)
            AlertDialog.Builder(this).setTitle("Mostra lavorazioni per ambiente")
                .setSingleChoiceItems(labels.toTypedArray(),
                    roomFilter?.let { rooms.indexOf(it) + 1 } ?: 0) { picker, index ->
                    roomFilter = rooms.getOrNull(index - 1)
                    picker.dismiss()
                    changed()
                }.setNegativeButton("Annulla", null).show()
        }
        root.addView(roomButton, LinearLayout.LayoutParams(-1, -2))
        val empty = quickText("Nessuna lavorazione\nTocca + Aggiungi lavorazione.", 16).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val list = ListView(this).apply {
            adapter = itemAdapter
            divider = null
            dividerHeight = 0
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
            setOnItemClickListener { _, _, p, _ ->
                itemAdapter.itemAt(p)?.let { editQuickItem(it, r, metricConfirmations, roomSession = roomSession, done = changed) }
            }
            setOnItemLongClickListener { _, _, p, _ ->
                itemAdapter.itemAt(p)?.let { showQuickItemActions(it, r, metricConfirmations, activePriceCodes(), roomSession, changed) }
                true
            }
        }
        root.addView(android.widget.FrameLayout(this).apply {
            addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(empty, android.widget.FrameLayout.LayoutParams(-1, -1))
            list.emptyView = empty
        }, LinearLayout.LayoutParams(-1, 0, 1f))

        val total = quickText("", 26, true).apply {
            gravity = Gravity.END
        }
        var totalsValid = true
        lateinit var saveButton: MaterialButton
        lateinit var previewButton: MaterialButton
        changed = {
            roomFilter = roomFilter?.takeIf { it in EstimateCart.rooms(r.items) }
            val visible = EstimateCart.visible(r.items, roomFilter)
            roomButton.text = roomFilter?.let { "Ambiente: ${EstimateCart.roomLabel(it)}" } ?: "Tutti gli ambienti"
            roomButton.visibility = if (EstimateCart.rooms(r.items).size <= 1 && roomFilter == null) View.GONE else View.VISIBLE
            empty.text = if (r.items.isEmpty()) "Nessuna lavorazione\nTocca + Aggiungi lavorazione."
                else "Nessuna lavorazione in questo ambiente."
            totalsValid = runCatching {
                // Preserve historic stored amounts if nothing commercial changed.
                val unchanged = fresh != null && !EstimateUxAudit.hasCartEdits(r, fresh)
                if (unchanged) {
                    r.subtotal = fresh!!.subtotal
                    r.finalTotal = fresh.finalTotal
                    r.items.zip(fresh.items).forEach { (row, old) -> row.total = old.total }
                } else {
                    val trial = r.copy(items = r.items.map { it.copy() }.toMutableList())
                    recalculateEstimate(trial)
                    check(EstimateUxAudit.validTotals(trial)) { "Importi non validi" }
                    r.subtotal = trial.subtotal; r.finalTotal = trial.finalTotal
                    r.items.zip(trial.items).forEach { (row, computed) -> row.total = computed.total }
                }
                check(EstimateUxAudit.validTotals(r))
                updateQuickSummary(r, subtitle, total)
            }.isSuccess
            if (!totalsValid) {
                total.text = "Da verificare"
                subtitle.text = "Importi non validi: correggi le lavorazioni"
            } else if (roomFilter != null) subtitle.append(" · ${visible.size} visibili")
            saveButton.isEnabled = totalsValid
            previewButton.isEnabled = totalsValid
            itemAdapter.submit(visible)
        }
        val footer = MaterialCardView(this).apply { applyGe360Card() }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(8))
        }
        controls.addView(LinearLayout(this).apply {
            val wide = resources.configuration.screenWidthDp >= 360 &&
                resources.configuration.fontScale <= 1.25f
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(quickText("Totale preventivo", 13, true),
                if (wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2))
            addView(total, if (wide) LinearLayout.LayoutParams(-2, -2) else LinearLayout.LayoutParams(-1, -2))
        })
        controls.addView(LinearLayout(this).apply {
            val wide = resources.configuration.screenWidthDp >= 360 &&
                resources.configuration.fontScale <= 1.25f
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            addView(quickButton("+ Da listino") {
                pickQuickWork(r, metricConfirmations, roomSession) {
                    roomFilter = null
                    changed()
                }
            }, if (wide) LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) }
                else LinearLayout.LayoutParams(-1, -2))
            addView(quickButton("+ Voce libera", secondary = true) {
                val item = EstimateItem(ge360Id = UUID.randomUUID().toString(), name = "", priceMode = "body")
                editQuickItem(item, r, metricConfirmations, isNew = true, priceMissing = true, roomSession = roomSession) {
                    r.items += item; roomFilter = null; changed()
                }
            }, if (wide) LinearLayout.LayoutParams(0, -2, 1f) else LinearLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        // Keep only the primary action and two compact controls fixed.
        // Voice, packages and measurements remain one tap away in the tools menu.
        val extra = quickButton("Strumenti", secondary = true) {
            val options = mutableListOf("Detta a Jarvis", "Pacchetti di lavori", "Misure rapide ambienti",
                "Lavorazione libera", "Ambiente a corpo", "Bagno completo a corpo", "Terrazza", "Configuratori guidati", "Capitolato multiplo", "Sconto, maggiorazione, arrotondamento")
            val history = store.metricEvents(r.ge360Id)
            if (history.isNotEmpty()) options.add("Storico conferme metriche")
            if (r.id > 0) options.add("Chiedi a Jarvis · dati salvati")
            AlertDialog.Builder(this).setTitle("Strumenti preventivo").setItems(options.toTypedArray()) { _, index ->
                when (options[index]) {
                    "Detta a Jarvis" -> openVoiceEstimate(r) { roomFilter = null; changed() }
                    "Pacchetti di lavori" -> pickWorkPackage(r, roomSession) { roomFilter = null; changed() }
                    "Misure rapide ambienti" -> showQuickRooms(r, roomSession, emptyList()) { _, _ -> }
                    "Lavorazione libera" -> {
                        val item = EstimateItem(ge360Id = UUID.randomUUID().toString(), name = "")
                        editQuickItem(item, r, metricConfirmations, isNew = true, priceMissing = true, roomSession = roomSession) {
                            r.items += item; roomFilter = null; changed()
                        }
                    }
                    "Ambiente a corpo" -> RoomLumpConfigurator.show(this, activeListPrices(), EstimateCart.rooms(r.items)) {
                        r.items += it; roomFilter = null; changed()
                    }
                    "Bagno completo a corpo" -> BathroomConfigurator.show(this, r) { roomFilter = null; changed() }
                    "Terrazza" -> TerraceConfigurator.show(this, r) { roomFilter = null; changed() }
                    "Configuratori guidati" -> GuidedWorkConfigurator.openForEstimate(this, r) { roomFilter = null; changed() }
                    "Capitolato multiplo" -> pickStandardWorks(r) { roomFilter = null; changed() }
                    "Sconto, maggiorazione, arrotondamento" -> editQuickAdjustments(r, changed)
                    "Storico conferme metriche" -> textDialog("Registro verifiche metriche", history.joinToString("\n\n") { event ->
                        "${event.action} · ${event.itemGe360Id.take(8)} · " +
                            java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.ITALY).format(java.util.Date(event.occurredAt)) + "\n" +
                            "Prezzo: ${event.priorPrice} → ${event.newPrice} € · " +
                            "Incluso: ${event.wasIncluded} → ${event.nowIncluded}\n${event.reason}"
                    })
                    "Chiedi a Jarvis · dati salvati" -> JarvisContextLink.open(this, JarvisContextLink.Kind.ESTIMATE, r.ge360Id)
                }
            }.setNegativeButton("Chiudi", null).show()
        }
        fun saveCart(openPdf: Boolean) {
            if (!totalsValid) { toast("Controlla gli importi"); return }
            runCatching { store.save(r, metricConfirmations) }
                .onSuccess {
                    dialog.dismiss(); refresh(); afterSave?.invoke(); toast("Preventivo salvato")
                    if (openPdf) openSavedPdf(r.id)
                }.onFailure { toast(it.message ?: "Salvataggio non consentito") }
        }
        previewButton = quickButton("PDF", secondary = true) {
            if (!totalsValid) return@quickButton
            val draft = r.copy(items = r.items.map { it.copy() }.toMutableList())
            openPdfPreview(draft, unsaved = true, preservePreviewAmounts = true) { saveCart(true) }
        }.apply { contentDescription = "Anteprima PDF preventivo" }
        saveButton = quickButton("Salva") { saveCart(false) }
        // Il cliente ha detto sì: data di inizio, rate e cantiere in una schermata.
        if (r.id > 0) controls.addView(quickButton(EstimateLifecycleUi.ACCEPT_LABEL + " · scegli l'inizio", secondary = true) {
            when {
                !totalsValid || r.items.isEmpty() -> toast("Completa prima le lavorazioni")
                EstimateUxAudit.hasCartEdits(r, source) -> toast("Salva prima le modifiche")
                SimpleEstimatePricing.pendingItems(r).isNotEmpty() -> toast("Completa prima quantità e prezzi mancanti")
                EstimateLifecycleUi.openAccepted(this, r.ge360Id) -> dialog.dismiss()
                else -> toast("Schermata di accettazione non disponibile")
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        controls.addView(LinearLayout(this).apply {
            val wide = resources.configuration.screenWidthDp >= 360 && resources.configuration.fontScale <= 1.25f
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (wide) {
                addView(extra, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
                addView(previewButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
                addView(saveButton, LinearLayout.LayoutParams(0, -2, 1f))
            } else {
                addView(LinearLayout(this@EstimatesActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(extra, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
                    addView(previewButton, LinearLayout.LayoutParams(0, -2, 1f))
                }, LinearLayout.LayoutParams(-1, -2))
                addView(saveButton, LinearLayout.LayoutParams(-1, -2))
            }
        }, LinearLayout.LayoutParams(-1, -2))
        footer.addView(controls)
        root.addView(footer)
        changed()
        showQuickPage(dialog, ::confirmClose)
    }

    private fun openSavedPdf(id: Long) {
        runCatching {
            val current = store.get(id) ?: error("Preventivo non disponibile")
            store.verifyPdfSnapshot(current)
            current
        }.onSuccess { openPdfPreview(it, unsaved = false) }
            .onFailure { toast(it.message ?: "Anteprima non disponibile") }
    }

    private fun openPdfPreview(record: EstimateRecord, unsaved: Boolean, preservePreviewAmounts: Boolean = false,
                               saveFirst: (() -> Unit)? = null) {
        var prepared = runCatching {
            if (unsaved) {
                if (!preservePreviewAmounts) recalculateEstimate(record)
                check(EstimateUxAudit.validTotals(record))
            } else store.verifyPdfSnapshot(record)
            EstimatePdfRenderer.prepare(this, EstimatePdfPolicy.content(record, unsaved), record)
        }.getOrElse { toast(it.message ?: "PDF non disponibile"); return }
        val root = quickPage()
        val dialog = quickPageDialog(root)
        root.addView(quickHeader("Anteprima PDF", prepared.content.heading, "Chiudi") { dialog.dismiss() })
        val image = android.widget.ImageView(this).apply {
            adjustViewBounds = true
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            contentDescription = "Anteprima pagina PDF"
        }
        root.addView(ScrollView(this).apply { isFillViewport = true; addView(image,
            ViewGroup.LayoutParams(-1, -2)) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val label = quickText("", 13).apply { gravity = Gravity.CENTER }
        var page = 0
        var pages = 0
        var bitmap: android.graphics.Bitmap? = null
        var previewValid = false
        val prev = quickButton("← Precedente", secondary = true) {}
        val next = quickButton("Successiva →", secondary = true) {}
        fun display() {
            previewValid = false
            runCatching {
                android.os.ParcelFileDescriptor.open(prepared.file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    // PdfRenderer owns the descriptor. Duplicate so each scope has one owner.
                    android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.dup(fd.fileDescriptor)).use { renderer ->
                        pages = renderer.pageCount
                        check(page in 0 until pages)
                        renderer.openPage(page).use { pdfPage ->
                            val width = 900
                            val height = (width.toDouble() * pdfPage.height / pdfPage.width).toInt().coerceAtLeast(1)
                            val rendered = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
                            try {
                                rendered.eraseColor(Ge360Brand.PrintPaper)
                                pdfPage.render(rendered, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                rendered
                            } catch (error: Throwable) { rendered.recycle(); throw error }
                        }
                    }
                }
            }.onSuccess { rendered ->
                image.setImageBitmap(rendered)
                bitmap?.recycle(); bitmap = rendered
                previewValid = true
                label.text = "Pagina ${page + 1} di $pages"
                prev.isEnabled = page > 0
                next.isEnabled = page + 1 < pages
            }.onFailure {
                image.setImageDrawable(null)
                bitmap?.recycle(); bitmap = null
                label.text = "Anteprima non disponibile"
                prev.isEnabled = false; next.isEnabled = false
                toast(it.message ?: "Errore anteprima")
            }
        }
        prev.setOnClickListener { if (page > 0) { page--; display() } }
        next.setOnClickListener { if (page + 1 < pages) { page++; display() } }
        root.addView(label)
        root.addView(LinearLayout(this).apply {
            addView(prev, LinearLayout.LayoutParams(0, -2, 1f))
            addView(next, LinearLayout.LayoutParams(0, -2, 1f))
        })
        if (unsaved) {
            root.addView(quickText("Bozza non salvata. Salva prima di esportare o condividere.", 13))
            if (saveFirst != null) root.addView(quickButton("Salva e apri PDF") {
                dialog.dismiss()
                saveFirst()
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            if (EstimateValueGuide.highlights(record).isNotEmpty()) {
                val photoButton = quickButton("Aggiungi 1 o 2 foto di esempio", secondary = true) {}
                var withPhotos = false
                fun rebuild(uris: List<android.net.Uri>) {
                    val pictures = mutableListOf<android.graphics.Bitmap>()
                    try {
                        store.verifyPdfSnapshot(record)
                        uris.forEach { pictures += EstimateGuidePhotos.read(this, it) }
                        prepared = EstimatePdfRenderer.prepare(this, prepared.content, record, pictures)
                        page = 0
                        display()
                        withPhotos = pictures.isNotEmpty()
                        photoButton.text = if (!withPhotos) "Aggiungi 1 o 2 foto di esempio" else "Rimuovi foto dal PDF"
                        if (pictures.isNotEmpty()) toast("Foto aggiunte solo a questo PDF. Controlla l’anteprima.")
                    } catch (e: Exception) {
                        toast(e.message ?: "Foto non disponibili")
                    } finally {
                        pictures.forEach { it.recycle() }
                    }
                }
                photoButton.setOnClickListener {
                    if (withPhotos) rebuild(emptyList())
                    else {
                        onGuidePhotos = { if (dialog.isShowing) rebuild(it) }
                        runCatching { guidePhotos.launch("image/*") }.onFailure {
                            onGuidePhotos = null
                            toast("Selettore foto non disponibile")
                        }
                    }
                }
                root.addView(photoButton, LinearLayout.LayoutParams(-1, -2))
            }
            fun prepareTransfer(action: () -> Unit) {
                runCatching {
                    check(previewValid) { "Anteprima non verificabile: riapri il PDF" }
                    check(EstimatePdfRenderer.hash(prepared.file) == prepared.hash) { "PDF modificato: rigeneralo" }
                    store.recordPreparedPdf(record, prepared.content, prepared.hash)
                    SentEstimatePdfs.keep(this, record.ge360Id, prepared)
                    action()
                }.onFailure { toast(it.message ?: "Operazione PDF non disponibile") }
            }
            // Passo 1: il preventivo parte su WhatsApp con il messaggio gia' scritto.
            root.addView(quickButton("Invia su WhatsApp") {
                prepareTransfer {
                    val uri = androidx.core.content.FileProvider.getUriForFile(this,
                        "$packageName.preventivi.pdf", prepared.file, prepared.content.filename)
                    EstimateWhatsApp.show(this, record, uri) {
                        runCatching { store.markSent(record.ge360Id) }
                            .onSuccess { if (it) { dialog.dismiss(); refresh() } }
                            .onFailure { toast("Stato non aggiornato: segnalo come Inviato dal preventivo") }
                    }
                }
            }, LinearLayout.LayoutParams(-1, -2))
            root.addView(quickButton("Condividi PDF", secondary = true) {
                prepareTransfer {
                    val uri = androidx.core.content.FileProvider.getUriForFile(this,
                        "$packageName.preventivi.pdf", prepared.file, prepared.content.filename)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, prepared.content.filename.removeSuffix(".pdf"))
                        clipData = android.content.ClipData.newRawUri("Preventivo PDF", uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, "Condividi preventivo PDF"))
                }
            }, LinearLayout.LayoutParams(-1, -2))
            root.addView(quickButton("Salva PDF sul dispositivo", secondary = true) {
                if (pendingPdfExport != null) { toast("Esportazione già in corso"); return@quickButton }
                prepareTransfer {
                    pendingPdfExport = prepared
                    try { pdfExportLauncher.launch(prepared.content.filename) }
                    catch (e: Exception) { pendingPdfExport = null; throw e }
                }
            }, LinearLayout.LayoutParams(-1, -2))
            root.addView(quickButton("Condividi solo testo", secondary = true) {
                runCatching {
                    val text = customerSummary(record)
                    store.recordPreparedShare(record, text)
                    share(text, "Preventivo ${record.number}")
                }.onFailure { toast(it.message ?: "Condivisione non disponibile") }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        dialog.setOnDismissListener {
            image.setImageDrawable(null)
            bitmap?.recycle(); bitmap = null
            onGuidePhotos = null
            if (unsaved) prepared.file.delete()
        }
        display()
        showQuickPage(dialog) { dialog.dismiss() }
    }

    private fun openVoiceEstimate(record: EstimateRecord, done: () -> Unit) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        content.addView(quickText("Descrivi una lavorazione per frase. Esempio: stuccare 180 metri quadrati a 21 euro al metro quadrato; rifare un bagno a 3200 euro.", 13))
        val input = EditText(this).apply {
            hint = "Scrivi o detta le lavorazioni"
            minLines = 5
            gravity = Gravity.TOP
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
         }
        lateinit var dialog: AlertDialog
        content.addView(quickButton("Avvia dettatura", secondary = true) {
            if (voiceResult != null) return@quickButton
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Descrivi il lavoro")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            voiceResult = { transcript ->
                if (dialog.isShowing) {
                    if (transcript.length > VoiceEstimateDraft.MAX_TEXT) toast("Dettato troppo lungo: suddividilo in più parti")
                    else {
                        input.setText(transcript)
                        input.setSelection(input.length())
                    }
                }
            }
            runCatching { estimateSpeechLauncher.launch(intent) }.onFailure {
                voiceResult = null
                toast("Riconoscimento vocale non disponibile. Scrivi il lavoro.")
            }
        })
        content.addView(input, LinearLayout.LayoutParams(-1, -2))
        content.addView(quickText("La dettatura usa il servizio vocale Android, che può richiedere rete. Il testo viene analizzato localmente da GE360, senza invio a Jarvis/Ollama. Controlla la trascrizione prima di continuare.", 12))
        dialog = AlertDialog.Builder(this).setTitle("Jarvis Voice · Preventivo")
            .setView(ScrollView(this).apply { addView(content) })
            .setNegativeButton("Annulla", null).setPositiveButton("Analizza", null).create()
        dialog.setOnDismissListener { voiceResult = null }
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val catalog = VoiceEstimateDraft.catalog(store.priceList().filter { BathroomTemplate.offerable(it.code) }, StandardWorkCatalog.entries)
                    catalog to VoiceEstimateDraft.parse(input.text.toString(), catalog)
                }.onSuccess { (catalog, fragments) ->
                    dialog.dismiss()
                    reviewVoiceEstimate(record, catalog, fragments, done)
                }.onFailure { toast(it.message ?: "Dettato non analizzato") }
            }
        }
        dialog.show()
    }

    private fun reviewVoiceEstimate(record: EstimateRecord, catalog: Map<String, VoiceWork>,
                                    fragments: List<VoiceFragment>, done: () -> Unit) {
        val root = quickPage()
        val dialog = quickPageDialog(root)
        root.addView(quickHeader("Rivedi il dettato", "Nessuna voce aggiunta automaticamente", "Annulla") { dialog.dismiss() })
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val configured = linkedMapOf<Int, EstimateItem>()
        val status = mutableListOf<TextView>()
        val summary = quickText("", 16, true)
        val add = quickButton("Aggiungi voci confermate") {}
        fun redraw() {
            status.forEachIndexed { index, text ->
                val item = configured[index]
                text.text = if (item == null) "Non confermata · non verrà aggiunta"
                else "${item.name} · ${if (SmartPricing.body(item)) "A corpo" else "${qty(item.quantity)} ${item.unit}"} · ${euro(item.unitPrice)}"
            }
            val items = configured.toSortedMap().values.toList()
            val valid = runCatching {
                val checked = VoiceEstimateDraft.validated(record, items)
                recalculateEstimate(EstimateRecord(calculationVersion = record.calculationVersion,
                    items = checked.map { it.copy() }.toMutableList())).finalTotal
            }
            summary.text = if (items.isEmpty()) "0/${fragments.size} voci confermate"
                else valid.fold({ "${items.size}/${fragments.size} voci · ${euro(it)}" },
                    { it.message ?: "Controlla le voci" })
            add.isEnabled = valid.isSuccess
        }
        fragments.forEachIndexed { index, fragment ->
            val card = MaterialCardView(this).apply { applyGe360Card() }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(8))
            }
            body.addView(quickText("Frase ${index + 1}", 13, true))
            body.addView(quickText(fragment.text, 16))
            val candidates = fragment.candidateCodes.mapNotNull { catalog[it] }
            body.addView(quickText(when {
                candidates.isEmpty() -> "Nessuna corrispondenza certa: scegli una voce"
                candidates.size == 1 -> "Possibile voce: ${candidates[0].item.name}"
                else -> "${candidates.size} possibili corrispondenze: scegli quella corretta"
            }, 13))
            val current = quickText("", 13)
            status += current
            body.addView(current)
            fun configure(work: VoiceWork?) {
                configureVoiceWork(fragment, work) { item ->
                    configured[index] = item
                    redraw()
                }
            }
            if (candidates.size == 1) {
                body.addView(quickButton("Verifica quantità e prezzo") { configure(candidates.single()) },
                    LinearLayout.LayoutParams(-1, -2))
            }
            body.addView(quickButton(if (candidates.size == 1) "Cambia lavorazione" else "Configura e conferma", secondary = true) {
                chooseVoiceWork(fragment, catalog, ::configure)
            }, LinearLayout.LayoutParams(-1, -2))
            body.addView(quickButton("Escludi questa frase", secondary = true) {
                configured.remove(index)
                redraw()
            }, LinearLayout.LayoutParams(-1, -2))
            card.addView(body)
            rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        root.addView(summary)
        add.setOnClickListener {
            val proposed = configured.toSortedMap().values.toList()
            runCatching { VoiceEstimateDraft.validated(record, proposed) }.onSuccess { added ->
                val excluded = fragments.size - added.size
                val bundled = SmartPackages.hasBundledWork(record.items) ||
                    (SmartPackages.hasBundledWork(added) && added.size + record.items.size > 1)
                val message = buildString {
                    append("Aggiungi ${added.size} lavorazioni al carrello?")
                    if (excluded > 0) append("\n$excluded frasi non confermate verranno escluse.")
                    if (bundled) append("\nControlla che non vi siano opere già comprese in un prezzo a corpo.")
                    append("\nIl preventivo non è ancora salvato.")
                }
                AlertDialog.Builder(this).setTitle("Conferma proposta vocale").setMessage(message)
                    .setNegativeButton("Annulla", null).setPositiveButton("Aggiungi") { _, _ ->
                        record.items.addAll(added); dialog.dismiss(); done()
                        toast("${added.size} lavorazioni aggiunte")
                    }.show()
            }.onFailure { toast(it.message ?: "Proposta non valida") }
        }
        root.addView(add, LinearLayout.LayoutParams(-1, -2))
        redraw()
        showQuickPage(dialog) { dialog.dismiss() }
    }

    private fun chooseVoiceWork(fragment: VoiceFragment, catalog: Map<String, VoiceWork>, chosen: (VoiceWork?) -> Unit) {
        val candidates = fragment.candidateCodes.mapNotNull { catalog[it] }
        val labels = candidates.map { "${it.item.name} · ${it.item.unit}" } + listOf("Altra voce del catalogo", "Voce libera")
        AlertDialog.Builder(this).setTitle("Scegli la lavorazione").setItems(labels.toTypedArray()) { _, index ->
            when {
                index < candidates.size -> chosen(candidates[index])
                index == candidates.size -> {
                    val works = catalog.values.sortedBy { it.item.name.lowercase(Locale.ITALY) }
                    AlertDialog.Builder(this).setTitle("Catalogo lavorazioni")
                        .setItems(works.map { "${it.item.name} · ${it.item.unit}" }.toTypedArray()) { _, i -> chosen(works[i]) }
                        .setNegativeButton("Annulla", null).show()
                }
                else -> chosen(null)
            }
        }.setNegativeButton("Annulla", null).show()
    }

    private fun configureVoiceWork(fragment: VoiceFragment, work: VoiceWork?, confirmed: (EstimateItem) -> Unit) {
        val template = work?.item ?: EstimateItem(name = "")
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        content.addView(quickText(fragment.text, 13))
        val name = EditText(this).apply { hint = "Nome lavorazione"; setText(template.name); isSingleLine = true }
        if (work == null) content.addView(name, lp52()) else content.addView(quickText(template.name, 17, true))
        val units = if (work == null) listOf("Scegli unità") + EstimateStore.UNITS else listOf(template.unit)
        val unit = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, units)
            isEnabled = work == null
        }
        content.addView(unit, lp52())
        val quantity = amountField(null, "Quantità")
        val price = amountField(null, "Prezzo")
        val qLabel = quickText("Quantità", 13)
        val pLabel = quickText("Prezzo (€)", 13)
        content.addView(qLabel); content.addView(quantity, lp52())
        content.addView(pLabel); content.addView(price, lp52())
        fun selected() = units.getOrElse(unit.selectedItemPosition) { "" }
        fun body() = selected() in listOf("corpo", "forfait") || (work != null && SmartPricing.body(template))
        fun suggest() {
            val u = selected()
            val lump = body()
            qLabel.visibility = if (lump) View.GONE else View.VISIBLE
            quantity.visibility = if (lump) View.GONE else View.VISIBLE
            pLabel.text = if (lump) "Importo a corpo (€)" else "Prezzo per unità (€)"
            quantity.setText(VoiceEstimateDraft.proposedQuantity(fragment, u, lump)?.toString()?.replace('.', ',').orEmpty())
            price.setText(VoiceEstimateDraft.proposedPrice(fragment, u, lump)?.toString()?.replace('.', ',').orEmpty())
        }
        var lastUnit = selected()
        if (work == null) {
            val initial = fragment.quantity?.unit
            if (initial != null && initial in units) unit.setSelection(units.indexOf(initial))
            lastUnit = selected()
            unit.onItemSelectedListener = Selected {
                if (selected() != lastUnit) {
                    lastUnit = selected()
                    suggest()
                }
            }
        } else unit.setSelection(0)
        work?.listPrice?.let { value ->
            content.addView(quickButton("Usa prezzo listino: ${euro(value)}", secondary = true) {
                price.setText(value.toString().replace('.', ','))
            })
        }
        content.addView(quickText("Verifica quantità, unità e prezzo. Un prezzo senza unità non viene interpretato come tariffa per m²/ml. Se manca un dato, inseriscilo tu. Zero richiede conferma esplicita.", 12))
        suggest()
        val dialog = GeSheetBuilder(this).setTitle("Conferma lavorazione")
            .setView(ScrollView(this).apply { addView(content) }).setNegativeButton("Annulla", null)
            .setPositiveButton("Conferma", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    VoiceEstimateDraft.makeItem(template, name.text.toString(), selected(), body(),
                        quantity.text.toString(), price.text.toString())
                }.onSuccess { item -> dialog.dismiss(); confirmed(item) }
                    .onFailure { toast(it.message ?: "Voce non valida") }
            }
        }
        dialog.show()
    }

    private fun storedQuickRooms(record: EstimateRecord): List<QuickRoomSurface> {
        if (record.ge360Id.isBlank()) return emptyList()
        return runCatching {
            val custom = PreventiviCustomizationStore(this)
            EstimateRoomStore(this).use { roomStore ->
                roomStore.list(record.ge360Id).map { QuickRoomSurface.fromStored(it, custom.manualMeasures(it.ge360Id)) }
            }
        }.getOrElse { toast("Ambienti salvati non disponibili"); emptyList() }
    }

    private fun showQuickRooms(record: EstimateRecord, session: QuickRoomSession, bases: List<QuantityBasis>,
                               onQuantity: (QuickRoomSurface, Double) -> Unit) {
        val rooms = storedQuickRooms(record) + session.rooms()
        val labels = rooms.map { "${it.name} · ${it.source}" } + "＋ Misura nuovo ambiente"
        AlertDialog.Builder(this).setTitle("Ambienti e superfici")
            .setItems(labels.toTypedArray()) { _, index ->
                val room = rooms.getOrNull(index)
                if (room == null) createQuickRoom(record, session, bases, onQuantity)
                else showRoomSurfaces(room, bases, onQuantity)
            }.setNegativeButton("Annulla", null).show()
    }

    private fun createQuickRoom(record: EstimateRecord, session: QuickRoomSession, bases: List<QuantityBasis>,
                                onQuantity: (QuickRoomSurface, Double) -> Unit) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        val name = EditText(this).apply { hint = "Nome ambiente (es. Soggiorno)"; isSingleLine = true }
        val length = amountField(null, "Lunghezza (m)")
        val width = amountField(null, "Larghezza (m)")
        val height = amountField(null, "Altezza (m, facoltativa)")
        root.addView(name, lp52())
        listOf("Lunghezza (m)" to length, "Larghezza (m)" to width, "Altezza (m, facoltativa)" to height).forEach { (label, field) ->
            root.addView(quickText(label, 13)); root.addView(field, lp52())
        }
        root.addView(quickText("Misure lorde rettangolari: porte e finestre non sottratte. Disponibili fino alla chiusura del carrello; per conservarle usa il configuratore ambienti.", 13))
        val dialog = GeSheetBuilder(this).setTitle("Misura ambiente").setView(ScrollView(this).apply { addView(root) })
            .setNegativeButton("Annulla", null).setPositiveButton("Calcola", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val l = QuickEstimateInput.number(length.text.toString())
                val w = QuickEstimateInput.number(width.text.toString())
                val rawHeight = height.text.toString().trim()
                val h = QuickEstimateInput.number(rawHeight)
                if (n.isBlank() || l == null || w == null || l <= 0 || w <= 0 ||
                    (rawHeight.isNotBlank() && (h == null || h <= 0))) {
                    toast("Inserisci nome e dimensioni positive"); return@setOnClickListener
                }
                if (storedQuickRooms(record).any { QuickEstimateInput.normalized(it.name) == QuickEstimateInput.normalized(n) }) {
                    toast("Ambiente già salvato: usa le sue misure"); return@setOnClickListener
                }
                val room = QuickRoomSurface.rectangle(n, l, w, h, "Misura rapida in sessione")
                if (room.floor == null || room.perimeter == null || (h != null && room.walls == null) || !session.add(room)) {
                    toast("Misure non valide o nome ambiente già utilizzato"); return@setOnClickListener
                }
                dialog.dismiss()
                showRoomSurfaces(room, bases, onQuantity)
            }
        }
        dialog.show()
    }

    private fun showRoomSurfaces(room: QuickRoomSurface, bases: List<QuantityBasis>,
                                 onQuantity: (QuickRoomSurface, Double) -> Unit) {
        val all = if (bases.isEmpty()) QuickRoomMeasures.bases("m²", false) + QuantityBasis.PERIMETER else bases
        val values = all.mapNotNull { basis -> room.quantity(basis)?.let { basis to it } }
        val labels = values.map { (basis, value) ->
            "${QuickRoomMeasures.label(basis)} · ${qty(value)} ${if (basis == QuantityBasis.PERIMETER) "ml" else "m²"}"
        }
        val builder = AlertDialog.Builder(this).setTitle(room.name)
        if (values.isEmpty()) builder.setMessage("Nessuna superficie valida per questa unità. Inserisci manualmente la quantità.")
        else if (bases.isEmpty()) builder.setMessage(labels.joinToString("\n") + "\n\nSuperfici da verificare prima del preventivo.")
        else builder.setItems(labels.toTypedArray()) { _, index ->
            val value = values[index].second
            AlertDialog.Builder(this).setTitle("Usare questa quantità?")
                .setMessage("${labels[index]}\nVerifica aperture, detrazioni e superficie effettivamente interessata. Non è un rilievo certificato.")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Usa quantità") { _, _ -> onQuantity(room, value) }.show()
        }
        builder.setNegativeButton("Chiudi", null).show()
    }

    private fun packagePreferences() = getSharedPreferences("quick_estimate_packages", MODE_PRIVATE)

    private fun readCustomPackages(): List<WorkPackage> = runCatching {
        val data = org.json.JSONArray(packagePreferences().getString("templates", "[]") ?: "[]")
        (0 until data.length()).mapNotNull { index ->
            val row = data.optJSONObject(index) ?: return@mapNotNull null
            val codes = row.optJSONArray("codes") ?: return@mapNotNull null
            val id = row.optString("id")
            val name = row.optString("name").trim()
            val works = (0 until codes.length()).map { codes.optString(it) }.filter { it.isNotBlank() }.distinct()
            if (id.isBlank() || name.isBlank() || works.isEmpty()) null else WorkPackage(id, name, works)
        }
    }.getOrElse { emptyList() }

    private fun writeCustomPackages(packages: List<WorkPackage>): Boolean {
        val data = org.json.JSONArray()
        packages.forEach { model ->
            data.put(org.json.JSONObject().put("id", model.id).put("name", model.name)
                .put("codes", org.json.JSONArray(model.codes)))
        }
        return packagePreferences().edit().putString("templates", data.toString()).commit()
    }

    private fun saveCustomPackage(codes: List<String>, onSaved: () -> Unit = {}) {
        if (codes.isEmpty()) { toast("Seleziona almeno una lavorazione"); return }
        val input = EditText(this).apply { hint = "Nome del pacchetto"; isSingleLine = true }
        val dialog = GeSheetBuilder(this).setTitle("Salva modello personale")
            .setMessage("Memorizza solo le lavorazioni. Quantità e prezzi verranno verificati ogni volta. Modello locale su questo dispositivo.")
            .setView(input).setNegativeButton("Annulla", null).setPositiveButton("Salva", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                val current = readCustomPackages()
                if (name.isBlank() || name.length > 80 || current.any { it.name.equals(name, true) } ||
                    SmartPackages.builtIn.any { it.name.equals(name, true) }) {
                    input.error = "Inserisci un nome nuovo (max 80 caratteri)"; return@setOnClickListener
                }
                if (current.size >= 50) { toast("Limite di 50 modelli: elimina un modello non utilizzato"); return@setOnClickListener }
                if (writeCustomPackages(current + WorkPackage(UUID.randomUUID().toString(), name, codes.distinct()))) {
                    dialog.dismiss(); toast("Modello salvato"); onSaved()
                } else toast("Modello non salvato")
            }
        }
        dialog.show()
    }

    private fun pickWorkPackage(record: EstimateRecord, roomSession: QuickRoomSession, done: () -> Unit) {
        val catalog = SmartPackages.catalog(store.priceList(), StandardWorkCatalog.entries)
        val custom = readCustomPackages()
        val models = SmartPackages.builtIn + custom
        val labels = models.map { "${it.name} · ${it.codes.size} voci" } + "＋ Crea modello personalizzato"
        AlertDialog.Builder(this).setTitle("Pacchetti di lavorazioni")
            .setItems(labels.toTypedArray()) { _, position ->
                val selected = models.getOrNull(position)
                if (selected == null) {
                    val options = catalog.values.sortedBy { it.item.name.lowercase(Locale.ITALY) }
                    val checked = BooleanArray(options.size)
                    AlertDialog.Builder(this).setTitle("Scegli le lavorazioni del modello")
                        .setMultiChoiceItems(options.map { "${it.item.name} · ${it.item.unit}" }.toTypedArray(), checked) { _, i, value ->
                            checked[i] = value
                        }.setNegativeButton("Annulla", null)
                        .setPositiveButton("Salva modello") { _, _ ->
                            saveCustomPackage(options.filterIndexed { i, _ -> checked[i] }.map { it.item.priceListCode }) {
                                pickWorkPackage(record, roomSession, done)
                            }
                        }.show()
                } else openWorkPackage(selected, catalog, record, roomSession, done)
            }
            .setNeutralButton("Gestisci modelli") { _, _ ->
                if (custom.isEmpty()) toast("Nessun modello personale")
                else AlertDialog.Builder(this).setTitle("Elimina modello personale")
                    .setItems(custom.map { it.name }.toTypedArray()) { _, i ->
                        AlertDialog.Builder(this).setTitle("Eliminare ${custom[i].name}?")
                            .setMessage("I preventivi già creati non cambiano.")
                            .setNegativeButton("Annulla", null)
                            .setPositiveButton("Elimina") { _, _ ->
                                if (writeCustomPackages(readCustomPackages().filter { it.id != custom[i].id })) toast("Modello eliminato")
                                else toast("Impossibile eliminare il modello")
                            }.show()
                    }.setNegativeButton("Chiudi", null).show()
            }.setNegativeButton("Chiudi", null).show()
    }

    private fun openWorkPackage(model: WorkPackage, catalog: Map<String, PackageWork>, record: EstimateRecord, roomSession: QuickRoomSession, done: () -> Unit) {
        val root = quickPage()
        val dialog = quickPageDialog(root)
        root.addView(quickHeader(model.name, "Seleziona, quantifica e aggiungi", "Annulla") { dialog.dismiss() })
        root.addView(quickText("Solo le voci selezionate saranno aggiunte. Verifica le sovrapposizioni e ciò che è incluso nei prezzi.", 13))
        if (SmartPackages.hasBundledWork(record.items)) root.addView(quickText(
            "Attenzione: esiste già una lavorazione a pacchetto. Controlla che non comprenda le stesse opere.", 14, true))
        val history = SmartPricing(runCatching { store.smartPricingHistory(record.id) }.getOrElse { emptyList() })
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(rows) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val selected = linkedMapOf<String, PackageSelection>()
        val update = mutableListOf<() -> Unit>()
        val subtotal = quickText("Nessuna voce selezionata", 18, true)
        val apply = quickButton("Aggiungi al carrello") {}
        fun recalc() {
            selected.clear()
            update.forEach { it() }
            val result = runCatching {
                val added = SmartPackages.build(selected.values.toList(), record.items)
                val packageTotal = recalculateEstimate(EstimateRecord(calculationVersion = record.calculationVersion,
                    items = added.map { it.copy() }.toMutableList())).finalTotal
                recalculateEstimate(record.copy(items = (record.items + added).map { it.copy() }.toMutableList()))
                packageTotal
            }
            subtotal.text = if (selected.isEmpty()) "Nessuna voce selezionata"
                else result.fold({ "${selected.size} voci · ${euro(it)}" },
                    { "${selected.size} voci · Controlla quantità, prezzi e doppioni" })
            apply.isEnabled = result.isSuccess
        }
        model.codes.distinct().forEach { code ->
            val work = catalog[code]
            if (work == null) {
                rows.addView(quickText("$code · Voce non disponibile nel catalogo attuale", 13))
                return@forEach
            }
            val item = work.item
            val duplicate = record.items.any { SmartPackages.conflicts(it, item) }
            val body = SmartPricing.body(item)
            val card = MaterialCardView(this).apply { applyGe360Card() }
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
            }
            val check = CheckBox(this).apply {
                text = item.name; isEnabled = !duplicate
                isChecked = false
                minimumHeight = dp(48)
            }
            content.addView(check)
            val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
            val qty = amountField(if (body) 1.0 else null, "Quantità (${item.unit})")
            val price = amountField(work.listPrice, if (body) "Importo a corpo (€)" else "Prezzo per ${item.unit} (€)")
            var selectedRoom = ""
            if (!body) {
                fields.addView(quickText("Quantità (${item.unit})", 13))
                fields.addView(qty, lp52())
                val bases = QuickRoomMeasures.bases(item.unit, body)
                if (bases.isNotEmpty()) {
                    val roomLabel = quickText("Quantità manuale", 13)
                    fields.addView(quickButton("Da misure ambiente", secondary = true) {
                        showQuickRooms(record, roomSession, bases) { room, value ->
                            selectedRoom = room.name
                            roomLabel.text = "${room.name} · quantità proposta, modificabile"
                            qty.setText(value.toString().replace('.', ','))
                            recalc()
                        }
                    })
                    fields.addView(roomLabel)
                }
            }
            fields.addView(quickText(if (body) "Importo a corpo (€)" else "Prezzo per ${item.unit} (€)", 13))
            fields.addView(price, lp52())
            history.latest(item)?.let { sample ->
                fields.addView(quickButton("Usa storico ${euro(sample.item.unitPrice)} · ${sample.status}", secondary = true) {
                    price.setText(sample.item.unitPrice.toString().replace('.', ','))
                })
            }
            content.addView(quickText(if (duplicate) "Possibile doppione · già presente nel preventivo"
                else work.listPrice?.let { "Listino: ${euro(it)}/${item.unit}" } ?: "Prezzo da inserire · ${item.unit}", 13))
            content.addView(fields)
            card.addView(content)
            rows.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            update += {
                if (check.isChecked) selected[code] = PackageSelection(
                    work.copy(item = item.copy(room = selectedRoom)), qty.text.toString(), price.text.toString())
            }
            check.setOnCheckedChangeListener { _, checked ->
                fields.visibility = if (checked) View.VISIBLE else View.GONE
                recalc()
            }
            val watcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = recalc()
                override fun afterTextChanged(s: Editable?) = Unit
            }
            qty.addTextChangedListener(watcher); price.addTextChangedListener(watcher)
        }
        root.addView(subtotal)
        root.addView(quickButton("Salva selezione come modello", secondary = true) {
            saveCustomPackage(selected.keys.toList())
        }, LinearLayout.LayoutParams(-1, -2))
        apply.setOnClickListener {
            val result = runCatching {
                val added = SmartPackages.build(selected.values.toList(), record.items)
                recalculateEstimate(record.copy(items = (record.items + added).map { it.copy() }.toMutableList()))
                added
            }
            result.onSuccess { added ->
                fun append() {
                    record.items.addAll(added)
                    dialog.dismiss(); done(); toast("${added.size} lavorazioni aggiunte")
                }
                if (SmartPackages.hasBundledWork(record.items)) {
                    AlertDialog.Builder(this).setTitle("Verifica possibili sovrapposizioni")
                        .setMessage("Confermi che le nuove voci non sono già comprese in un prezzo a corpo presente?")
                        .setNegativeButton("Annulla", null).setPositiveButton("Conferma") { _, _ -> append() }.show()
                } else append()
            }.onFailure { toast(it.message ?: "Pacchetto non aggiunto") }
        }
        root.addView(apply, LinearLayout.LayoutParams(-1, -2))
        recalc()
        showQuickPage(dialog) { dialog.dismiss() }
    }

    private fun quickPage() = geScreen().apply { isFocusableInTouchMode = true }

    private fun quickPageDialog(root: View) = AppCompatDialog(this).apply {
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(root, ViewGroup.LayoutParams(-1, -1))
        setCancelable(false)
    }

    private fun showQuickPage(dialog: AppCompatDialog, onClose: () -> Unit) {
        dialog.setOnKeyListener { _, key, event ->
            if (key == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { onClose(); true }
            else key == KeyEvent.KEYCODE_BACK
        }
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Ge360Brand.Background))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
    }

    private fun quickText(value: String, size: Int, bold: Boolean = false) =
        geSignatureText(value, size.toFloat(), bold)

    private fun quickButton(value: String, secondary: Boolean = false, action: () -> Unit): MaterialButton =
        (if (secondary) geSecondaryButton(value, action) else gePrimaryButton(value, action)).apply {
            textSize = GeType.BODY
            minimumHeight = dp(GeTouch.MINIMUM)
        }

    private fun quickHeader(title: String, subtitle: String, closeLabel: String, close: () -> Unit): View =
        geCompactHeader(title, subtitle, closeLabel, close)

    private fun updateQuickSummary(r: EstimateRecord, subtitle: TextView, totalView: TextView) {
        totalView.text = euro(r.finalTotal)
        subtitle.text = buildString {
            append("${r.items.size} lavorazioni")
            if (r.clientName.isNotBlank()) append(" · ${r.clientName}")
            if (r.discountType != "none" || r.surchargeType != "none" || r.rounding != 0.0)
                append(" · Correzioni incluse")
            if (r.calculationVersion == 1) append(" · Calcolo storico")
        }
    }

    private fun showQuickItemActions(item: EstimateItem, record: EstimateRecord,
                                     confirmations: MutableMap<String, String>, activePriceCodes: Set<String>,
                                     roomSession: QuickRoomSession, done: () -> Unit) {
        val measured = isMeasuredItem(item)
        val ordinary = EstimateCart.canOrganize(item, activePriceCodes, measured)
        val actions = mutableListOf(if (RoomLump.isLump(item)) "Lavori e prezzo" else "Quantità e prezzo")
        if (measured) {
            actions[0] = "Apri voce collegata"
        } else {
            actions += "Dettagli"
            if (ordinary) {
                actions += "Duplica lavorazione"
                actions += "Assegna ambiente"
                if (!RoomLump.isLump(item)) actions += if (item.priceListCode.isBlank()) "Salva nel listino" else "Aggiorna prezzo nel listino"
                val index = record.items.indexOfFirst { it.ge360Id == item.ge360Id }
                if (index > 0) actions += "Sposta prima"
                if (index in 0 until record.items.lastIndex) actions += "Sposta dopo"
            }
            // Linked configurator rows retain the existing editing flow, but cannot
            // be removed or copied here: their source owns their membership.
            if (ordinary || EstimateCart.isStandaloneTechnical(item)) actions += "Rimuovi"
        }
        AlertDialog.Builder(this).setTitle(item.name).setItems(actions.toTypedArray()) { _, position ->
            when (actions[position]) {
                "Quantità e prezzo", "Lavori e prezzo", "Apri voce collegata" -> editQuickItem(item, record, confirmations, roomSession = roomSession, done = done)
                "Dettagli" -> editQuickItem(item, record, confirmations, done = done, openDetails = true)
                "Duplica lavorazione" -> {
                    val copy = EstimateCart.duplicate(item, activePriceCodes, isMeasuredItem(item))
                    if (copy == null) toast("Voce collegata: usa la gestione originale")
                    else editQuickItem(copy, record, confirmations, isNew = true, roomSession = roomSession, done = {
                        record.items.add(copy); done()
                    })
                }
                "Salva nel listino", "Aggiorna prezzo nel listino" -> confirmListPrice(item)
                "Assegna ambiente" -> {
                    val input = EditText(this).apply {
                        hint = "Es. Bagno, Cucina, Camera"
                        setText(item.room)
                        isSingleLine = true
                    }
                    val wrapper = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(18), dp(8), dp(18), dp(8))
                        addView(quickText("Organizza la voce senza cambiare la sezione del documento.", 13))
                        addView(input, lp52())
                    }
                    AlertDialog.Builder(this).setTitle("Ambiente della lavorazione")
                        .setView(wrapper).setNegativeButton("Annulla", null)
                        .setNeutralButton("Nessun ambiente") { _, _ -> item.room = ""; done() }
                        .setPositiveButton("Applica") { _, _ -> item.room = input.text.toString().trim(); done() }.show()
                }
                "Sposta prima" -> { EstimateCart.move(record.items, item.ge360Id, -1); done() }
                "Sposta dopo" -> { EstimateCart.move(record.items, item.ge360Id, 1); done() }
                "Rimuovi" -> AlertDialog.Builder(this).setTitle("Rimuovere la lavorazione?")
                    .setMessage(item.name).setNegativeButton("Annulla", null)
                    .setPositiveButton("Rimuovi") { _, _ -> record.items.remove(item); done() }.show()
            }
        }.setNegativeButton("Chiudi", null).show()
    }

    private fun confirmListPrice(item: EstimateItem) {
        val prices = store.priceList()
        if (!EstimateCart.canOrganize(item, prices.map { it.code }.toSet(), isMeasuredItem(item))) {
            toast("Voce collegata o non disponibile nel listino"); return
        }
        if (!item.unitPrice.isFinite() || item.unitPrice < 0 || item.name.isBlank()) {
            toast("Controlla nome e prezzo"); return
        }
        val previous = prices.firstOrNull { it.code == item.priceListCode }
        if (previous != null && (previous.unit != item.unit ||
                SmartPricing.body(EstimateItem(unit = previous.unit, priceMode = previous.priceMode)) != SmartPricing.body(item) ||
                previous.name != item.name)) {
            toast("Nome o unità diversi: crea una nuova voce di listino"); return
        }
        if (previous == null && prices.any { it.name.trim().equals(item.name.trim(), true) &&
                it.unit == item.unit && SmartPricing.body(EstimateItem(unit = it.unit, priceMode = it.priceMode)) == SmartPricing.body(item) }) {
            toast("Una voce con questo nome e unità è già nel listino"); return
        }
        val message = if (previous == null)
            "${item.name} · ${euro(item.unitPrice)}/${item.unit}\nSalva nome, categoria, unità e prezzo. Descrizione e note restano nel preventivo."
        else "${item.name}\nPrima: ${previous.suggestedPrice?.let(::euro) ?: "non impostato"}\nNuovo: ${euro(item.unitPrice)}/${item.unit}"
        AlertDialog.Builder(this).setTitle("Conferma modifica listino")
            .setMessage(message + "\n\nModifica indipendente dal carrello, valida anche se annulli il preventivo. I preventivi esistenti non cambiano.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Conferma") { _, _ ->
                runCatching {
                    if (previous == null) store.insertSmartListWork(item) else store.confirmSmartListPrice(previous, item.unitPrice)
                }.onSuccess { toast("Listino aggiornato") }
                    .onFailure { toast(it.message ?: "Listino non aggiornato") }
            }.show()
    }

    private fun activeListPrices(): List<PriceEntry> = store.priceList().filter { BathroomTemplate.offerable(it.code) }

    private fun isMeasuredItem(item: EstimateItem): Boolean =
        item.internalNote.contains(MeasuredEstimateDraftV1.SOURCE_MARKER) ||
            store.metricProvenance(item.ge360Id) != null

    private fun pickQuickWork(r: EstimateRecord, confirmations: MutableMap<String, String>, roomSession: QuickRoomSession, done: () -> Unit) {
        val prices = store.priceList().filter { BathroomTemplate.offerable(it.code) }
        val history = SmartPricing(runCatching { store.smartPricingHistory(r.id) }.getOrElse {
            toast("Storico prezzi non disponibile: puoi usare il listino o inserire un prezzo")
            emptyList()
        })
        val custom = history.customWorks()
        val pricedCodes = prices.map { it.code }.toSet()
        val technical = StandardWorkCatalog.entries.associateBy { it.code }
        val entries = prices.map {
            QuickWorkChoice(it.code, it.name, QuickEstimateInput.catalogCategory(it.code, it.category),
                it.unit, it.suggestedPrice, it.category + " " + technical[it.code]?.searchableText().orEmpty())
        } + StandardWorkCatalog.entries.filter { it.code !in pricedCodes }.map {
            QuickWorkChoice(it.code, it.title, QuickEstimateInput.catalogCategory(it.code, it.group),
                it.unit, null, it.searchableText())
        }
        val allEntries = entries + custom.map { (code, saved) ->
            QuickWorkChoice(code, saved.item.name, QuickEstimateInput.catalogCategory("", saved.item.category),
                saved.item.unit, null, saved.item.description)
        }
        val categoryCards = QuickEstimateInput.categoryCounts(allEntries)
        var selectedCategory: String? = null
        var browsing = true
        val preferences = getSharedPreferences("quick_estimate_ui", MODE_PRIVATE)
        var recent = preferences.getString("recent_codes", "").orEmpty().split("|")
        var favorites = preferences.getStringSet("favorite_codes", emptySet()).orEmpty().toSet()
        var scope = QuickEstimateInput.Scope.ALL
        val root = quickPage()
        val dialog = quickPageDialog(root)
        var added = 0
        // Figma "PV·1": si spuntano quante lavorazioni si vuole, poi quantita' e prezzi tutti insieme.
        val chosen = linkedMapOf<String, QuickWorkChoice>()
        root.addView(gePageTitle((r.title.ifBlank { r.clientName }.ifBlank { "Preventivo" } + " · preventivo")
            .uppercase(Locale.ITALIAN), "Aggiungi lavorazioni") { dialog.dismiss() })
        val query = geSearchInput("Cerca qualsiasi lavorazione…").apply {
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            textSize = 17f
        }
        root.addView(query, lp52())
        lateinit var redraw: () -> Unit
        val scopes = listOf("Tutte", "Preferiti", "Recenti", "Abbinati")
        root.addView(geFilterRow(scopes, "Tutte") { selected ->
            scope = when (selected) {
                "Preferiti" -> QuickEstimateInput.Scope.FAVORITES
                "Recenti" -> QuickEstimateInput.Scope.RECENT
                "Abbinati" -> QuickEstimateInput.Scope.RELATED
                else -> QuickEstimateInput.Scope.ALL
            }
            selectedCategory = null
            redraw()
        })
        val categoryBack = quickButton("← Tutte le categorie", secondary = true) {
            selectedCategory = null
            redraw()
        }.apply { visibility = View.GONE }
        root.addView(categoryBack, LinearLayout.LayoutParams(-1, -2))
        val summary = quickText("", 13)
        root.addView(summary)
        var visible = emptyList<QuickWorkChoice>()
        val rows = object : BaseAdapter() {
            override fun getCount() = if (browsing) categoryCards.size else visible.size
            override fun getItem(position: Int): Any = if (browsing) categoryCards[position] else visible[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                if (browsing) {
                    val (name, count) = categoryCards[position]
                    return quickWorkCard(name, "", "$count lavorazioni", "›", "", null)
                }
                val choice = visible[position]
                val starred = choice.code in favorites
                // La stessa lavorazione si puo' rifare in un'altra stanza: si dice solo dove c'e' gia'.
                val present = MultiWorkCart.presentIn(r.items, choice.code)
                return selectableWorkRow(choice.name,
                    WorkDescriptions.short(choice.code, choice.name).ifBlank { choice.category } + " · " + choice.unit +
                        (if (choice.code in custom) " · Da storico" else if (choice.code in recent) " · Recente" else "") +
                        (if (present.isEmpty()) "" else "\nGià in: " + present.joinToString(", ")),
                    choice.price?.let { "${euro(it)}/${choice.unit}" }
                        ?: custom[choice.code]?.let { "${euro(it.item.unitPrice)}/${choice.unit}" } ?: "Prezzo da mettere",
                    choice.code in chosen, starred) {
                    favorites = QuickEstimateInput.toggleFavorite(favorites, choice.code)
                    preferences.edit().putStringSet("favorite_codes", favorites.toSet()).apply()
                    redraw()
                }
            }
        }
        val list = ListView(this).apply { adapter = rows; divider = null; dividerHeight = 0 }
        val empty = quickText("Nessun risultato.\nProva un altro termine o una voce libera.", 16).apply {
            gravity = Gravity.CENTER; setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(android.widget.FrameLayout(this).apply {
            addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(empty, android.widget.FrameLayout.LayoutParams(-1, -1))
            list.emptyView = empty
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        // Barra in basso (PV·1): quante sono spuntate, "Deseleziona", "Avanti con N".
        val chosenLabel = quickText("", 14, true)
        val clearLink = geSignatureText("Deseleziona", GeType.BODY, true).apply {
            setTextColor(Ge360Brand.Accent)
            isClickable = true
            setPadding(dp(8), dp(8), 0, dp(8))
        }
        lateinit var finish: MaterialButton
        fun buildItem(choice: QuickWorkChoice): MultiWorkCart.Picked {
            val standard = StandardWorkCatalog.entries.firstOrNull { it.code == choice.code }
            val price = prices.firstOrNull { it.code == choice.code }
            val saved = custom[choice.code]
            val item = saved?.item?.let {
                EstimateItem(ge360Id = UUID.randomUUID().toString(), name = it.name, category = it.category,
                    unit = it.unit, priceMode = it.priceMode, description = it.description, unitPrice = it.unitPrice)
            } ?: standard?.toEstimateItem() ?: EstimateItem(
                ge360Id = UUID.randomUUID().toString(), priceListCode = choice.code,
                category = price?.category ?: choice.category, name = choice.name, unit = choice.unit,
                priceMode = price?.priceMode ?: "unit")
            var source = if (saved != null) "Ultimo preventivo" else ""
            if (price != null) {
                item.unit = price.unit
                item.priceMode = price.priceMode
                item.unitPrice = price.suggestedPrice ?: 0.0
                source = if ((price.suggestedPrice ?: 0.0) > 0.0) "Listino" else ""
            } else if (saved == null) {
                history.latest(item)?.let { item.unitPrice = it.item.unitPrice; source = "Ultimo preventivo" }
            }
            if (MultiWorkCart.isLump(item)) item.quantity = 1.0 else if (item.quantity <= 0.0) item.quantity = 0.0
            item.description = WorkDescriptions.forItem(choice.code, item.name, item.description)
            return MultiWorkCart.Picked(choice.code, item, source)
        }
        fun updateBar() {
            val n = chosen.size
            chosenLabel.text = when (n) { 0 -> "Tocca le lavorazioni da aggiungere"; 1 -> "1 selezionata"; else -> "$n selezionate" }
            clearLink.visibility = if (n == 0) View.GONE else View.VISIBLE
            finish.text = when (n) { 0 -> if (added > 0) "Fatto ($added)" else "Fatto"; 1 -> "Avanti con 1 lavorazione"
                else -> "Avanti con $n lavorazioni" }
        }
        finish = quickButton("Fatto") {
            if (chosen.isEmpty()) { dialog.dismiss(); return@quickButton }
            val picked = chosen.values.map(::buildItem).toMutableList()
            reviewPickedWorks(r, picked) { items ->
                r.items += items
                recent = (chosen.keys.toList() + recent).filter { it.isNotBlank() }.distinct().take(20)
                preferences.edit().putString("recent_codes", recent.joinToString("|")).apply()
                added += items.size
                chosen.clear()
                done()
                dialog.dismiss()
                toast(if (items.size == 1) "Aggiunta 1 lavorazione" else "Aggiunte ${items.size} lavorazioni")
            }
        }
        clearLink.setOnClickListener { chosen.clear(); updateBar(); redraw() }
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), 0)
            addView(chosenLabel, LinearLayout.LayoutParams(0, -2, 1f))
            addView(clearLink)
        })
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(quickButton("+ Voce libera", secondary = true) {
                val item = EstimateItem(ge360Id = UUID.randomUUID().toString(), name = "")
                editQuickItem(item, r, confirmations, isNew = true, priceMissing = true, roomSession = roomSession) {
                    r.items += item; added++; updateBar(); redraw(); done()
                }
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            addView(finish, LinearLayout.LayoutParams(0, -2, 2f))
        })
        updateBar()
        redraw = {
            val searchText = query.text.toString()
            browsing = QuickEstimateInput.browsingCategories(searchText, selectedCategory, scope)
            visible = QuickEstimateInput.search(allEntries, searchText,
                selectedCategory ?: "Tutte", recent, favorites, scope, SmartPricing.relatedCodes(r.items))
            categoryBack.visibility = if (selectedCategory == null) View.GONE else View.VISIBLE
            query.hint = selectedCategory?.let { "Cerca in $it…" } ?: "Cerca qualsiasi lavorazione…"
            empty.text = when (scope) {
                QuickEstimateInput.Scope.FAVORITES -> "Nessun preferito qui.\nTocca la stella in Tutte per aggiungerne."
                QuickEstimateInput.Scope.RECENT -> "Nessuna lavorazione recente per questo filtro."
                QuickEstimateInput.Scope.RELATED -> "Nessun abbinamento disponibile."
                else -> "Nessun risultato.\nProva un altro termine o una voce libera."
            }
            summary.text = if (browsing) "${categoryCards.size} categorie · $added aggiunte"
                else "${selectedCategory ?: "Lavorazioni"} · ${visible.size} risultati · $added aggiunte"
            rows.notifyDataSetChanged()
        }
        query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = redraw()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        query.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
                    .hideSoftInputFromWindow(query.windowToken, 0)
                query.clearFocus(); true
            } else false
        }
        list.setOnItemClickListener { _, _, position, _ ->
            if (browsing) {
                selectedCategory = categoryCards.getOrNull(position)?.first ?: return@setOnItemClickListener
                redraw()
                list.setSelection(0)
                return@setOnItemClickListener
            }
            val choice = visible.getOrNull(position) ?: return@setOnItemClickListener
            MultiWorkCart.toggle(chosen, choice.code) { choice }
            updateBar()
            rows.notifyDataSetChanged()
        }
        redraw()
        showQuickPage(dialog) {
            if (selectedCategory != null) {
                selectedCategory = null
                redraw()
                list.setSelection(0)
            } else dialog.dismiss()
        }
    }

    private fun editQuickItem(
        item: EstimateItem, record: EstimateRecord, confirmations: MutableMap<String, String>,
        isNew: Boolean = false, priceMissing: Boolean = false, openDetails: Boolean = false,
        historical: SavedWorkPrice? = null, roomSession: QuickRoomSession? = null, commandPrice: Double? = null, done: () -> Unit
    ) {
        if (isMeasuredItem(item)) {
            editItem(item, confirmations, done = done)
            return
        }
        // Ambiente a corpo: si riapre con i suoi lavori e il prezzo unico. "Dettagli" resta la scheda completa.
        if (RoomLump.isLump(item) && !openDetails) {
            RoomLumpConfigurator.show(this, activeListPrices(), EstimateCart.rooms(record.items), item) { edited ->
                item.room = edited.room; item.description = edited.description; item.unitPrice = edited.unitPrice
                item.internalNote = edited.internalNote; item.unit = edited.unit; item.priceMode = edited.priceMode
                item.quantity = edited.quantity; item.total = edited.total
                done()
            }
            return
        }
        fun validTrial(value: EstimateItem): Boolean {
            val trial = record.copy(items = record.items.map {
                if (it.ge360Id == item.ge360Id) value.copy() else it.copy()
            }.toMutableList().apply { if (isNew) add(value.copy()) })
            return runCatching { recalculateEstimate(trial); check(EstimateUxAudit.validTotals(trial)) }.isSuccess
        }
        fun applyDetails(draft: EstimateItem): Boolean {
            if (!validTrial(draft)) {
                toast("Importi non validi: controlla quantità e prezzo")
                return false
            }
            item.name = draft.name; item.unit = draft.unit; item.quantity = draft.quantity
            item.unitPrice = draft.unitPrice; item.priceMode = draft.priceMode
            item.category = draft.category; item.room = draft.room; item.section = draft.section
            item.description = draft.description; item.internalNote = draft.internalNote
            item.included = draft.included; item.optional = draft.optional
            return true
        }
        if (openDetails) {
            val draft = item.copy()
            editItem(draft, confirmations, priceMissing = priceMissing) {
                if (applyDetails(draft)) done()
            }
            return
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(8))
        }
        val name = EditText(this).apply {
            hint = "Nome lavorazione"; isSingleLine = true; setText(item.name)
        }
        if (item.priceListCode.isBlank()) {
            root.addView(name, lp52())
            root.addView(quickText("Specifica nel nome: solo manodopera, sola fornitura o fornitura e posa, se pertinente.", 12))
        } else root.addView(TextView(this).apply { text = item.name; setTypeface(typeface, Typeface.BOLD) })
        val quantity = amountField(item.quantity.takeUnless { it <= 0 && SimpleEstimatePricing.isToDefine(item) }, "Quantità")
        val price = amountField(if (priceMissing || (SimpleEstimatePricing.isToDefine(item) && item.unitPrice <= 0)) null else item.unitPrice, "Prezzo €")
        if (commandPrice != null) {
            price.keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789,.")
            price.setText(EconomicEngine.decimal(commandPrice).toPlainString().replace('.', ','))
        }
        if (isNew && item.priceListCode.isNotBlank()) root.addView(geSignatureText(
            if (priceMissing) "Prezzo facoltativo in bozza." else "Prezzo iniziale · modificabile per questo preventivo.",
            GeType.BODY_SM))
        // Source-owned quantities remain on their dedicated, protected workflow.
        val canChangeMode = EstimateCart.canOrganize(item, store.priceList().map { it.code }.toSet(), false) ||
            EstimateCart.isStandaloneTechnical(item)
        if (canChangeMode) root.addView(geSignatureText("Quantità e prezzo facoltativi in bozza", GeType.BODY_SM))
        val mode = SmartEstimateMode(item, if (priceMissing) "" else price.text.toString())
        val units = (EstimateStore.UNITS + item.unit).distinct().filterNot { it in listOf("corpo", "forfait") }
        val unit = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, units)
            setSelection(units.indexOf(item.unit).takeIf { it >= 0 } ?: units.indexOf("m²").coerceAtLeast(0))
            isEnabled = canChangeMode
        }
        fun selectedUnit() = if (mode.body) {
            if (SmartPricing.body(item)) item.unit else "corpo"
        } else units.getOrElse(unit.selectedItemPosition) { "m²" }
        val bodyButton = quickButton("A corpo", secondary = true) {}
        val measureButton = quickButton("A misura", secondary = true) {}
        if (canChangeMode) root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(bodyButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            addView(measureButton, LinearLayout.LayoutParams(0, -2, 1f))
        }) else root.addView(quickText(if (mode.body) "A corpo · voce collegata" else "A misura · voce collegata", 13))
        var appliedHistoryText: String? = null
        val historyButton = historical?.let { sample ->
            quickButton("Usa storico: ${euro(sample.item.unitPrice)}", secondary = true) {
                val selected = selectedUnit()
                val current = item.copy(name = name.text.toString().trim(), unit = selected,
                    priceMode = if (mode.body) "body" else "unit")
                if (SmartPricing.key(current) != SmartPricing.key(sample.item)) {
                    toast("Nome, unità o ambito cambiati: verifica il prezzo manualmente")
                } else {
                    val value = sample.item.unitPrice.toString().replace('.', ',')
                    appliedHistoryText = value
                    price.setText(value)
                }
            }.also {
                val date = java.text.SimpleDateFormat("dd/MM/yyyy", Locale.ITALY).format(java.util.Date(sample.at))
                root.addView(quickText("Ultimo prezzo salvato · ${sample.status} · $date. Verifica materiali e condizioni.", 12))
                root.addView(it, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val preview = TextView(this).apply { textSize = 17f; setPadding(0, dp(8), 0, dp(8)) }
        val quantityLabel = TextView(this).apply { text = "Quantità" }
        val priceLabel = TextView(this)
        if (canChangeMode) root.addView(unit, lp52())
        quantity.textSize = 22f; price.textSize = 22f
        quantity.setSelectAllOnFocus(true); price.setSelectAllOnFocus(true)
        val quantityBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(quantityLabel); addView(quantity, lp52())
        }
        val priceBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(priceLabel); addView(price, lp52())
        }
        // Never attach provisional quantities to source-owned rows.
        val usableRoomSession = roomSession?.takeIf {
            EstimateCart.canOrganize(item, store.priceList().map { it.code }.toSet(), false) ||
                (item.priceListCode.startsWith("CAP-") && EstimateCart.isStandaloneTechnical(item))
        }
        var pendingRoom = item.room
        var appliedRoomUnit: String? = null
        var lastMeasuredUnit = units.getOrElse(unit.selectedItemPosition) { "m²" }
        val roomLabel = quickText("", 13)
        val roomMeasureButton = quickButton("Da misure ambiente", secondary = true) {
            val selected = selectedUnit()
            val bases = QuickRoomMeasures.bases(selected, mode.body)
            if (usableRoomSession != null && bases.isNotEmpty()) showQuickRooms(record, usableRoomSession, bases) { room, value ->
                pendingRoom = room.name
                appliedRoomUnit = selected
                quantity.setText(value.toString().replace('.', ','))
            }
        }
        if (usableRoomSession != null) {
            root.addView(roomMeasureButton, LinearLayout.LayoutParams(-1, -2))
            root.addView(roomLabel)
        }
        val wide = resources.configuration.screenWidthDp >= 360 && resources.configuration.fontScale <= 1.25f
        root.addView(LinearLayout(this).apply {
            orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (wide) {
                addView(quantityBox, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                addView(priceBox, LinearLayout.LayoutParams(0, -2, 1f))
            } else {
                addView(quantityBox, LinearLayout.LayoutParams(-1, -2))
                addView(priceBox, LinearLayout.LayoutParams(-1, -2))
            }
        })
        root.addView(MaterialCardView(this).apply {
            applyGe360Card()
            addView(preview.apply { textSize = 22f; setTypeface(typeface, Typeface.BOLD); setPadding(dp(12), dp(12), dp(12), dp(12)) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        if (!item.included || item.optional) root.addView(TextView(this).apply {
            text = "Voce fuori totale · modifica nelle opzioni dettagliate"
        })
        fun candidate(): EstimateItem? {
            val missingPrice = price.text.isBlank()
            val missingQty = !mode.body && quantity.text.isBlank()
            if (canChangeMode && (missingPrice || missingQty)) {
                val draft = item.copy(name = name.text.toString().trim(), room = pendingRoom)
                val pricing = if (mode.body) SimplePriceMode.LUMP_SUM else SimplePriceMode.MEASURED
                return runCatching {
                    SimpleEstimatePricing.applyDraft(draft, pricing, quantity.text.toString(), selectedUnit(), price.text.toString())
                    draft.apply { included = item.included; optional = item.optional }
                }.getOrNull()
            }
            val value = QuickEstimateInput.number(price.text.toString()) ?: return null
            val q = if (mode.body) {
                if (!isNew && SmartPricing.body(item)) item.quantity else 1.0
            } else QuickEstimateInput.number(quantity.text.toString()) ?: return null
            if (!EstimateUxAudit.validInput(q, value, mode.body)) return null
            return item.copy(name = name.text.toString().trim(), unit = selectedUnit(),
                quantity = q, unitPrice = value, room = pendingRoom,
                internalNote = SimpleEstimatePricing.withMarker(item.internalNote, false),
                priceMode = if (!canChangeMode) item.priceMode else if (mode.body) "body" else "unit")
        }
        fun redraw() {
            val selected = selectedUnit()
            val body = mode.body
            bodyButton.text = if (body) "✓ A corpo" else "A corpo"
            measureButton.text = if (!body) "✓ A misura" else "A misura"
            bodyButton.isSelected = body
            measureButton.isSelected = !body
            unit.visibility = if (body) View.GONE else View.VISIBLE
            quantityBox.visibility = if (body) View.GONE else View.VISIBLE
            roomMeasureButton.visibility = if (usableRoomSession != null && QuickRoomMeasures.bases(selected, body).isNotEmpty()) View.VISIBLE else View.GONE
            roomLabel.text = pendingRoom.takeIf { it.isNotBlank() }?.let { "Ambiente: $it" } ?: ""
            roomLabel.visibility = if (usableRoomSession != null && pendingRoom.isNotBlank()) View.VISIBLE else View.GONE
            if (!body && lastMeasuredUnit != selected) {
                lastMeasuredUnit = selected
                appliedHistoryText = null
                if (appliedRoomUnit != null && appliedRoomUnit != selected) {
                    appliedRoomUnit = null
                    quantity.setText("")
                }
                // A price per m² must not silently become a price per hour.
                if (price.text.isNotEmpty()) price.setText("")
            }
            if (historical != null) {
                val current = item.copy(name = name.text.toString().trim(), unit = selected,
                    priceMode = if (body) "body" else "unit")
                val sameScope = SmartPricing.key(current) == SmartPricing.key(historical.item)
                historyButton?.isEnabled = sameScope
                if (!sameScope && appliedHistoryText != null) {
                    val applied = appliedHistoryText
                    appliedHistoryText = null
                    if (price.text.toString() == applied) {
                        price.setText("")
                        return
                    }
                }
            }
            quantityLabel.text = "Quantità ($selected)"
            priceLabel.text = if (body) "Importo a corpo (€)" else "Prezzo per $selected (€)"
            val previewItem = candidate()
            val line = previewItem?.let { runCatching { calculateItemTotal(it, record.calculationVersion) }.getOrNull() }
            preview.text = if (previewItem != null && SimpleEstimatePricing.isToDefine(previewItem)) SimpleEstimatePricing.pendingLabel(previewItem) else if (line == null) { if (body) "Inserisci un importo valido" else "Inserisci quantità e prezzo validi" } else "Totale voce: ${euro(line)}"
        }
        fun switchMode(body: Boolean) {
            if (!canChangeMode || mode.body == body) return
            val restored = mode.switchTo(body, price.text.toString())
            // Prices are never reinterpreted from unit to lump sum, or vice versa.
            appliedHistoryText = null
            price.setText(restored)
            redraw()
        }
        bodyButton.setOnClickListener { switchMode(true) }
        measureButton.setOnClickListener { switchMode(false) }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = redraw()
            override fun afterTextChanged(s: Editable?) = Unit
        }
        quantity.addTextChangedListener(watcher); price.addTextChangedListener(watcher)
        name.addTextChangedListener(watcher)
        unit.onItemSelectedListener = Selected { redraw() }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (isNew) "Aggiungi voce" else "Modifica rapida")
            .setView(ScrollView(this).apply { addView(root) })
            .setPositiveButton(if (isNew) "Aggiungi" else "Applica", null)
            .setNeutralButton("Dettagli", null).setNegativeButton("Annulla", null).create()
        fun applyCandidate(value: EstimateItem) {
            item.name = value.name; item.unit = value.unit; item.quantity = value.quantity
            item.unitPrice = value.unitPrice; item.priceMode = value.priceMode; item.room = value.room
            item.internalNote = value.internalNote
        }
        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (isNew) {
                val focus = if (item.name.isBlank()) name else if (quantityBox.visibility == View.VISIBLE) quantity else price
                focus.requestFocus()
                dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = candidate()
                if (value == null || value.name.isBlank()) {
                    toast(if (mode.body) "Inserisci nome e importo validi (anche zero esplicito)" else "Inserisci nome, quantità e prezzo validi (anche zero esplicito)"); return@setOnClickListener
                }
                if (!validTrial(value)) {
                    toast("Importi non validi: controlla quantità e prezzo"); return@setOnClickListener
                }
                applyCandidate(value)
                dialog.dismiss()
                done()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val valid = candidate()
                val draft = valid ?: item.copy(name = name.text.toString().trim(), unit = selectedUnit(),
                    priceMode = if (!canChangeMode) item.priceMode else if (mode.body) "body" else "unit",
                    quantity = if (mode.body) 1.0 else QuickEstimateInput.number(quantity.text.toString()) ?: 0.0,
                    unitPrice = QuickEstimateInput.number(price.text.toString()) ?: 0.0, room = pendingRoom)
                // Detailed editor works on a copy: cancel never changes the estimate.
                editItem(draft, confirmations, priceMissing = QuickEstimateInput.number(price.text.toString()) == null) {
                    if (applyDetails(draft)) { dialog.dismiss(); done() }
                }
            }
        }
        redraw()
        if (commandPrice != null) {
            commandPreview = dialog
            dialog.setOnDismissListener { commandPreview = null }
        }
        dialog.show()
    }

    private fun editQuickAdjustments(record: EstimateRecord, done: () -> Unit) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val types = listOf("none", "percent", "fixed")
        fun typeField(value: String) = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item,
                listOf("Nessuno", "Percentuale (%)", "Importo fisso (€)"))
            setSelection(types.indexOf(value).coerceAtLeast(0))
        }
        fun label(value: String) = TextView(this).apply { text = value }
        val dt = typeField(record.discountType)
        val st = typeField(record.surchargeType)
        val discount = amountField(record.discountValue, "Sconto")
        val surcharge = amountField(record.surchargeValue, "Maggiorazione")
        val rounding = amountField(record.rounding, "Arrotondamento €", true)
        root.addView(label("Sconto")); root.addView(dt, lp52()); root.addView(discount, lp52())
        root.addView(label("Maggiorazione")); root.addView(st, lp52()); root.addView(surcharge, lp52())
        root.addView(label("Arrotondamento (+/- €)")); root.addView(rounding, lp52())
        val dialog = GeSheetBuilder(this).setTitle("Correzioni del totale")
            .setView(ScrollView(this).apply { addView(root) }).setPositiveButton("Applica", null)
            .setNegativeButton("Annulla", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val d = QuickEstimateInput.number(discount.text.toString())
                val s = QuickEstimateInput.number(surcharge.text.toString())
                val a = QuickEstimateInput.number(rounding.text.toString(), signed = true)
                if (d == null || s == null || a == null) { toast("Importi non validi"); return@setOnClickListener }
                val trial = record.copy(items = record.items.map { it.copy() }.toMutableList(),
                    discountType = types[dt.selectedItemPosition], discountValue = d,
                    surchargeType = types[st.selectedItemPosition], surchargeValue = s, rounding = a)
                if (runCatching { recalculateEstimate(trial) }.isFailure) {
                    toast("Correzioni non valide"); return@setOnClickListener
                }
                record.discountType = trial.discountType; record.discountValue = d
                record.surchargeType = trial.surchargeType; record.surchargeValue = s; record.rounding = a
                dialog.dismiss(); done()
            }
        }
        dialog.show()
    }

    private fun editItem(
        item: EstimateItem,
        metricConfirmations: MutableMap<String, String> = mutableMapOf(),
        priceMissing: Boolean = false,
        done: () -> Unit
    ) {
        val measuredOrigin = store.metricProvenance(item.ge360Id)
        val isMeasured = measuredOrigin != null ||
            item.internalNote.contains(MeasuredEstimateDraftV1.SOURCE_MARKER)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        fun f(value: String, hintText: String) = EditText(this).apply {
            setText(value); hint = hintText; isSingleLine = true
        }
        fun label(textValue: String) = TextView(this).apply {
            text = textValue
            setTypeface(typeface, Typeface.BOLD)
            textSize = 12f
            setPadding(0, dp(7), 0, 0)
        }

        val name = f(item.name, "Lavorazione")
        val category = f(item.category, "Categoria")
        val room = f(item.room, "Ambiente / stanza")
        val quantity = amountField(item.quantity.takeUnless { it <= 0 && SimpleEstimatePricing.isToDefine(item) }, "Quantità")
        val price = amountField(if (priceMissing || (SimpleEstimatePricing.isToDefine(item) && item.unitPrice <= 0)) null else item.unitPrice, "Prezzo")
        val canChangeMode = !isMeasured && (EstimateCart.canOrganize(item, store.priceList().map { it.code }.toSet(), false) ||
            EstimateCart.isStandaloneTechnical(item))
        val mode = SmartEstimateMode(item, if (priceMissing) "" else price.text.toString())
        val units = (EstimateStore.UNITS + item.unit).distinct().filterNot { it in listOf("corpo", "forfait") }
        val unit = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, units)
            setSelection(units.indexOf(item.unit).takeIf { it >= 0 } ?: units.indexOf("m²").coerceAtLeast(0))
            isEnabled = canChangeMode
        }
        fun selectedUnit() = if (!canChangeMode) item.unit else if (mode.body) {
            if (SmartPricing.body(item)) item.unit else "corpo"
        } else units.getOrElse(unit.selectedItemPosition) { "m²" }
        val bodyButton = quickButton("A corpo", secondary = true) {}
        val measureButton = quickButton("A misura", secondary = true) {}
        val quantityLabel = label("Quantità")
        val unitLabel = label("Unità")
        val priceLabel = label("Prezzo")
        var lastMeasuredUnit = units.getOrElse(unit.selectedItemPosition) { "m²" }
        fun redrawMode() {
            val body = mode.body
            bodyButton.text = if (body) "✓ A corpo" else "A corpo"
            measureButton.text = if (!body) "✓ A misura" else "A misura"
            bodyButton.isSelected = body
            measureButton.isSelected = !body
            quantityLabel.visibility = if (body) View.GONE else View.VISIBLE
            quantity.visibility = quantityLabel.visibility
            unitLabel.visibility = if (!body && canChangeMode) View.VISIBLE else View.GONE
            unit.visibility = unitLabel.visibility
            priceLabel.text = if (body) "Importo a corpo (€)" else "Prezzo per ${selectedUnit()} (€)"
            if (!body && canChangeMode && lastMeasuredUnit != selectedUnit()) {
                lastMeasuredUnit = selectedUnit()
                quantity.setText("")
                price.setText("")
            }
        }
        fun switchMode(nextBody: Boolean) {
            if (!canChangeMode || mode.body == nextBody) return
            price.setText(mode.switchTo(nextBody, price.text.toString()))
            redrawMode()
        }
        bodyButton.setOnClickListener { switchMode(true) }
        measureButton.setOnClickListener { switchMode(false) }
        unit.onItemSelectedListener = Selected { redrawMode() }
        val section = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, SECTION_VALUES_UI)
            setSelection(SECTION_VALUES_UI.indexOf(item.section).let { if (it >= 0) it else 0 })
        }
        val description = EditText(this).apply {
            hint = "Descrizione tecnica visibile al cliente"
            setText(item.description)
            minLines = 4
            gravity = Gravity.TOP
        }
        val internalNote = EditText(this).apply {
            hint = "Nota interna — non viene condivisa con il cliente"
            setText(item.internalNote)
            minLines = 2
            gravity = Gravity.TOP
        }
        val included = CheckBox(this).apply { text = "Inclusa nel totale"; isChecked = item.included }
        val optional = CheckBox(this).apply { text = "Opzionale / fuori totale"; isChecked = item.optional }
        val confirmedMeasuredPrice = CheckBox(this).apply {
            text = "Confermo di aver ricontrollato quantità, detrazioni e prezzo " +
                "prima di modificare l'importo o includere nel totale."
        }
        val confirmationReason = EditText(this).apply {
            hint = "Motivo della revisione economica (almeno 8 caratteri)"
            minLines = 2
        }
        if (isMeasured) {
            // Preserve the immutable source reference: changing scope/quantity requires
            // removal and a new confirmation from the source floor plan.
            room.isEnabled = false
            quantity.isEnabled = false
            unit.isEnabled = false
            internalNote.isEnabled = false
            root.addView(TextView(this).apply {
                text = "VOCE IMPORTATA DAL RILIEVO · geometria e quantità sono " +
                    "una fotografia confermata. Per cambiare i metri riparti dal rilievo; " +
                    "controlla che muri e aperture siano ancora corretti."
                textSize = 12f
                setPadding(0, dp(8), 0, dp(8))
            })
        }

        listOf(
            "Lavorazione" to name,
            "Categoria" to category,
            "Ambiente" to room
        ).forEach { (l, v) -> root.addView(label(l)); root.addView(v, lp52()) }
        if (canChangeMode) root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(bodyButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
            addView(measureButton, LinearLayout.LayoutParams(0, -2, 1f))
        }) else root.addView(quickText(if (mode.body) "A corpo · voce collegata" else "A misura · ${item.unit} · voce collegata", 13))
        root.addView(quantityLabel); root.addView(quantity, lp52())
        root.addView(unitLabel); root.addView(unit, lp52())
        root.addView(priceLabel); root.addView(price, lp52())
        root.addView(label("Sezione documento")); root.addView(section, lp52())
        redrawMode()
        root.addView(label("Descrizione tecnica / capitolato"))
        root.addView(description, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(128)))
        root.addView(label("Nota interna"))
        root.addView(internalNote, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(82)))
        root.addView(included, lp52())
        root.addView(optional, lp52())
        if (isMeasured) {
            root.addView(confirmedMeasuredPrice)
            root.addView(confirmationReason)
            if (measuredOrigin?.trust != MetricProvenanceV2.TRUST_VERIFIED)
                root.addView(TextView(this).apply {
                    text = "PROVENIENZA LEGACY NON VERIFICATA: " +
                        "non è consentito cambiare prezzo o includere la voce. " +
                        "Occorre ripetere la selezione dal rilievo."
                    textSize = 12f
                })
        }

        val isTechnical = item.priceListCode.startsWith(StandardWorkCatalog.PREFIX) ||
            item.priceListCode.startsWith(BathroomWorkCatalog.PREFIX) ||
            GuidedWorkCatalog.isGuidedCode(item.priceListCode)
        val dialog = GeSheetBuilder(this)
            .setTitle(if (isTechnical) "Voce tecnica ${item.priceListCode}" else "Voce preventivo")
            .setView(ScrollView(this).apply { addView(root) })
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (name.text.toString().isBlank()) { name.error = "Nome obbligatorio"; return@setOnClickListener }
                val blankPrice = canChangeMode && price.text.isBlank()
                val blankQty = canChangeMode && !mode.body && quantity.text.isBlank()
                val newPrice = if (blankPrice) 0.0 else QuickEstimateInput.number(price.text.toString())
                if (newPrice == null) { price.error = "Inserisci un prezzo valido"; return@setOnClickListener }
                val newUnit = selectedUnit()
                val body = mode.body
                val newQuantity = if (isMeasured || (body && SmartPricing.body(item))) item.quantity else if (body) 1.0 else if (blankQty) 0.0 else QuickEstimateInput.number(quantity.text.toString())
                if (newQuantity == null || (!isMeasured && !blankQty && !EstimateUxAudit.validInput(newQuantity, newPrice,
                        body))) {
                    quantity.error = "Inserisci una quantità positiva"; return@setOnClickListener
                }
                val financialChanged = isMeasured && (
                    included.isChecked != item.included ||
                        kotlin.math.abs(newPrice - item.unitPrice) > 0.001
                    )
                if (financialChanged) {
                    if (measuredOrigin?.trust != MetricProvenanceV2.TRUST_VERIFIED ||
                        !confirmedMeasuredPrice.isChecked ||
                        confirmationReason.text.toString().trim().length < 8) {
                        toast("Serve una provenienza verificata e una conferma motivata")
                        return@setOnClickListener
                    }
                    if (included.isChecked && !optional.isChecked && newPrice <= 0.0) {
                        price.error = "Inserisci un prezzo positivo per includere nel totale"
                        return@setOnClickListener
                    }
                    metricConfirmations[item.ge360Id] =
                        confirmationReason.text.toString().trim()
                } else metricConfirmations.remove(item.ge360Id)
                item.name = name.text.toString().trim()
                item.category = category.text.toString().trim().ifBlank { "Personalizzate" }
                item.room = room.text.toString().trim()
                if (!isMeasured)
                    item.quantity = newQuantity
                if (canChangeMode) item.unit = newUnit
                item.unitPrice = newPrice
                if (canChangeMode) item.priceMode = if (body) "body" else "unit"
                item.section = section.selectedItem.toString()
                item.description = description.text.toString().trim()
                if (!isMeasured)
                    item.internalNote = SimpleEstimatePricing.withMarker(internalNote.text.toString().trim(), blankQty || blankPrice)
                item.included = included.isChecked
                item.optional = optional.isChecked
                item.total = calculateItemTotal(item)
                dialog.dismiss()
                done()
            }
        }
        dialog.show()
    }

    private fun pickStandardWorks(r: EstimateRecord, done: () -> Unit) {
        val groups = StandardWorkCatalog.groups
        val labels = groups.map { group -> "$group · ${StandardWorkCatalog.search(group = group).size} voci" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Capitolato standard · scegli categoria")
            .setItems(labels) { _, position -> pickStandardGroup(groups[position], r, done) }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun pickStandardGroup(group: String, r: EstimateRecord, done: () -> Unit) {
        val rows = StandardWorkCatalog.search(group = group)
        val existingCodes = r.items.map { it.priceListCode }.toSet()
        val checked = BooleanArray(rows.size)
        val labels = rows.map {
            "${it.code} · ${it.title}\nUnità: ${it.unit}${if (it.code in existingCodes) " · GIÀ PRESENTE" else ""}"
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle(group)
            .setMultiChoiceItems(labels, checked) { d, which, isChecked ->
                if (isChecked && rows[which].code in existingCodes) {
                    checked[which] = false
                    (d as? AlertDialog)?.listView?.setItemChecked(which, false)
                    toast("${rows[which].code} è già presente nel preventivo")
                } else checked[which] = isChecked
            }
            .setPositiveButton("Aggiungi selezionate", null)
            .setNeutralButton("Consulta", null)
            .setNegativeButton("Annulla", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = rows.filterIndexed { index, _ -> checked[index] }.filter { it.code !in existingCodes }
                if (selected.isEmpty()) {
                    toast("Nessuna nuova voce selezionata")
                    return@setOnClickListener
                }
                r.items += selected.map { it.toEstimateItem() }
                dialog.dismiss()
                done()
                toast("Aggiunte ${selected.size} voci di capitolato")
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { showStandardGroup(group) }
        }
        dialog.show()
    }

    private fun showStandardCatalog() {
        val groups = StandardWorkCatalog.groups
        val labels = groups.map { "$it · ${StandardWorkCatalog.search(group = it).size}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Capitolato standard ${StandardWorkCatalog.VERSION}")
            .setItems(labels) { _, p -> showStandardGroup(groups[p]) }
            .setNeutralButton("Clausola generale") { _, _ -> textDialog("Clausola tecnica generale", StandardWorkCatalog.GENERAL_CLAUSE) }
            .setPositiveButton("Chiudi", null)
            .show()
    }

    private fun showStandardGroup(group: String) {
        val text = StandardWorkCatalog.search(group = group).joinToString("\n\n") { entry ->
            buildString {
                append(entry.code).append(" · ").append(entry.title).append(" [").append(entry.unit).append("]\n")
                append(entry.description)
                if (entry.references.isNotEmpty()) append("\nRif.: ").append(entry.references.joinToString("; "))
            }
        }
        textDialog(group, text)
    }

    private fun pickPrice(r: EstimateRecord, done: () -> Unit) {
        val rows = store.priceList().filter { BathroomTemplate.offerable(it.code) }
        if (rows.isEmpty()) { toast("Prezzario vuoto"); return }
        val categories = rows.map { it.category }.distinct()
        AlertDialog.Builder(this)
            .setTitle("Prezzario · scegli categoria")
            .setItems(categories.map { category -> "$category · ${rows.count { it.category == category }}" }.toTypedArray()) { _, p ->
                pickPriceCategory(categories[p], r, done)
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun pickPriceCategory(category: String, r: EstimateRecord, done: () -> Unit) {
        val rows = store.priceList().filter { it.category == category && BathroomTemplate.offerable(it.code) }
        val labels = rows.map { "${it.name} · ${it.suggestedPrice?.let(::euro) ?: "manuale"}/${it.unit}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(category)
            .setItems(labels) { _, p ->
                val x = rows[p]
                val item = EstimateItem(
                    ge360Id = UUID.randomUUID().toString(),
                    priceListCode = x.code,
                    category = x.category,
                    name = x.name,
                    unit = x.unit,
                    unitPrice = x.suggestedPrice ?: 0.0,
                    priceMode = x.priceMode
                )
                r.items += item
                editItem(item) { done() }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun showPriceList() {
        val rows = store.priceList()
        if (rows.isEmpty()) { toast("Prezzario vuoto"); return }
        val categories = rows.map { it.category }.distinct()
        AlertDialog.Builder(this)
            .setTitle("Prezzario GE360")
            .setItems(categories.map { "$it · ${rows.count { row -> row.category == it }}" }.toTypedArray()) { _, p ->
                val category = categories[p]
                val text = rows.filter { it.category == category }.joinToString("\n\n") {
                    "${it.code} · ${it.name}\n${it.suggestedPrice?.let(::euro) ?: "prezzo manuale"}/${it.unit}"
                }
                textDialog(category, text)
            }
            .setNeutralButton("+ Nuova voce") { _, _ -> editPrice(PriceEntry()) }
            .setPositiveButton("Chiudi", null)
            .show()
    }

    private fun editPrice(p: PriceEntry) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(8))
        }
        val name = EditText(this).apply { hint = "Nome" }
        val category = EditText(this).apply { hint = "Categoria"; setText("Personalizzate") }
        val price = amountField(null, "Prezzo suggerito")
        val unit = Spinner(this).apply {
            adapter = ArrayAdapter(this@EstimatesActivity, android.R.layout.simple_spinner_dropdown_item, EstimateStore.UNITS)
        }
        listOf<View>(name, category, unit, price).forEach { root.addView(it, lp52()) }
        val dialog = GeSheetBuilder(this)
            .setTitle("Nuova voce prezzario")
            .setView(root)
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (name.text.toString().isBlank()) { name.error = "Nome obbligatorio"; return@setOnClickListener }
                p.name = name.text.toString().trim()
                p.category = category.text.toString().trim().ifBlank { "Personalizzate" }
                p.unit = unit.selectedItem.toString()
                p.suggestedPrice = price.text.toString().takeIf { it.isNotBlank() }?.let(::parseAmount)
                p.priceMode = if (p.unit in listOf("corpo", "forfait")) "body" else "unit"
                store.savePrice(p)
                dialog.dismiss()
                toast("Voce salvata")
            }
        }
        dialog.show()
    }

    /** Read-only settlement calculator. The operator supplies verified receipts
     * for this quote; jobsite receipts are not silently attributed to it. */
    private fun showIntegrity(source: EstimateRecord) {
        runCatching {
            val current = store.get(source.id) ?: error("Preventivo non disponibile")
            val events = store.integrityHistory(current.ge360Id)
            val relations = store.linkedDocuments(current.ge360Id)
            val entries = mutableListOf("Crea revisione sostitutiva", "Crea extra", "Crea variante")
            entries += relations.map { relation ->
                val other = if (relation.child == current.ge360Id) relation.parent else relation.child
                "${relation.type} · ${store.getByGe360Id(other)?.number ?: other}"
            }
            entries += events.map { event ->
                val snapshot = store.integritySnapshot(event)
                "${event.type} · ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.createdAt))} · ${euro(snapshot.finalTotal)}"
            }
            AlertDialog.Builder(this).setTitle(if (store.isProtected(current)) "Versioni · preventivo protetto" else "Versioni preventivo")
                .setItems(entries.toTypedArray()) { _, index ->
                    when {
                        index < 3 -> {
                            val type = listOf(EstimateRelationTypes.REVISION, EstimateRelationTypes.EXTRA, EstimateRelationTypes.VARIANT)[index]
                            AlertDialog.Builder(this).setTitle("Crea $type")
                                .setMessage("Crea una nuova bozza collegata, senza modificare l'originale. Nessun aggiornamento automatico del contratto.")
                                .setNegativeButton("Annulla", null)
                                .setPositiveButton("Crea") { _, _ ->
                                    runCatching { store.createLinkedDraft(current, type) }
                                        .onSuccess { refresh(); toast("Creato ${it.number}"); editHeader(it) }
                                        .onFailure { toast(it.message ?: "Creazione non riuscita") }
                                }.show()
                        }
                        index < 3 + relations.size -> {
                            val relation = relations[index - 3]
                            val other = if (relation.child == current.ge360Id) relation.parent else relation.child
                            store.getByGe360Id(other)?.let { actions(it) } ?: toast("Documento non disponibile")
                        }
                        else -> runCatching {
                            val event = events[index - 3 - relations.size]
                            val historical = store.integritySnapshot(event)
                            // Historical view displays the actual stored snapshot, not
                            // current catalog clauses or recalculated amounts.
                            val savedText = org.json.JSONObject(event.snapshot).optString("preparedShareText", "")
                            val text = if (savedText.isNotEmpty())
                                "Testo preparato per condivisione (non prova di consegna)\n\n$savedText\n\nSHA-256: ${event.hash}"
                            else "Versione storica verificata\n${event.type}\n" +
                                "Totale: ${euro(historical.finalTotal)}\nSubtotale: ${euro(historical.subtotal)}\n\n" +
                                historical.items.joinToString("\n\n") { customerItem(it) } +
                                "\n\nSHA-256: ${event.hash}"
                            textDialog("Storico ${historical.number}", text)
                        }.onFailure { toast(it.message ?: "Versione non verificabile") }
                    }
                }.setNegativeButton("Chiudi", null).show()
        }.onFailure { toast(it.message ?: "Storico non disponibile") }
    }

    private fun advanceProtectedStatus(source: EstimateRecord) {
        val current = store.get(source.id) ?: return
        val next = when (current.status) {
            EstimateStatuses.ACCEPTED -> EstimateStatuses.IN_PROGRESS
            EstimateStatuses.IN_PROGRESS -> EstimateStatuses.COMPLETED
            else -> null
        }
        if (next == null) { toast("Nessun avanzamento protetto disponibile"); return }
        AlertDialog.Builder(this).setTitle("Avanza stato")
            .setMessage("Passa a $next mantenendo invariati contenuto e importi salvati?")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Conferma") { _, _ ->
                runCatching { store.save(current.copy(status=next)) }
                    .onSuccess { refresh(); toast("Stato aggiornato") }
                    .onFailure { toast(it.message ?: "Stato non aggiornato") }
            }.show()
    }

    private fun estimateSettlement(r: EstimateRecord) {
        val current = store.get(r.id) ?: run { toast("Preventivo non disponibile"); return }
        if (!current.finalTotal.isFinite() || current.finalTotal < 0.0) {
            toast("Verifica il totale storico prima di calcolare il saldo")
            return
        }
        val field = amountField(null, "Totale acconti già incassati €")
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(8))
            addView(TextView(this@EstimatesActivity).apply {
                text = "Totale salvato: ${euro(current.finalTotal)}\n\n" +
                    "Inserisci solo gli incassi riferiti a questo preventivo. Il calcolo non registra pagamenti."
            })
            addView(field)
        }
        val dialog = GeSheetBuilder(this).setTitle("Calcola acconto e saldo")
            .setView(content).setNegativeButton("Annulla", null).setPositiveButton("Calcola", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                runCatching {
                    val raw = field.text.toString().trim()
                    require(Regex("^[0-9]+([,.][0-9]{1,2})?$").matches(raw)) {
                        "Inserisci un importo non negativo con massimo due decimali (anche 0)"
                    }
                    val latest = store.get(current.id) ?: error("Preventivo non disponibile")
                    require(latest.ge360Id == current.ge360Id && latest.updatedAt == current.updatedAt &&
                        latest.finalTotal == current.finalTotal) { "Preventivo cambiato: riapri il calcolo" }
                    val paid = EconomicEngine.cents(java.math.BigDecimal(raw.replace(',', '.')))
                    EconomicEngine.balance(EconomicEngine.cents(latest.finalTotal), paid)
                }.onSuccess { result ->
                    dialog.dismiss()
                    val formatter = java.text.NumberFormat.getCurrencyInstance(Locale.ITALY)
                    fun money(cents: Long) = formatter.format(EconomicEngine.euros(cents))
                    AlertDialog.Builder(this).setTitle("Calcolo saldo indicativo")
                        .setMessage("Totale preventivo: ${money(result.due)}\n" +
                            "Acconti indicati: ${money(result.paid)}\n" +
                            "Residuo: ${money(result.remaining)}\n" +
                            "Eccedenza: ${money(result.overpayment)}\n\n" +
                            "Nessun movimento creato o modificato. Verifica gli incassi effettivi.")
                        .setPositiveButton("Chiudi", null).show()
                }.onFailure { field.error = it.message ?: "Importo non valido" }
            }
        }
        dialog.show()
    }

    private fun economics(r: EstimateRecord) {
        if (r.jobsiteId.isBlank()) {
            toast("Collega prima il preventivo a un cantiere")
            return
        }
        val finance = finances.jobsiteSummary(r.jobsiteId)
        val breakdown = daily.laborBreakdownForJobsite(r.jobsiteId)
        val minutes = breakdown.sumOf { it.minutes }
        val now = System.currentTimeMillis()
        val laborCents = EconomicEngine.sum(daily.sessionsForJobsite(r.jobsiteId).map { it.laborCostCents(now) })
        val laborCost = EconomicEngine.euroDouble(laborCents)
        val unratedMinutes = breakdown.sumOf { it.unratedMinutes }
        val result = EconomicEngine.profit(EconomicEngine.cents(r.finalTotal),
            listOf(EconomicEngine.cents(finance.expense), laborCents))
        val knownCosts = EconomicEngine.euroDouble(result.costs)
        val margin = EconomicEngine.euroDouble(result.profit)
        val laborLines = if (breakdown.isEmpty()) {
            "Nessuna ora registrata in Giornata"
        } else breakdown.joinToString("\n") { row ->
            val rateInfo = when {
                row.sessionRates.isEmpty() -> "TARIFFA NON CONFIGURATA"
                row.sessionRates.size == 1 -> "${euro(row.sessionRates.first())}/h"
                else -> "tariffe ${row.sessionRates.joinToString(" / ") { euro(it) }}"
            }
            val missing = if (row.unratedMinutes > 0) " · ⚠ ${formatMinutes(row.unratedMinutes)} senza tariffa" else ""
            "• ${row.collaborator}: ${formatMinutes(row.minutes)} · $rateInfo · costo ${euro(row.cost)}$missing"
        }
        val warning = if (unratedMinutes > 0) {
            "\n\n⚠ ATTENZIONE: ${formatMinutes(unratedMinutes)} di lavoro non hanno una tariffa fotografata. Il margine sotto è quindi più alto del reale finché non valorizzi quelle ore."
        } else ""
        textDialog(
            "Economia cantiere",
            "${r.jobsiteCode} · ${r.jobsiteTitle}\n\n" +
                "Valore preventivo: ${euro(r.finalTotal)}\n" +
                "Costi registrati in Spese: ${euro(finance.expense)}\n" +
                "Ore registrate in Giornata: ${formatMinutes(minutes)}\n\n" +
                "MANODOPERA PER COLLABORATORE\n$laborLines\n\n" +
                "Manodopera valorizzata: ${euro(laborCost)}\n" +
                "Costi conosciuti: ${euro(knownCosts)}\n\n" +
                "MARGINE OPERATIVO STIMATO: ${euro(margin)}\n\n" +
                "Incassi registrati: ${euro(finance.income)}\n" +
                "Saldo di cassa: ${euro(finance.balance)}" + warning + "\n\n" +
                "Gli incassi sono del cantiere, non necessariamente di questo preventivo: non costituiscono un saldo cliente verificato. " +
                "Nota: non è utile netto. Imposte, costi indiretti, ammortamenti e variazioni restano separati. " +
                "Se un collaboratore è già contabilizzato in Spese, evita di conteggiare due volte lo stesso costo."
        )
    }

    private fun dataMenu() = AlertDialog.Builder(this)
        .setTitle("Dati Preventivi")
        .setItems(arrayOf("Esporta backup JSON", "Importa e unisci", "Importa e sostituisci")) { _, i ->
            when (i) {
                0 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "ge360-preventivi-backup.json")
                }, REQ_EXPORT)
                1 -> { replaceOnImport = false; openImport() }
                2 -> { replaceOnImport = true; openImport() }
            }
        }.show()

    private fun openImport() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
        type = "application/json"
        addCategory(Intent.CATEGORY_OPENABLE)
    }, REQ_IMPORT)

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            REQ_EVIDENCE_FILE -> runCatching {
                require(pendingEvidenceEstimate.isNotBlank() &&
                    pendingEvidenceEconomics.isNotBlank()) {
                    "Selezione allegato scaduta: aprire di nuovo la variante"
                }
                store.attachAgreementFile(
                    pendingEvidenceEstimate, pendingEvidenceEconomics,
                    pendingEvidenceCorrection, uri
                )
            }.onSuccess {
                toast("Documento copiato e verificato SHA-256: ${it.fileName}")
                val quoteId = pendingEvidenceEstimate
                val economicId = pendingEvidenceEconomics
                val correctionId = pendingEvidenceCorrection
                val economics = store.metricVariantEconomics(quoteId)
                    .singleOrNull { it.ge360Id == economicId }
                if (economics != null) {
                    if (correctionId.isNotBlank()) {
                        val correction = store.agreementCorrections(quoteId)
                            .singleOrNull { it.ge360Id == correctionId }
                        if (correction != null) showAgreementCorrection(quoteId, economics, correction)
                    } else showMetricVariantEconomics(quoteId, economics)
                }
            }.onFailure { toast(it.message ?: "Allegato non salvato") }
                .also {
                    pendingEvidenceEstimate = ""
                    pendingEvidenceEconomics = ""
                    pendingEvidenceCorrection = ""
                }
            REQ_EXPORT -> runCatching {
                require(store.list().none {
                    store.agreementAttachments(it.ge360Id).isNotEmpty()
                }) {
                    "Questo preventivo contiene PDF/foto di accordi: " +
                        "esporta da Backup GE360 ZIP per non perdere gli allegati"
                }
                contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(store.exportJson()) }
                    ?: error("File non scrivibile")
            }.onSuccess { toast("Backup esportato") }.onFailure { toast(it.message ?: "Errore") }
            REQ_IMPORT -> runCatching {
                val txt = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("File non leggibile")
                store.importJson(txt, replaceOnImport)
            }.onSuccess { toast("Importati $it preventivi"); refresh() }
                .onFailure { toast("Import fallito: ${it.message}") }
        }
    }

    private fun amountField(value: Double?, hintText: String, signed: Boolean = false) = geInput(
        hint = hintText,
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or
            (if (signed) InputType.TYPE_NUMBER_FLAG_SIGNED else 0),
        initial = value?.toString()?.replace('.', ',').orEmpty()
    )

    private fun parseAmount(raw: String): Double {
        var s = raw.trim().replace("€", "").replace(" ", "")
        if (s.isBlank()) return 0.0
        s = when {
            s.contains(',') && s.contains('.') -> if (s.lastIndexOf(',') > s.lastIndexOf('.')) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            s.contains(',') -> s.replace(',', '.')
            else -> s
        }
        return s.filter { it.isDigit() || it == '.' || it == '-' }.toDoubleOrNull() ?: 0.0
    }

    private fun deleteConfirm(r: EstimateRecord) = AlertDialog.Builder(this)
        .setTitle("Elimina preventivo")
        .setMessage("Eliminare ${r.number}?")
        .setPositiveButton("Elimina") { _, _ ->
            runCatching { store.delete(r.id) }
                .onSuccess { refresh() }
                .onFailure { toast(it.message ?: "Cancellazione non consentita") }
        }
        .setNegativeButton("Annulla", null)
        .show()

    private fun textDialog(title: String, text: String) = AlertDialog.Builder(this)
        .setTitle(title)
        .setMessage(text)
        .setPositiveButton("Chiudi", null)
        .setNeutralButton("Condividi") { _, _ -> share(text, title) }
        .show()

    private fun share(text: String, title: String) = startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }, title))

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun lp52() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
    private fun euro(v: Double) = NumberFormat.getCurrencyInstance(Locale.ITALY).format(v)
    private fun qty(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.ITALY, "%.2f", v)
    private fun formatMinutes(minutes: Long) = "%02d:%02d".format(minutes / 60, minutes % 60)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private inner class EstimateAdapter : BaseAdapter() {
        var rows: List<EstimateArchiveRow> = emptyList()
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = rows[position].localId

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = rows[position]
            val name = row.title.ifBlank { row.workType.ifBlank { "Preventivo" } }
            val detail = listOf(row.clientName.ifBlank { "Senza cliente" }, row.number, row.status,
                row.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · ")
            val deal = archiveDeals[row.uuid]
            val heat = deal?.let { "Trattativa " + it.heat.label.lowercase() }
            return geWorkRow(name, listOfNotNull(heat, detail).joinToString(" · "), euro(row.total), "⋮", "Opzioni ${row.number}",
                onAction = { openArchiveRow(row, true) },
                // Non prende il focus: altrimenti la lista non riceverebbe piu' il tocco sulla riga.
                leading = deal?.let { d -> geHeatDot(d.heat, d.title()) {
                    ClientFlow.dealSheet?.invoke(this@EstimatesActivity, d) { refresh() }
                }.apply { isFocusable = false } })
        }
    }

    private fun quickWorkCard(name: String, detail: String, amount: String, actionLabel: String,
                              actionDescription: String, onAction: (() -> Unit)?): View =
        geWorkRow(name, detail, amount, actionLabel, actionDescription, onAction = onAction)

    /**
     * Riga spuntabile (Figma "PV·1"): casella, nome, dettaglio, prezzo proposto.
     * Spuntata: fondo arancio chiaro e bordo arancione. La stella resta per i preferiti.
     */
    private fun selectableWorkRow(name: String, detail: String, price: String, selected: Boolean, starred: Boolean,
                                  onStar: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        addView(MaterialCardView(this@EstimatesActivity).apply {
            applyGe360Card(fill = if (selected) Ge360Brand.PrimarySoft else Ge360Brand.Surface,
                stroke = if (selected) Ge360Brand.Primary else Ge360Brand.Surface, radiusDp = GeRadius.ROW)
            strokeWidth = if (selected) dp(2) else 0
            contentDescription = (if (selected) "Selezionata: " else "") + "$name. $detail. $price"
            addView(LinearLayout(this@EstimatesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(GeTouch.COMFORTABLE)
                setPadding(dp(14), dp(10), dp(6), dp(10))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                addView(TextView(this@EstimatesActivity).apply {
                    text = if (selected) "✓" else ""
                    gravity = Gravity.CENTER
                    textSize = GeType.H3
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(Ge360Brand.OnPrimaryFill)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        if (selected) setColor(Ge360Brand.Primary)
                        else { setColor(Ge360Brand.Surface); setStroke(dp(2), Ge360Brand.Border) }
                    }
                }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
                addView(LinearLayout(this@EstimatesActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(this@EstimatesActivity).apply {
                        text = name
                        textSize = GeType.BODY
                        setTextColor(Ge360Brand.Text)
                        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
                        maxLines = 2
                    })
                    addView(TextView(this@EstimatesActivity).apply {
                        text = detail
                        textSize = GeType.CAPTION
                        setTextColor(Ge360Brand.TextSecondary)
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(this@EstimatesActivity).apply {
                    text = price
                    textSize = GeType.BODY_SM
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(if (selected) Ge360Brand.Accent else Ge360Brand.TextSecondary)
                    setPadding(dp(8), 0, 0, 0)
                })
                addView(TextView(this@EstimatesActivity).apply {
                    text = if (starred) "★" else "☆"
                    textSize = GeType.H2
                    gravity = Gravity.CENTER
                    setTextColor(if (starred) Ge360Brand.Primary else Ge360Brand.TextSecondary)
                    contentDescription = if (starred) "Rimuovi $name dai preferiti" else "Salva $name nei preferiti"
                    isClickable = true
                    isFocusable = false
                    setOnClickListener { onStar() }
                }, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)))
            })
        }, LinearLayout.LayoutParams(-1, -2))
    }

    /**
     * "Quantita' e prezzi" (Figma "PV·2"): tutte le lavorazioni spuntate in una
     * pagina, con quantita' e prezzo gia' proposti (listino o ultimo preventivo),
     * l'ambiente scelto una volta per tutte e il totale. Un tocco le aggiunge.
     */
    private fun reviewPickedWorks(r: EstimateRecord, picked: MutableList<MultiWorkCart.Picked>,
                                  onAdd: (List<EstimateItem>) -> Unit) {
        val root = quickPage()
        val dialog = quickPageDialog(root)
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(16)) }
        scroll.addView(body)
        val title = gePageTitle("LAVORAZIONI", "Quantità e prezzi") { dialog.dismiss() }
        root.addView(title)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val totalText = quickText("", 15, true).apply { setTextColor(Ge360Brand.Accent) }
        val addButton = quickButton("Aggiungi") {}
        val error = quickText("", 13).apply { setTextColor(Ge360Brand.Warning); visibility = View.GONE }
        // Ambiente: uno per tutte, come nel disegno. Le stanze gia' nel preventivo vengono prima.
        val existingRooms = EstimateCart.rooms(r.items).filter { it.isNotBlank() }
        val roomOptions = (existingRooms + listOf("Bagno", "Cucina", "Soggiorno", "Camera")).distinct() + "Senza ambiente"
        var room = picked.firstOrNull { it.item.room.isNotBlank() }?.item?.room ?: existingRooms.lastOrNull() ?: "Senza ambiente"
        lateinit var refresh: () -> Unit
        lateinit var renderCards: () -> Unit
        val cards = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        refresh = {
            val items = picked.map { it.item }
            val n = items.size
            (title.getChildAt(title.childCount - 1) as? LinearLayout)?.let { col ->
                (col.getChildAt(0) as? TextView)?.text = ("$n lavorazioni · " + room).uppercase(Locale.ITALIAN)
            }
            totalText.text = euro(MultiWorkCart.total(items))
            addButton.text = when (n) { 0 -> "Torna alla lista"; 1 -> "Aggiungi 1 lavorazione"; else -> "Aggiungi $n lavorazioni" }
        }
        body.addView(quickText("Prezzi presi dal listino o dall'ultimo preventivo: cambiali solo se serve.", 13).apply {
            setTextColor(Ge360Brand.TextSecondary)
        })
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
            addView(quickText("Ambiente", 13, true).apply { setTextColor(Ge360Brand.TextSecondary) })
            addView(geFilterRow(roomOptions, room) { chosen -> room = chosen; refresh() })
        })
        // Un prezzo solo per tutti: i lavori spuntati passano nell'ambiente a corpo.
        body.addView(quickButton("Prezzo unico a corpo per tutti", secondary = true) {
            if (picked.isEmpty()) return@quickButton
            val works = picked.map { RoomLump.Work(it.item.priceListCode, it.item.name,
                if (it.item.priceListCode.isBlank()) it.item.description else "") }
            RoomLumpConfigurator.show(this, activeListPrices(), existingRooms, preset = works,
                presetRoom = if (room == "Senza ambiente") "" else room) { item ->
                dialog.dismiss()
                onAdd(listOf(item))
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        body.addView(cards)
        renderCards = {
            cards.removeAllViews()
            picked.forEach { pick ->
                val item = pick.item
                val lump = MultiWorkCart.isLump(item)
                val lineTotal = quickText("", 15, true)
                fun updateLine() { lineTotal.text = euro(MultiWorkCart.lineTotal(item)) }
                cards.addView(MaterialCardView(this).apply {
                    applyGe360Card(stroke = Ge360Brand.Surface, radiusDp = GeRadius.CARD - 2)
                    strokeWidth = 0
                    addView(LinearLayout(this@EstimatesActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(14), dp(14), dp(14), dp(14))
                        addView(LinearLayout(this@EstimatesActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            addView(quickText(item.name, 15, true), LinearLayout.LayoutParams(0, -2, 1f))
                            addView(quickText("✕", 18, true).apply {
                                setTextColor(Ge360Brand.TextSecondary)
                                gravity = Gravity.CENTER
                                contentDescription = "Togli ${item.name}"
                                isClickable = true
                                setOnClickListener { picked.remove(pick); renderCards(); refresh() }
                            }, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)))
                        })
                        addView(LinearLayout(this@EstimatesActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            fun field(label: String, initial: String, suffix: String, onChange: (Double?) -> Unit) =
                                LinearLayout(this@EstimatesActivity).apply {
                                    orientation = LinearLayout.VERTICAL
                                    addView(quickText(label + " · " + suffix, 12, true).apply { setTextColor(Ge360Brand.TextSecondary) })
                                    addView(geInput(hint = "0", inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                                        android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL, initial = initial).apply {
                                        contentDescription = "$label di ${item.name}"
                                        addTextChangedListener(object : TextWatcher {
                                            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                                            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                                            override fun afterTextChanged(e: Editable?) {
                                                onChange(SimpleEstimatePricing.parseNumber(e?.toString().orEmpty()))
                                                updateLine(); refresh()
                                            }
                                        })
                                    })
                                }
                            if (!lump) addView(field("Quantità", if (item.quantity > 0.0) qty(item.quantity) else "", item.unit) {
                                item.quantity = it ?: 0.0
                            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
                            addView(field("Prezzo", if (item.unitPrice > 0.0) qty(item.unitPrice) else "",
                                if (lump) "€ a corpo" else "€/${item.unit}") { item.unitPrice = it ?: 0.0 },
                                LinearLayout.LayoutParams(0, -2, 1f))
                        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                        addView(LinearLayout(this@EstimatesActivity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            addView(quickText(pick.source.ifBlank { "Prezzo da mettere" }, 12).apply {
                                setTextColor(Ge360Brand.TextSecondary)
                            }, LinearLayout.LayoutParams(0, -2, 1f))
                            addView(lineTotal)
                        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                    })
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                updateLine()
            }
        }
        // Barra in basso: totale e bottone.
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(10), dp(4), dp(4))
            addView(LinearLayout(this@EstimatesActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(quickText("Aggiungi al preventivo", 15, true), LinearLayout.LayoutParams(0, -2, 1f))
                addView(totalText)
            })
            addView(error)
            addView(addButton, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        root.addView(footer)
        addButton.setOnClickListener {
            if (picked.isEmpty()) { dialog.dismiss(); return@setOnClickListener }
            val items = picked.map { it.item }
            val problems = MultiWorkCart.problems(items)
            if (problems.isNotEmpty()) {
                error.text = problems.joinToString("\n"); error.visibility = View.VISIBLE; return@setOnClickListener
            }
            items.forEach { it.room = if (room == "Senza ambiente") "" else room }
            dialog.dismiss()
            onAdd(items)
            val missing = MultiWorkCart.withoutPrice(items)
            if (missing > 0) toast(if (missing == 1) "1 lavorazione senza prezzo: mettilo prima di inviare"
                else "$missing lavorazioni senza prezzo: mettili prima di inviare")
        }
        renderCards()
        refresh()
        showQuickPage(dialog) { dialog.dismiss() }
    }

    private inner class ItemAdapter(
        private val edit: (EstimateItem) -> Unit,
        private val actions: (EstimateItem) -> Unit
    ) : BaseAdapter() {
        private var rows: List<EstimateItem> = emptyList()
        fun submit(values: List<EstimateItem>) { rows = values.toList(); notifyDataSetChanged() }
        fun itemAt(position: Int): EstimateItem? = rows.getOrNull(position)
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val item = rows[position]
            val body = item.priceMode == "body" || item.unit in listOf("corpo", "forfait")
            val detail = buildString {
                append(EstimateCart.roomLabel(item.room))
                append(" · ")
                append(if (body) "A corpo · ${euro(item.unitPrice)}"
                    else "${qty(item.quantity)} ${item.unit} × ${euro(item.unitPrice)}")
                if (isMeasuredItem(item)) append(" · Da rilievo")
            }
            return LinearLayout(this@EstimatesActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                addView(MaterialCardView(this@EstimatesActivity).apply {
                    applyGe360Card()
                    addView(LinearLayout(this@EstimatesActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(12), dp(10), dp(12), dp(8))
                        addView(quickText(RoomLump.listTitle(item), 17, true))
                        addView(quickText(detail, 13))
                        addView(quickText(if (item.optional || !item.included) "Fuori totale" else euro(item.total), 22, true))
                        addView(LinearLayout(this@EstimatesActivity).apply {
                            orientation = if (resources.configuration.screenWidthDp >= 360 &&
                                resources.configuration.fontScale <= 1.25f) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                            val editButton = quickButton("Modifica", secondary = true) { edit(item) }.apply {
                                contentDescription = "Modifica ${item.name}"
                                isFocusable = false
                            }
                            val moreButton = quickButton("Azioni", secondary = true) { actions(item) }.apply {
                                contentDescription = "Azioni per ${item.name}"
                                isFocusable = false
                            }
                            if (orientation == LinearLayout.HORIZONTAL) {
                                addView(editButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
                                addView(moreButton, LinearLayout.LayoutParams(0, -2, 1f))
                            } else {
                                addView(editButton, LinearLayout.LayoutParams(-1, -2))
                                addView(moreButton, LinearLayout.LayoutParams(-1, -2))
                            }
                        })
                    })
                }, LinearLayout.LayoutParams(-1, -2))
            }
        }
    }

    private class Selected(private val block: () -> Unit) : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = block()
        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
    }

    companion object {
        const val EXTRA_ESTIMATE_ID = "ge360_estimate_id"
        /** Con [EXTRA_ESTIMATE_ID]: apre subito l'anteprima PDF del preventivo salvato. */
        const val EXTRA_OPEN_PDF = "ge360_open_pdf"
        private const val EXTRA_LUMP_CENTS = "ge360_lump_cents"
        fun lumpDraftIntent(context: android.content.Context, command: JarvisOperationalCommand.Estimate) =
            Intent(context, EstimatesActivity::class.java).putExtra(EXTRA_LUMP_DRAFT, true)
                .putExtra(EXTRA_LUMP_CENTS, command.cents)
        const val EXTRA_LUMP_DRAFT = "ge360_lump_draft"
        const val EXTRA_CREATE_NEW = "ge360_new_estimate"
        private const val REQ_EXPORT = 601
        private const val REQ_IMPORT = 602
        private const val REQ_EVIDENCE_FILE = 603

        private val WORK_TYPES_UI = listOf(
            "Ristrutturazione bagno",
            "Ristrutturazione intero appartamento",
            "Ristrutturazione cucina",
            "Terrazze e balconi",
            "Pitturazione e rasatura",
            "Pavimenti e battiscopa",
            "Piastrellature e rivestimenti",
            "Massetti e sottofondi",
            "Impermeabilizzazioni",
            "Cartongesso e opere murarie",
            "Demolizioni e ripristini",
            "Lavorazioni personalizzate"
        )

        private val SECTION_VALUES_UI = listOf(
            "Generale",
            "Ingresso",
            "Soggiorno",
            "Cucina",
            "Camera",
            "Bagno",
            "Lavanderia",
            "Disimpegno",
            "Resto della casa",
            "Balcone/Terrazzo",
            "Esterni",
            "Opere extra"
        )
    }
}
