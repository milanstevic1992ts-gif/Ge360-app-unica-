package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import androidx.appcompat.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.applyGe360Input
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.GeType
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.core.content.FileProvider
import java.io.File
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import java.time.LocalDate
import java.util.Locale

class FirActivity : AppCompatActivity() {
    private lateinit var store: FirStore
    private lateinit var jobsiteStore: JobsiteStore
    private lateinit var listView: ListView
    private lateinit var adapter: FirAdapter
    private lateinit var searchInput: EditText
    private lateinit var statusLabel: TextView
    private var contextJobsite: JobsiteRecord? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FirStore(this)
        jobsiteStore = JobsiteStore(this)
        contextJobsite = resolveRequestedJobsite()
        if (contextJobsite == null && JobsiteContextPolicy.hasRequest(
                intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty(),
                intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L))) {
            Toast.makeText(this, "Cantiere non disponibile", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContentView(buildScreen())
        loadRows()
        if (savedInstanceState == null && intent.hasExtra(EXTRA_OPEN_FIR_ID)) {
            val id=intent.getStringExtra(EXTRA_OPEN_FIR_ID).orEmpty()
            val record=store.list().singleOrNull { it.ge360Id==id && (contextJobsite==null || it.jobsiteId==contextJobsite?.ge360Id) }
            if(record==null) { Toast.makeText(this,"Scheda FIR non disponibile",Toast.LENGTH_LONG).show(); finish() }
            else showDetail(record)
        } else if (savedInstanceState == null) intent.getStringExtra(EXTRA_REVIEW_DOCUMENT_ID)
            ?.takeIf { it.isNotBlank() }?.let(::reviewDocument)
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) loadRows()
    }

    override fun onDestroy() {
        store.close()
        jobsiteStore.close()
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(
            context = this,
            title = "FIR · Smaltimento ruderi",
            subtitle = contextJobsite?.let { "${it.code} · ${it.displayTitle()}" }
                ?: "Formulario rifiuti · cantieri · RENTRI/xFIR",
            onBack = { finish() }
        ))

        root.addView(TextView(this).apply {
            text = "Archivio operativo GE360 per formulari rifiuti. Conserva dati di cantiere, EER, quantità, trasportatore, destinatario e dati della pesa. L'emissione/trasmissione ufficiale resta sul sistema previsto da RENTRI."
            textSize = 12f
            setPadding(dp(4), dp(5), dp(4), dp(8))
        })

        statusLabel = TextView(this).apply {
            textSize = 13f
            setPadding(dp(4), dp(5), dp(4), dp(7))
        }
        root.addView(statusLabel)

        searchInput = EditText(this).apply {
            applyGe360Input()
            hint = "Cerca FIR, EER, rifiuto, trasportatore, impianto…"
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = loadRows()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(searchInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))

        adapter = FirAdapter()
        listView = ListView(this).apply {
            dividerHeight = 0
            adapter = this@FirActivity.adapter
            setOnItemClickListener { _, _, position, _ -> showDetail(this@FirActivity.adapter.items[position]) }
        }
        root.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(geActionBar(
            gePrimaryButton("Scansiona FIR") { openScannerForFir() },
            geSecondaryButton("Nuovo FIR manuale") { showEditor(newRecord()) }
        ))
        return root
    }

    private fun newRecord(): FirRecord = FirRecord(
        jobsiteId = contextJobsite?.ge360Id.orEmpty(),
        jobsiteCode = contextJobsite?.code.orEmpty(),
        jobsiteTitle = contextJobsite?.displayTitle().orEmpty(),
        issueDate = LocalDate.now().toString(),
        mode = FirStore.MODE_DIGITAL
    )

    private fun reviewDocument(uuid: String) {
        val doc = DocumentStore(this).use { it.getByGe360Id(uuid) }
        if (doc == null || doc.type != "FIR" || doc.jobsiteId.isBlank() ||
            doc.jobsiteId != contextJobsite?.ge360Id || doc.documentNumber.isBlank()) {
            Toast.makeText(this, "Documento FIR o contesto non disponibile", Toast.LENGTH_LONG).show()
            return
        }
        val matches = store.list().filter { FirIntelligence.sameNumber(it.firNumber, doc.documentNumber) }
        if (matches.size > 1 || matches.any { it.jobsiteId != doc.jobsiteId }) {
            Toast.makeText(this, "Numero FIR già presente in più schede o altro cantiere. Verifica prima il registro.", Toast.LENGTH_LONG).show()
            return
        }
        val decision = DocumentClassificationEngine.classify(doc.ocrText)
        if (decision.state == DocumentClassificationEngine.State.MIXED || decision.creditNote) {
            Toast.makeText(this, "Fascicolo misto o nota di credito: verifica i PDF separatamente", Toast.LENGTH_LONG).show()
            return
        }
        val extracted = FirIntelligence.extract(doc.ocrText)
        if (matches.isEmpty() && (!extracted.fullForm || decision.type != "FIR")) {
            Toast.makeText(this, "Per una pesata isolata serve un FIR già presente nel registro", Toast.LENGTH_LONG).show()
            return
        }
        val mismatch = extracted.fields.firNumber.isNotBlank() && !FirIntelligence.sameNumber(doc.documentNumber, extracted.fields.firNumber)
        val proposal = if (mismatch || (decision.type != "FIR" && !decision.weighingOnly))
            FirIntelligence.Proposal(FirRecord(), null, listOf("Numero o tipo OCR discordante: inserisci i dati dal PDF manualmente."), null, false)
            else extracted
        val base = matches.singleOrNull() ?: FirRecord(jobsiteId = doc.jobsiteId,
            jobsiteCode = doc.jobsiteCode, jobsiteTitle = doc.jobsiteTitle, firNumber = doc.documentNumber)
        val (suggested, warnings) = FirIntelligence.suggest(base, proposal)
        showEditor(suggested, doc, warnings, proposal.producer, proposal.computedNet, base)
    }

    private fun showEditor(source: FirRecord, document: ScannerDocument? = null,
                           warnings: List<String> = emptyList(), producer: String? = null,
                           computedNet: Double? = null, original: FirRecord = source) {
        val record = source.copy()
        val jobsites = jobsiteStore.list()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), dp(8))
        }

        if (document != null) {
            content.addView(geSignatureText("Controllo FIR · " + document.documentNumber, GeType.H3, true))
            content.addView(geSignatureText("I campi vuoti sono suggeriti dall'OCR. I valori già presenti restano invariati finché non li modifichi.", GeType.BODY_SM))
            warnings.forEach { content.addView(geSignatureText(it, GeType.BODY_SM)) }
            content.addView(geSecondaryButton("Apri PDF originale") { openDocumentPdf(document) })
        }

        fun label(textValue: String) = TextView(this).apply {
            text = textValue
            setTypeface(typeface, Typeface.BOLD)
            textSize = 12f
            setPadding(0, dp(9), 0, 0)
        }
        fun field(value: String = "", hintValue: String = "", multiline: Boolean = false): EditText {
            val input = EditText(this).apply {
                applyGe360Input()
                setText(value)
                hint = hintValue
                if (multiline) {
                    minLines = 3
                    gravity = Gravity.TOP
                } else isSingleLine = true
            }
            content.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, -2))
            return input
        }
        fun numberField(value: Double?, hintValue: String): EditText = field(value?.let(::plainNumber).orEmpty(), hintValue).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }

        content.addView(label("Cantiere"))
        val jobsiteLabels = mutableListOf("Seleziona cantiere").apply { addAll(jobsites.map { "${it.code} · ${it.displayTitle()}" }) }
        val jobsiteSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@FirActivity, android.R.layout.simple_spinner_dropdown_item, jobsiteLabels)
            val idx = jobsites.indexOfFirst { it.ge360Id == record.jobsiteId }
            setSelection(if (idx >= 0) idx + 1 else 0)
            isEnabled = contextJobsite == null
        }
        content.addView(jobsiteSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        content.addView(label("Modalità FIR"))
        val modeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@FirActivity, android.R.layout.simple_spinner_dropdown_item, FirStore.MODES)
            setSelection(FirStore.MODES.indexOf(record.mode).coerceAtLeast(0))
        }
        content.addView(modeSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        content.addView(TextView(this).apply {
            text = "Verifica sempre gli aggiornamenti RENTRI prima dell'emissione."
            textSize = 12f
        })

        content.addView(label("Numero FIR")); val number = field(record.firNumber, "Numero formulario").apply {
            if (document != null) isEnabled = false
        }
        content.addView(label("ID RENTRI / xFIR")); val rentri = field(record.rentriId, "Identificativo digitale, se presente")
        content.addView(label("Data (AAAA-MM-GG)")); val date = field(record.issueDate, LocalDate.now().toString())
        content.addView(label("Codice EER")); val eer = field(record.eerCode, "es. 17 01 07 · verificare classificazione")
        content.addView(label("Descrizione rifiuto / ruderi")); val waste = field(record.wasteDescription, "es. miscugli da demolizione", multiline = true)

        content.addView(label("Quantità dichiarata"))
        val quantityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val quantity = EditText(this).apply {
            setText(record.quantity?.let(::plainNumber).orEmpty())
            hint = "Quantità"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val unitSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@FirActivity, android.R.layout.simple_spinner_dropdown_item, FirStore.UNITS)
            setSelection(FirStore.UNITS.indexOf(record.unit).coerceAtLeast(0))
        }
        quantityRow.addView(quantity, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(5) })
        quantityRow.addView(unitSpinner, LinearLayout.LayoutParams(dp(100), dp(52)).apply { marginStart = dp(5) })
        content.addView(quantityRow)

        content.addView(label("Trasportatore")); val transporter = field(record.transporter, "Impresa / trasportatore")
        content.addView(label("Targa mezzo")); val plate = field(record.vehiclePlate, "Targa")
        content.addView(label("Impianto destinatario")); val plant = field(record.destinationPlant, "Impianto / destinazione")
        content.addView(label("Quantità accettata (unità dichiarata)")); val accepted = numberField(record.acceptedQuantity, "Dato effettivamente accettato")

        content.addView(label("⚖ PESA IMPIANTO · OCR / CORREZIONE MANUALE"))
        content.addView(TextView(this).apply {
            text = "I dati vengono estratti dalle pagine successive/tagliando pesa del FIR. Puoi correggerli manualmente prima o dopo la scansione."
            textSize = 12f
        })
        content.addView(label("Data entrata (AAAA-MM-GG)")); val entryDate = field(record.entryDate, "Data entrata")
        content.addView(label("Ora entrata (HH:MM)")); val entryTime = field(record.entryTime, "Ora entrata")
        content.addView(label("Peso entrata kg")); val entryWeight = numberField(record.entryWeightKg, "Peso entrata")
        content.addView(label("Data uscita (AAAA-MM-GG)")); val exitDate = field(record.exitDate, "Data uscita")
        content.addView(label("Ora uscita (HH:MM)")); val exitTime = field(record.exitTime, "Ora uscita")
        content.addView(label("Peso uscita kg")); val exitWeight = numberField(record.exitWeightKg, "Peso uscita / tara")
        content.addView(label("Peso totale entrata kg")); val totalEntryWeight = numberField(record.totalEntryWeightKg, "Peso totale entrata")
        content.addView(label("Peso netto kg")); val netWeight = numberField(record.netWeightKg, "Peso netto conferito")
        content.addView(geSecondaryButton("Calcola lordo − tara") {
            val gross = parseNumber(totalEntryWeight.text.toString()) ?: parseNumber(entryWeight.text.toString())
            val result = FirIntelligence.net(gross, parseNumber(exitWeight.text.toString()))
            if (result == null) Toast.makeText(this, "Controlla lordo e tara", Toast.LENGTH_LONG).show()
            else MaterialAlertDialogBuilder(this).setTitle("Netto calcolato: " + formatKg(result))
                .setMessage("Valore calcolato, non letto dal tagliando. Applica solo dopo confronto col PDF.")
                .setNegativeButton("Annulla", null).setPositiveButton("Applica") { _, _ -> netWeight.setText(plainNumber(result)) }.show()
        })
        if (computedNet != null) content.addView(geSignatureText("OCR: differenza calcolabile " + formatKg(computedNet) + " (non è peso stampato)", GeType.BODY_SM))

        content.addView(label("Stato"))
        val statusSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@FirActivity, android.R.layout.simple_spinner_dropdown_item, FirStore.STATUSES)
            setSelection(FirStore.STATUSES.indexOf(record.status).coerceAtLeast(0))
        }
        content.addView(statusSpinner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        content.addView(label("Note")); val notes = field(record.notes, "Annotazioni, anomalie, riferimenti", multiline = true)
        if (producer != null) content.addView(geSecondaryButton("Aggiungi produttore alle note: " + producer) {
            val old = notes.text.toString().trim()
            val line = "Produttore: $producer"
            if (line !in old.lines()) notes.setText(listOf(old, line).filter { it.isNotBlank() }.joinToString("\n"))
        })
        val verified = android.widget.CheckBox(this).apply {
            text = "Ho verificato il formulario, i campi e la pesata sul PDF"
            visibility = if (document != null) View.VISIBLE else View.GONE
        }
        content.addView(verified)

        val dialog = GeSheetBuilder(this)
            .setTitle(if (record.id > 0) "Modifica FIR" else "Nuovo FIR")
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selectedJob = if (jobsiteSpinner.selectedItemPosition > 0) jobsites[jobsiteSpinner.selectedItemPosition - 1] else contextJobsite
                if (selectedJob == null) {
                    Toast.makeText(this, "Seleziona il cantiere del FIR", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val dateValue = date.text.toString().trim()
                if (!validOptionalDate(dateValue)) {
                    date.error = "Usa AAAA-MM-GG"
                    return@setOnClickListener
                }
                val entryDateValue = entryDate.text.toString().trim()
                if (!validOptionalDate(entryDateValue)) {
                    entryDate.error = "Usa AAAA-MM-GG"
                    return@setOnClickListener
                }
                val exitDateValue = exitDate.text.toString().trim()
                if (!validOptionalDate(exitDateValue)) {
                    exitDate.error = "Usa AAAA-MM-GG"
                    return@setOnClickListener
                }
                val entryTimeValue = entryTime.text.toString().trim()
                if (!validOptionalTime(entryTimeValue)) {
                    entryTime.error = "Usa HH:MM"
                    return@setOnClickListener
                }
                val exitTimeValue = exitTime.text.toString().trim()
                if (!validOptionalTime(exitTimeValue)) {
                    exitTime.error = "Usa HH:MM"
                    return@setOnClickListener
                }

                if (document != null && !verified.isChecked) {
                    verified.error = "Conferma dopo aver controllato il PDF"
                    return@setOnClickListener
                }
                val numericFields = listOf(quantity, accepted, entryWeight, exitWeight, totalEntryWeight, netWeight)
                val bad = numericFields.firstOrNull { it.text.isNotBlank() && parseNumber(it.text.toString()) == null }
                if (bad != null) {
                    bad.error = "Numero non valido o ambiguo: usa virgola per i decimali"
                    return@setOnClickListener
                }
                if (!FirIntelligence.validEer(eer.text.toString())) {
                    eer.error = "Usa sei cifre, con eventuale asterisco"
                    return@setOnClickListener
                }
                val problem = FirIntelligence.weightProblem(parseNumber(entryWeight.text.toString()),
                    parseNumber(totalEntryWeight.text.toString()), parseNumber(exitWeight.text.toString()), parseNumber(netWeight.text.toString()))
                if (problem != null) {
                    Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                if (document != null) {
                    val latest = DocumentStore(this).use { it.getByGe360Id(document.ge360Id) }
                    val current = if (original.id > 0) store.get(original.id) else null
                    val duplicates = store.list().filter { FirIntelligence.sameNumber(it.firNumber, document.documentNumber) && it.id != original.id }
                    if (latest == null || latest.jobsiteId != document.jobsiteId || latest.type != "FIR" ||
                        !FirIntelligence.sameNumber(latest.documentNumber, document.documentNumber) ||
                        selectedJob.ge360Id != document.jobsiteId || duplicates.isNotEmpty() ||
                        (original.id > 0 && current != original)) {
                        Toast.makeText(this, "Registro o PDF cambiato: riapri la verifica", Toast.LENGTH_LONG).show()
                        return@setOnClickListener
                    }
                }
                record.jobsiteId = selectedJob.ge360Id
                record.jobsiteCode = selectedJob.code
                record.jobsiteTitle = selectedJob.displayTitle()
                record.mode = modeSpinner.selectedItem.toString()
                record.firNumber = number.text.toString().trim()
                record.rentriId = rentri.text.toString().trim()
                record.issueDate = dateValue
                record.eerCode = eer.text.toString().trim()
                record.wasteDescription = waste.text.toString().trim()
                record.quantity = parseNumber(quantity.text.toString())
                record.unit = unitSpinner.selectedItem.toString()
                record.transporter = transporter.text.toString().trim()
                record.vehiclePlate = plate.text.toString().trim().uppercase(Locale.ITALY)
                record.destinationPlant = plant.text.toString().trim()
                record.entryDate = entryDateValue
                record.entryTime = entryTimeValue
                record.entryWeightKg = parseNumber(entryWeight.text.toString())
                record.exitDate = exitDateValue
                record.exitTime = exitTimeValue
                record.exitWeightKg = parseNumber(exitWeight.text.toString())
                record.totalEntryWeightKg = parseNumber(totalEntryWeight.text.toString())
                record.netWeightKg = parseNumber(netWeight.text.toString())
                record.acceptedQuantity = parseNumber(accepted.text.toString())
                record.status = statusSpinner.selectedItem.toString()
                record.notes = notes.text.toString().trim()
                val sameIdentity = store.list().filter {
                    it.id != record.id && FirIntelligence.sameNumber(it.firNumber, record.firNumber)
                }
                if (sameIdentity.isNotEmpty()) {
                    Toast.makeText(this, "Numero FIR già registrato: apri la scheda esistente", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                runCatching { store.save(record) }.onSuccess {
                    dialog.dismiss()
                    loadRows()
                    Toast.makeText(this, "FIR salvato nel cantiere", Toast.LENGTH_SHORT).show()
                }.onFailure { Toast.makeText(this, it.message ?: "Salvataggio non riuscito", Toast.LENGTH_LONG).show() }
            }
        }
        dialog.show()
    }

    private fun showDetail(record: FirRecord) {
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
        body.addView(TextView(this).apply {
            text = record.firNumber.ifBlank { "FIR da completare" }
            textSize = 21f
            setTypeface(typeface, Typeface.BOLD)
        })
        info("Cantiere", listOf(record.jobsiteCode, record.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · "))
        info("Modalità", record.mode)
        info("Data", record.issueDate)
        info("ID RENTRI/xFIR", record.rentriId)
        info("EER", record.eerCode)
        info("Rifiuto", record.wasteDescription)
        info("Quantità dichiarata", formatQuantity(record.quantity, record.unit))
        info("Trasportatore", record.transporter)
        info("Targa", record.vehiclePlate)
        info("Destinatario", record.destinationPlant)
        info("Accettato", formatQuantity(record.acceptedQuantity, record.unit))

        body.addView(TextView(this).apply {
            text = "⚖ PESA IMPIANTO"
            setTypeface(typeface, Typeface.BOLD)
            textSize = 14f
            setPadding(0, dp(12), 0, dp(2))
        })
        info("Entrata", formatDateTime(record.entryDate, record.entryTime))
        info("Peso entrata", formatKg(record.entryWeightKg))
        info("Uscita", formatDateTime(record.exitDate, record.exitTime))
        info("Peso uscita", formatKg(record.exitWeightKg))
        info("Peso totale entrata", formatKg(record.totalEntryWeightKg))
        info("Peso netto", formatKg(record.netWeightKg))

        info("Stato", record.status)
        info("Note", record.notes)
        val attached = DocumentStore(this).use { docs -> docs.forJobsite(record.jobsiteId).filter {
            it.type == "FIR" && FirIntelligence.sameNumber(it.documentNumber, record.firNumber)
        } }
        info("PDF con stesso numero e cantiere", attached.size.toString())
        attached.forEach { doc ->
            body.addView(geSecondaryButton("Apri PDF · " + doc.documentDate.ifBlank { "senza data" }) { openDocumentPdf(doc) })
            body.addView(geSecondaryButton("Verifica dati da questo PDF") {
                startActivity(Intent(this, FirActivity::class.java).apply {
                    putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, doc.jobsiteId)
                    putExtra(EXTRA_REVIEW_DOCUMENT_ID, doc.ge360Id)
                })
            })
        }

        body.addView(MaterialButton(this).apply {
            text = "Modifica FIR"
            setOnClickListener { showEditor(store.get(record.id) ?: record) }
        })
        body.addView(MaterialButton(this).apply {
            text = "▣ Scansiona / allega FIR nei Documenti"
            setOnClickListener { openScannerForFir(record) }
        })
        body.addView(MaterialButton(this).apply {
            text = "Elimina FIR"
            setOnClickListener { confirmDelete(record) }
        })

        GeSheetBuilder(this)
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Chiudi", null)
            .show()
    }

    private fun confirmDelete(record: FirRecord) {
        AlertDialog.Builder(this)
            .setTitle("Elimina FIR")
            .setMessage("Eliminare questo record FIR? Eventuali PDF già salvati in Documenti non verranno cancellati.")
            .setPositiveButton("Elimina") { _, _ ->
                store.delete(record.id)
                loadRows()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun openScannerForFir(record: FirRecord? = null) {
        val job = if (record != null) jobsiteStore.getByGe360Id(record.jobsiteId) else contextJobsite
        if (record != null && job == null) {
            Toast.makeText(this, "Cantiere FIR non disponibile", Toast.LENGTH_LONG).show()
            return
        }
        startActivity(Intent(this, ScannerActivity::class.java).apply {
            putExtra(ScannerActivity.EXTRA_PREFILL_TYPE, "FIR")
            putExtra(ScannerActivity.EXTRA_SCAN_NOW, true)
            job?.let {
                putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, it.ge360Id)
                putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, it.id)
                putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, it.code)
            }
        })
    }

    private fun resolveRequestedJobsite(): JobsiteRecord? {
        val uuid = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val localId = intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L)
        return JobsiteContextPolicy.resolve(uuid, localId, jobsiteStore::getByGe360Id, jobsiteStore::get)
    }

    private fun loadRows() {
        if (!::adapter.isInitialized) return
        val rows = store.list(
            jobsiteId = contextJobsite?.ge360Id.orEmpty(),
            query = if (::searchInput.isInitialized) searchInput.text.toString() else ""
        )
        adapter.items = rows
        adapter.notifyDataSetChanged()
        val closed = rows.count { it.status == FirStore.STATUS_CLOSED }
        val totals = FirIntelligence.totals(rows)
        statusLabel.text = "${rows.size} FIR · ${rows.size - closed} aperti · $closed chiusi" +
            "\nNetto chiusi visibili: ${totals.kg.stripTrailingZeros().toPlainString()} kg · ${totals.counted} conteggiati · ${totals.excluded} esclusi"
    }

    private inner class FirAdapter : BaseAdapter() {
        var items: List<FirRecord> = emptyList()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val f = items[position]
            val card = MaterialCardView(this@FirActivity).apply {
                radius = dp(14).toFloat()
                cardElevation = dp(1).toFloat()
            }
            card.addView(LinearLayout(this@FirActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(11), dp(14), dp(11))
                addView(TextView(this@FirActivity).apply {
                    text = f.firNumber.ifBlank { "FIR da compilare" }
                    setTypeface(typeface, Typeface.BOLD)
                    textSize = 16f
                })
                addView(TextView(this@FirActivity).apply {
                    text = listOf(f.issueDate.ifBlank { "senza data" }, f.mode, f.status).joinToString(" · ")
                    textSize = 12f
                    setPadding(0, dp(3), 0, 0)
                })
                addView(TextView(this@FirActivity).apply {
                    text = listOf(
                        f.eerCode.takeIf { it.isNotBlank() }?.let { "EER $it" }.orEmpty(),
                        f.wasteDescription,
                        formatQuantity(f.quantity, f.unit),
                        f.netWeightKg?.let { "netto ${plainNumber(it)} kg" }.orEmpty(),
                        f.jobsiteCode
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    textSize = 12f
                    setPadding(0, dp(3), 0, 0)
                })
            })
            return LinearLayout(this@FirActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(4), 0, dp(4))
                addView(card)
            }
        }
    }

    private fun validOptionalDate(value: String): Boolean = value.isBlank() || runCatching { LocalDate.parse(value) }.isSuccess
    private fun validOptionalTime(value: String): Boolean {
        if (value.isBlank()) return true
        val parts = value.split(':')
        if (parts.size != 2) return false
        val hour = parts[0].toIntOrNull() ?: return false
        val minute = parts[1].toIntOrNull() ?: return false
        return hour in 0..23 && minute in 0..59
    }
    private fun parseNumber(value: String): Double? = FirIntelligence.decimal(value)
    private fun openDocumentPdf(doc: ScannerDocument) {
        runCatching {
            val file = File(doc.pdfPath)
            require(file.isFile) { "PDF non disponibile" }
            val uri = FileProvider.getUriForFile(this, "$packageName.scanner.files", file)
            startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Apri PDF"))
        }.onFailure { Toast.makeText(this, it.message ?: "PDF non disponibile", Toast.LENGTH_LONG).show() }
    }

    companion object {
        const val EXTRA_REVIEW_DOCUMENT_ID = "ge360_fir_review_document_uuid"
        const val EXTRA_OPEN_FIR_ID = "ge360_fir_open_uuid"
    }
    private fun plainNumber(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString().replace('.', ',')
    private fun formatQuantity(value: Double?, unit: String): String = value?.let { "${plainNumber(it)} $unit" }.orEmpty()
    private fun formatKg(value: Double?): String = value?.let { "${plainNumber(it)} kg" }.orEmpty()
    private fun formatDateTime(date: String, time: String): String = listOf(date, time).filter { it.isNotBlank() }.joinToString(" · ")
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
