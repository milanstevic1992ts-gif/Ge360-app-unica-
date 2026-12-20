package it.edilmilan.ge360.cantieri

import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.applyGe360Input
import it.edilmilan.ge360.core.common.ui.geChoiceButton
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.core.common.ui.GeSmartEntryPolicy
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.setPadding
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geActionTile
import it.edilmilan.ge360.core.common.ui.geResponsiveTiles
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geWorkRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class JobsitesActivity : AppCompatActivity() {
    private lateinit var store: JobsiteStore
    private lateinit var clients: ClientStore
    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var adapter: BaseAdapter
    private var allRows: List<JobsiteRecord> = emptyList()
    private var visibleRows: List<JobsiteRecord> = emptyList()
    private val loader = GeReadLoader<List<JobsiteRecord>>()
    private var ready = false
    private lateinit var searchInput: EditText
    private lateinit var countLabel: TextView
    private lateinit var statusButton: com.google.android.material.button.MaterialButton
    private var activeStatus = "Tutti"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = JobsiteStore(this)
        clients = ClientStore(this)
        activeStatus = savedInstanceState?.getString("job_filter")?.takeIf {
            it == "Tutti" || it in JobsiteStore.STATUSES
        } ?: "Tutti"
        setContentView(buildScreen())
        searchInput.setText(savedInstanceState?.getString("job_query").orEmpty())
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_CREATE_NEW, false)) {
            editJobsite(null)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::list.isInitialized) loadJobsites()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("job_filter", activeStatus)
        outState.putString("job_query", searchInput.text.toString())
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        loader.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        loader.cancel()
        if (::store.isInitialized) store.close()
        if (::clients.isInitialized) clients.close()
        super.onDestroy()
    }

    private fun buildScreen(): View {
        val root = geScreen()
        root.addView(it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle(
            context = this, title = "Cantieri", subtitle = "Apri il lavoro o cerca nell'archivio.",
            onBack = { finish() }, trailingLabel = "Dati", onTrailingClick = {
                showDataMenu(root.getChildAt(0))
            }))
        searchInput = geSearchInput("Cerca cliente, indirizzo, lavoro…").apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderRows()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(searchInput)
        statusButton = geChoiceButton("Stato: ${if (activeStatus == "Tutti") "Non archiviati" else activeStatus} ▾",
            "Filtra cantieri", options = { listOf("Tutti non archiviati") + JobsiteStore.STATUSES },
            selectedIndex = { (listOf("Tutti") + JobsiteStore.STATUSES).indexOf(activeStatus) }) { index ->
            activeStatus = (listOf("Tutti") + JobsiteStore.STATUSES)[index]
            renderRows()
        }
        root.addView(statusButton, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8) })
        countLabel = geSignatureText("Caricamento cantieri…", GeType.BODY_SM).apply {
            background = brandRounded(Ge360Brand.Inverse, strokeDp = 0)
            setTextColor(Ge360Brand.OnInverse)
            setPadding(dp(14),dp(12),dp(14),dp(12))
            layoutParams = LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(8); bottomMargin = dp(6) }
        }
        root.addView(countLabel)
        adapter = object : BaseAdapter() {
            override fun getCount() = visibleRows.size
            override fun getItem(position: Int) = visibleRows[position]
            override fun getItemId(position: Int) = visibleRows[position].id
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup?): View {
                val job = getItem(position)
                val title = job.displayTitle()
                val detail = listOf(job.clientName, job.address, job.workType, job.code)
                    .filter { it.isNotBlank() && !it.equals(title,true) }.distinct().joinToString(" · ")
                return geWorkRow(title, detail, job.status, "⋮",
                    "Opzioni ${job.displayTitle()}") { showJobsiteActions(job) }
            }
        }
        empty = geSignatureText("Caricamento cantieri…", GeType.H3).apply { gravity = Gravity.CENTER }
        list = ListView(this).apply {
            adapter = this@JobsitesActivity.adapter
            divider = null
            setOnItemClickListener { _, _, position, _ -> visibleRows.getOrNull(position)?.let(::openCenter) }
            setOnItemLongClickListener { _, _, position, _ ->
                visibleRows.getOrNull(position)?.let(::showJobsiteActions)
                true
            }
        }
        root.addView(FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -1))
            list.emptyView = empty
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(gePrimaryButton("+ Nuovo cantiere") { editJobsite(null) },
            LinearLayout.LayoutParams(-1, -2))
        return root
    }

    private fun loadJobsites() {
        if (!::list.isInitialized) return
        ready = false
        visibleRows = emptyList()
        adapter.notifyDataSetChanged()
        empty.text = "Aggiornamento cantieri…"
        countLabel.text = "Aggiornamento cantieri…"
        val app = applicationContext
        loader.submit(work = { JobsiteStore(app).use { it.list() } }) { result ->
            if (isFinishing || isDestroyed) return@submit
            result.onSuccess {
                allRows = it
                ready = true
                renderRows()
            }.onFailure {
                allRows = emptyList()
                visibleRows = emptyList()
                adapter.notifyDataSetChanged()
                empty.text = "Archivio non disponibile"
                countLabel.text = "Lettura non riuscita · tocca per riprovare"
                countLabel.setOnClickListener { loadJobsites() }
            }
        }
    }

    private fun renderRows() {
        if (::statusButton.isInitialized) statusButton.text = "Stato: ${if (activeStatus == "Tutti") "Non archiviati" else activeStatus} ▾"
        if (!ready) return
        val words = searchInput.text.toString().lowercase(Locale.ROOT).trim()
            .split(Regex("\\s+")).filter { it.isNotBlank() }
        visibleRows = allRows.filter { job ->
            val haystack = listOf(job.code, job.title, job.address, job.clientName, job.workType, job.notes)
                .joinToString(" ").lowercase(Locale.ROOT)
            val state = if (activeStatus == "Tutti") job.status != JobsiteStore.STATUS_ARCHIVED
                else job.status == activeStatus
            state && words.all { it in haystack }
        }.sortedWith(compareBy<JobsiteRecord> { JobsiteContextPolicy.priority(it.status) }
            .thenByDescending { it.updatedAt }.thenBy { it.id })
        countLabel.text = "${visibleRows.size} cantieri · ${if (activeStatus == "Tutti") "Non archiviati" else activeStatus}"
        countLabel.setOnClickListener(null)
        empty.text = if (activeStatus == JobsiteStore.STATUS_ARCHIVED) "Nessun cantiere archiviato per questo filtro."
            else "Nessun risultato. Cambia filtro o crea un cantiere."
        adapter.notifyDataSetChanged()
    }

    private fun showJobsiteActions(jobsite: JobsiteRecord) {
        val current = store.getByGe360Id(jobsite.ge360Id) ?: run {
            Toast.makeText(this, "Cantiere non disponibile", Toast.LENGTH_SHORT).show()
            loadJobsites()
            return
        }
        val archived = current.status == JobsiteStore.STATUS_ARCHIVED
        MaterialAlertDialogBuilder(this).setTitle(current.displayTitle())
            .setItems(arrayOf("Scheda e modifica", "Cambia stato", if (archived) "Riapri cantiere" else "Fine cantiere / archivia")) { _, index ->
                when (index) {
                    0 -> showDetail(current)
                    1 -> chooseStatus(current)
                    2 -> if (archived) reopenJobsite(current) else closeJobsite(current)
                }
            }.setNegativeButton("Chiudi", null).show()
    }

    private fun closeJobsite(jobsite: JobsiteRecord) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Fine cantiere · ${jobsite.code}")
            .setMessage(
                "Confermi la chiusura di ${jobsite.displayTitle()}?\n\n" +
                    "Il cantiere verrà impostato come Archiviato e sparirà dalle viste operative. " +
                    "Rimangono nel database e nella cartella del cantiere tutti i dati collegati: " +
                    "foto, documenti, FIR, note/checklist, cronologia, preventivi, ore, spese, planimetrie e dati dei moduli.\n\n" +
                    "Potrai sempre trovarlo nel filtro Archivio e riaprirlo."
            )
            .setPositiveButton("ARCHIVIA CANTIERE") { _, _ ->
                store.setStatus(jobsite.id, JobsiteStore.STATUS_ARCHIVED)
                Toast.makeText(this, "Cantiere archiviato. Salvataggio finale richiesto.", Toast.LENGTH_LONG).show()
                // Uscendo dalla schermata il coordinatore globale di persistenza forza la materializzazione
                // della cartella cantiere e la replica di sicurezza.
                finish()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun reopenJobsite(jobsite: JobsiteRecord) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Riapri cantiere")
            .setMessage("Riportare ${jobsite.displayTitle()} nell’operativo come In corso?")
            .setPositiveButton("RIAPRI") { _, _ ->
                store.setStatus(jobsite.id, JobsiteStore.STATUS_ACTIVE)
                loadJobsites()
                Toast.makeText(this, "Cantiere riaperto", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun openCenter(jobsite: JobsiteRecord) {
        val intent = Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).apply {
            setPackage(packageName)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsite.ge360Id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, jobsite.id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, jobsite.code)
        }
        if (intent.resolveActivity(packageManager) != null) startActivity(intent)
        else Toast.makeText(this, "Centro Cantiere non disponibile in questa build", Toast.LENGTH_LONG).show()
    }

    private fun showDetail(jobsite: JobsiteRecord) {
        val current = store.get(jobsite.id) ?: return
        val text = buildString {
            append(current.code).append("\n")
            append("Stato: ").append(current.status).append("\n")
            append("Cliente: ").append(current.clientName.ifBlank { "—" }).append("\n")
            append("Lavoro: ").append(current.workType.ifBlank { "—" }).append("\n")
            append("Indirizzo: ").append(current.address.ifBlank { "—" }).append("\n")
            append("Inizio: ").append(current.startDate.ifBlank { "—" }).append("\n")
            append("Fine prevista: ").append(current.targetEndDate.ifBlank { "—" })
            if (current.notes.isNotBlank()) append("\n\n").append(current.notes)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(current.displayTitle())
            .setMessage(text)
            .setPositiveButton("Modifica") { _, _ -> editJobsite(current) }
            .setNeutralButton("Stato") { _, _ -> chooseStatus(current) }
            .setNegativeButton("Chiudi", null)
            .show()
    }

    private fun chooseStatus(jobsite: JobsiteRecord) {
        val values = JobsiteStore.STATUSES.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Stato · ${jobsite.code}")
            .setItems(values) { _, which ->
                store.setStatus(jobsite.id, values[which])
                loadJobsites()
            }
            .show()
    }

    private fun editJobsite(existing: JobsiteRecord?) {
        val allClients = runCatching { clients.search() }.getOrElse {
            Toast.makeText(this, "Clienti non disponibili: riprova", Toast.LENGTH_LONG).show()
            return
        }
        val missingOriginal = existing != null && (existing.clientId > 0 || existing.clientGe360Id.isNotBlank()) &&
            allClients.none { if (existing.clientGe360Id.isNotBlank()) it.ge360Id == existing.clientGe360Id else it.id == existing.clientId }
        val clientOptions = mutableListOf<ClientRecord?>().apply { add(null); if (missingOriginal) add(null); addAll(allClients) }
        val clientLabels = clientOptions.mapIndexed { index, client ->
            if (missingOriginal && index == 1) "Mantieni: ${existing?.clientName.orEmpty().ifBlank { "cliente non disponibile" }}"
            else client?.fullName() ?: "Nessun cliente collegato"
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
        }

        val selected = existing?.clientId ?: intent.getLongExtra(EXTRA_CLIENT_ID, 0)
        var clientIndex = when {
            missingOriginal -> 1
            existing != null && existing.clientGe360Id.isNotBlank() ->
                clientOptions.indexOfFirst { it?.ge360Id == existing.clientGe360Id }.coerceAtLeast(0)
            else -> clientOptions.indexOfFirst { it?.id == selected }.coerceAtLeast(0)
        }
        val title = field("Nome cantiere", existing?.title.orEmpty())
        val address = field("Indirizzo", existing?.address.orEmpty())
        val addressSuggestion = geSecondaryButton("Usa indirizzo cliente") {}
        fun updateAddressSuggestion() {
            val suggestion = GeSmartEntryPolicy.suggestedAddress(address.text.toString(),
                clientOptions.getOrNull(clientIndex)?.address)
            addressSuggestion.visibility = if (suggestion == null) View.GONE else View.VISIBLE
            addressSuggestion.text = if (suggestion == null) "Usa indirizzo cliente" else "Usa: " + suggestion
            addressSuggestion.setOnClickListener {
                if (suggestion != null && address.text.isBlank()) address.setText(suggestion)
            }
        }
        val searchLabels = clientLabels.mapIndexed { index, label ->
            val linked = clientOptions[index]
            listOf(label, linked?.phone.orEmpty(), linked?.address.orEmpty())
                .filter { it.isNotBlank() }.joinToString(" · ")
        }
        val clientButton = geSecondaryButton(clientLabels[clientIndex]) {}
        clientButton.setOnClickListener {
            geSearchChoice("Scegli cliente", searchLabels, clientIndex,
                fixedCount = if (missingOriginal) 2 else 1) { index ->
                clientIndex = index
                clientButton.text = clientLabels[index]
                updateAddressSuggestion()
            }
        }
        address.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = updateAddressSuggestion()
            override fun afterTextChanged(s: Editable?) = Unit
        })
        updateAddressSuggestion()
        content.addView(label("Cliente (facoltativo)")); content.addView(clientButton)
        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@JobsitesActivity, android.R.layout.simple_spinner_dropdown_item, JobsiteStore.WORK_TYPES)
            val index = JobsiteStore.WORK_TYPES.indexOf(existing?.workType).takeIf { it >= 0 } ?: 0
            setSelection(index)
        }
        val statusSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@JobsitesActivity, android.R.layout.simple_spinner_dropdown_item, JobsiteStore.STATUSES)
            val index = JobsiteStore.STATUSES.indexOf(existing?.status).takeIf { it >= 0 } ?: 0
            setSelection(index)
        }
        val start = field("Data inizio (gg/mm/aaaa)", existing?.startDate.orEmpty())
        val end = field("Fine prevista (gg/mm/aaaa)", existing?.targetEndDate.orEmpty())
        val notes = field("Note", existing?.notes.orEmpty(), multiline = true)

        content.addView(label("Nome o descrizione breve")); content.addView(title)
        content.addView(label("Indirizzo (facoltativo)")); content.addView(address)
        content.addView(addressSuggestion)
        content.addView(label("Tipo lavoro")); content.addView(typeSpinner)
        val advanced = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label("Stato")); addView(statusSpinner)
            addView(label("Inizio")); addView(start)
            addView(label("Fine prevista")); addView(end)
            addView(label("Note")); addView(notes)
        }
        content.addView(geSignatureText("Basta un cliente, un nome o un indirizzo.", GeType.BODY_SM))
        geAdvancedSection(content, advanced, existing != null, "Stato, date e note")

        val scroll = ScrollView(this).apply { addView(content) }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (existing == null) "Nuovo cantiere" else "Modifica ${existing.code}")
            .setView(scroll)
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
            .apply {
                if (existing != null) setNeutralButton("Elimina", null)
            }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosenClient = clientOptions.getOrNull(clientIndex)
                val record = existing?.copy() ?: JobsiteRecord()
                // If the original client has disappeared, preserve the saved link
                // instead of silently clearing it on an unrelated edit.
                if (!(missingOriginal && clientIndex == 1)) {
                    record.clientId = chosenClient?.id ?: 0
                    record.clientGe360Id = chosenClient?.ge360Id.orEmpty()
                    record.clientName = chosenClient?.fullName().orEmpty()
                }
                record.title = title.text.toString().trim()
                record.address = address.text.toString().trim()
                record.workType = typeSpinner.selectedItem.toString()
                record.status = statusSpinner.selectedItem.toString()
                record.startDate = start.text.toString().trim()
                record.targetEndDate = end.text.toString().trim()
                record.notes = notes.text.toString().trim()
                if (record.title.isBlank() && record.address.isBlank() && record.clientName.isBlank()) {
                    Toast.makeText(this, "Inserisci almeno cliente, nome o indirizzo", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                runCatching { store.save(record) }.onSuccess {
                    dialog.dismiss()
                    loadJobsites()
                }.onFailure { Toast.makeText(this, it.message ?: "Cantiere non salvato", Toast.LENGTH_LONG).show() }
            }
            if (existing != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Elimina cantiere")
                        .setMessage("Eliminare ${existing.code}? Questa operazione non elimina il cliente.")
                        .setPositiveButton("Elimina") { _, _ ->
                            store.delete(existing.id)
                            dialog.dismiss()
                            loadJobsites()
                        }
                        .setNegativeButton("Annulla", null)
                        .show()
                }
            }
        }
        dialog.show()
    }

    private fun showDataMenu(anchor: View) {
        PopupMenu(this, anchor).apply {
            menu.add("Esporta backup cantieri")
            menu.add("Importa backup · unisci")
            menu.add("Importa backup · sostituisci")
            setOnMenuItemClickListener {
                when (it.title.toString()) {
                    "Esporta backup cantieri" -> exportBackup()
                    "Importa backup · unisci" -> importBackup(false)
                    "Importa backup · sostituisci" -> importBackup(true)
                }
                true
            }
            show()
        }
    }

    private fun exportBackup() {
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ITALY).format(Date())
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "GE360-cantieri_$stamp.json")
        }, REQUEST_EXPORT)
    }

    private fun importBackup(replace: Boolean) {
        pendingReplace = replace
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }, REQUEST_IMPORT)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            if (requestCode == REQUEST_EXPORT) {
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(store.exportJson()) }
                Toast.makeText(this, "Backup cantieri creato", Toast.LENGTH_SHORT).show()
            } else if (requestCode == REQUEST_IMPORT) {
                val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return
                val count = store.importJson(json, pendingReplace)
                loadJobsites()
                Toast.makeText(this, "$count cantieri importati", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Backup non valido: ${e.message ?: "errore"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 12f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(10), 0, 0)
    }

    private fun field(hintText: String, value: String, multiline: Boolean = false) = EditText(this).apply {
        applyGe360Input()
        hint = hintText
        setText(value)
        if (multiline) {
            minLines = 3
            gravity = Gravity.TOP
        } else setSingleLine(true)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_CLIENT_ID = "ge360_client_id"
        const val EXTRA_CREATE_NEW = "ge360_new_jobsite"
        private const val REQUEST_EXPORT = 501
        private const val REQUEST_IMPORT = 502
        private var pendingReplace = false
    }
}
