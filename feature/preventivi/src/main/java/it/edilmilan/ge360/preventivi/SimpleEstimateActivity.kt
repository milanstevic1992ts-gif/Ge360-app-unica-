package it.edilmilan.ge360.preventivi

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.applyGe360Primary
import it.edilmilan.ge360.core.common.ui.applyGe360Secondary
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import org.json.JSONObject
import java.util.UUID
import kotlin.math.round

/**
 * Preventivo semplice in tre passaggi: cliente, lavori, riepilogo.
 *
 * Ogni lavoro entra nel preventivo in uno di tre modi: a misura con prezzo, a
 * misura da completare, a corpo. Salva nello stesso archivio e con le
 * stesse regole di [EstimatesActivity]. Le voci che questo flusso non sa leggere
 * per intero (rilievi, ambienti, configuratori, opzioni) restano all'editor completo.
 */
class SimpleEstimateActivity : BaseGeActivity() {
    /** Il rilievo restituisce le superfici scelte: diventano voci normali del preventivo. */
    private val surveyLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            if (data?.getBooleanExtra(SurveyEstimateContract.PICK_PLAN, false) == true) {
                record.surveyId = data.getStringExtra(SurveyEstimateContract.PLAN_ID).orEmpty()
                record.surveyTitle = data.getStringExtra(SurveyEstimateContract.PLAN_TITLE).orEmpty()
                render(scrollTop = false)
            } else addSurveyLines(data?.getStringExtra(SurveyEstimateContract.EXTRA_LINES).orEmpty())
        }
    }

    private data class Choice(val index: Int, val label: String) {
        override fun toString(): String = label
    }

    private lateinit var store: EstimateStore
    private lateinit var clients: ClientStore
    private lateinit var jobsites: JobsiteStore
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var scroll: ScrollView
    private var listBox: LinearLayout? = null

    private var record = EstimateRecord()
    private var savedSnapshot = ""
    private var step = STEP_CLIENT
    private var startStep = STEP_CLIENT
    // Aperto dal riepilogo con "Modifica": "Fatto" e Indietro tornano lì.
    private var clientFromSummary = false
    private var group = ALL_GROUPS
    private var query = ""

    // Il lavoro aperto nella scheda. I due prezzi restano separati: un prezzo al
    // m² non diventa mai un prezzo a corpo, e viceversa.
    private var editing: EstimateItem? = null
    private var editingIsNew = false
    private var editMode = SimplePriceMode.MEASURED
    private var editUnit = "m²"
    private var editQuantity = ""
    private var editRate = ""
    private var editLump = ""
    private var editName = ""
    private var itemTotal: TextView? = null
    private var itemPreview: TextView? = null
    private var itemError: TextView? = null

    private val prices by lazy { runCatching { store.priceList() }.getOrElse { emptyList() } }
    private val history by lazy {
        SmartPricing(runCatching { store.smartPricingHistory(record.id) }.getOrElse { emptyList() })
    }
    private val choices by lazy { buildChoices() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = EstimateStore(this).managed()
        clients = ClientStore(this).managed()
        jobsites = JobsiteStore(this).managed()
        val restored = savedInstanceState != null && restore(savedInstanceState)
        if (!restored && !loadFromIntent()) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(buildFrame())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        render()
        if (!restored && record.id == 0L && record.surveyId.isNotBlank() &&
            intent.hasExtra(SurveyEstimateContract.INITIAL_ROOMS)) {
            openSurvey(fromEditor = true)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_RECORD, EstimateJsonCodec.recordToJson(record).toString())
        outState.putLong(STATE_RECORD_ID, record.id)
        outState.putString(STATE_SAVED, savedSnapshot)
        outState.putInt(STATE_STEP, step)
        outState.putInt(STATE_START_STEP, startStep)
        outState.putBoolean(STATE_CLIENT_FROM_SUMMARY, clientFromSummary)
        outState.putString(STATE_GROUP, group)
        outState.putString(STATE_QUERY, query)
        editing?.let {
            outState.putString(STATE_EDITING, EstimateJsonCodec.itemToJson(it).toString())
            outState.putBoolean(STATE_EDITING_NEW, editingIsNew)
            outState.putString(STATE_EDIT_MODE, editMode.name)
            outState.putString(STATE_EDIT_UNIT, editUnit)
            outState.putString(STATE_EDIT_QTY, editQuantity)
            outState.putString(STATE_EDIT_RATE, editRate)
            outState.putString(STATE_EDIT_LUMP, editLump)
            outState.putString(STATE_EDIT_NAME, editName)
        }
    }

    private fun restore(state: Bundle): Boolean = runCatching {
        record = EstimateJsonCodec.recordFromJson(JSONObject(requireNotNull(state.getString(STATE_RECORD))))
        record.id = state.getLong(STATE_RECORD_ID)
        savedSnapshot = state.getString(STATE_SAVED).orEmpty()
        step = state.getInt(STATE_STEP, STEP_CLIENT).coerceIn(STEP_CLIENT, STEP_ITEM)
        startStep = state.getInt(STATE_START_STEP, STEP_CLIENT).coerceIn(STEP_CLIENT, STEP_SUMMARY)
        clientFromSummary = state.getBoolean(STATE_CLIENT_FROM_SUMMARY)
        group = state.getString(STATE_GROUP) ?: ALL_GROUPS
        query = state.getString(STATE_QUERY).orEmpty()
        state.getString(STATE_EDITING)?.let { json ->
            editing = EstimateJsonCodec.itemFromJson(JSONObject(json))
            editingIsNew = state.getBoolean(STATE_EDITING_NEW)
            editMode = SimplePriceMode.valueOf(state.getString(STATE_EDIT_MODE) ?: SimplePriceMode.MEASURED.name)
            editUnit = state.getString(STATE_EDIT_UNIT) ?: "m²"
            editQuantity = state.getString(STATE_EDIT_QTY).orEmpty()
            editRate = state.getString(STATE_EDIT_RATE).orEmpty()
            editLump = state.getString(STATE_EDIT_LUMP).orEmpty()
            editName = state.getString(STATE_EDIT_NAME).orEmpty()
        }
        if (step == STEP_ITEM && editing == null) step = STEP_WORKS
        true
    }.getOrDefault(false)

    private fun loadFromIntent(): Boolean {
        val id = intent.getStringExtra(EXTRA_ESTIMATE_ID).orEmpty()
        if (id.isNotBlank()) {
            val existing = runCatching { store.getByGe360Id(id) }.getOrNull()
            if (existing == null) {
                toast("Preventivo non disponibile")
                finish()
                return false
            }
            if (store.isProtected(existing) || !SimpleEstimatePricing.simpleEditable(existing) ||
                store.hasMeasuredLinks(existing)) {
                openFullEditor(existing.ge360Id, pdf = false)
                finish()
                return false
            }
            record = existing
            val linked = existing.clientGe360Id.takeIf { it.isNotBlank() }
                ?.let { runCatching { clients.getByGe360Id(it) }.getOrNull() }
            val (first, last) = EstimateParty.initialNames(existing, linked)
            record.clientFirstName = first
            record.clientLastName = last
            step = STEP_SUMMARY
        } else {
            record = EstimateRecord()
            step = STEP_CLIENT
            val jobId = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
            if (jobId.isNotBlank()) {
                runCatching { jobsites.getByGe360Id(jobId) }.getOrNull()?.let { job ->
                    applyJobsite(job)
                    if (record.clientName.isNotBlank()) step = STEP_WORKS
                }
            }
            val planId = intent.getStringExtra(SurveyEstimateContract.PLAN_ID).orEmpty()
            if (planId.isNotBlank() && intent.hasExtra(SurveyEstimateContract.INITIAL_ROOMS)) {
                record.surveyId = planId
                record.surveyTitle = intent.getStringExtra(SurveyEstimateContract.PLAN_TITLE).orEmpty()
                record.title = record.title.ifBlank { record.surveyTitle }
                step = STEP_WORKS
            }
        }
        startStep = step
        markSaved()
        return true
    }

    // ---------------------------------------------------------------------
    // Cornice e navigazione
    // ---------------------------------------------------------------------

    private fun buildFrame(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ge360Brand.Background)
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), dp(GeSpace.XL))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(View(this).apply { setBackgroundColor(Ge360Brand.Border) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ge360Brand.Surface)
            setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.MD))
        }
        root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // La schermata disegna da bordo a bordo: barre di sistema, ritaglio della
        // fotocamera e tastiera lasciano il loro spazio qui, una volta sola.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        return root
    }

    private fun render(scrollTop: Boolean = true) {
        body.removeAllViews()
        footer.removeAllViews()
        listBox = null
        itemTotal = null
        itemPreview = null
        itemError = null
        when (step) {
            STEP_CLIENT -> renderClient()
            STEP_WORKS -> renderWorks()
            STEP_SUMMARY -> renderSummary()
            else -> renderItem()
        }
        if (scrollTop) scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun goBack() {
        hideKeyboard()
        when (step) {
            STEP_ITEM -> { editing = null; step = STEP_WORKS; render() }
            STEP_SUMMARY -> if (startStep == STEP_SUMMARY) leave() else { step = STEP_WORKS; render() }
            STEP_WORKS -> when {
                startStep == STEP_SUMMARY -> { step = STEP_SUMMARY; render() }
                record.id == 0L -> { step = STEP_CLIENT; render() }
                else -> leave()
            }
            STEP_CLIENT -> if (clientFromSummary) { clientFromSummary = false; step = STEP_SUMMARY; render() } else leave()
            else -> leave()
        }
    }

    private fun leave() {
        if (!hasEdits()) { finish(); return }
        AlertDialog.Builder(this)
            .setTitle("Salvare il preventivo?")
            .setMessage("Hai delle modifiche non ancora salvate.")
            .setPositiveButton("Salva") { _, _ -> if (save()) finish() }
            .setNegativeButton("Esci senza salvare") { _, _ -> finish() }
            .setNeutralButton("Annulla", null)
            .show()
    }

    // ---------------------------------------------------------------------
    // Passaggio 1 · Cliente
    // ---------------------------------------------------------------------

    private fun renderClient() {
        header(if (record.id > 0) "Preventivo ${record.number}" else "Nuovo preventivo", "Per chi è e dove si lavora")
        stepsBar(STEP_CLIENT)
        body.addView(label("Tutti i campi sono facoltativi: scrivi quello che sai.", GeType.BODY_SM,
            color = Ge360Brand.TextSecondary), lp(top = GeSpace.SM))

        body.addView(card(fill = Ge360Brand.Inverse, stroke = Ge360Brand.Inverse, onClick = { openSurvey(true) }) {
            val linkedPlan = record.surveyId.isNotBlank()
            addView(label(if (linkedPlan) "RILIEVO COLLEGATO" else "RILIEVO FACOLTATIVO",
                GeType.BODY_SM, bold = true, color = Ge360Brand.OnInverse))
            addView(label(record.surveyTitle.ifBlank { "Seleziona un rilievo" }, GeType.H3,
                bold = true, color = Ge360Brand.OnInverse), lp(top = GeSpace.XS))
            if (linkedPlan) addView(label("Cambia o scollega la pianta", GeType.BODY_SM,
                color = Ge360Brand.OnInverse), lp(top = GeSpace.XS))
        }, lp(top = GeSpace.SM))

        val linked = record.clientId > 0 || record.clientGe360Id.isNotBlank()
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(sectionTitle("Cliente"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(linkText(if (linked) "Cambia dalla rubrica" else "Dalla rubrica") { pickClient() })
        }, lp(top = GeSpace.MD))
        val nameType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME or
            InputType.TYPE_TEXT_FLAG_CAP_WORDS
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(field("Nome", "Es. Mario", record.clientFirstName, nameType) {
                record.clientFirstName = it
                EstimateParty.syncClientName(record, clearWhenEmpty = true)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(field("Cognome", "Es. Rossi", record.clientLastName, nameType) {
                record.clientLastName = it
                EstimateParty.syncClientName(record, clearWhenEmpty = true)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(GeSpace.SM) })
        }, lp(top = GeSpace.XS))

        body.addView(sectionTitle("Luogo dei lavori"), lp(top = GeSpace.LG))
        body.addView(field("Via e numero civico", "Es. Via Roma 12", record.workAddress, InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS or InputType.TYPE_TEXT_FLAG_CAP_WORDS) {
            record.workAddress = it
        }, lp(top = GeSpace.SM))
        body.addView(field("Piano / interno", "Es. 3° piano, int. 5", record.workFloor,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) {
            record.workFloor = it
        }, lp(top = GeSpace.SM))

        body.addView(sectionTitle("Cantiere (facoltativo)"), lp(top = GeSpace.LG))
        val job = listOf(record.jobsiteCode, record.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" · ")
        body.addView(choiceCard(job.ifBlank { "Nessun cantiere" }, "Tocca per collegare un cantiere",
            job.isNotBlank()) { pickJobsite() }, lp(top = GeSpace.SM))
        body.addView(sectionTitle("Titolo del preventivo"), lp(top = GeSpace.LG))
        body.addView(geInput(hint = "Es. Ristrutturazione bagno", initial = record.title).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            doAfterTextChanged { record.title = it?.toString()?.trim().orEmpty() }
        }, lp(top = GeSpace.SM))
        footer.addView(primary(if (clientFromSummary) "Fatto: torna al riepilogo" else "Avanti: scegli i lavori") {
            hideKeyboard()
            step = if (clientFromSummary) STEP_SUMMARY else STEP_WORKS
            clientFromSummary = false
            render()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
    }

    /** Campo di testo con la sua etichetta sopra: il suggerimento non sparisce scrivendo. */
    private fun field(title: String, hint: String, initial: String, type: Int, onChange: (String) -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(fieldLabel(title))
            addView(geInput(hint = hint, inputType = type, initial = initial).apply {
                doAfterTextChanged { onChange(it?.toString()?.trim().orEmpty()) }
            }, lp(top = GeSpace.XS))
        }

    private fun pickClient() {
        val rows = runCatching { clients.search() }.getOrElse { emptyList() }
        if (rows.isEmpty()) { toast("La rubrica è vuota: scrivi nome e cognome"); return }
        val linked = record.clientId > 0 || record.clientGe360Id.isNotBlank()
        val options = (if (linked) listOf(Choice(-1, "Scollega dalla rubrica")) else emptyList()) +
            rows.mapIndexed { i, c -> Choice(i, c.fullName()) }
        pickFromList("Scegli dalla rubrica", options) { choice ->
            if (choice.index < 0) {
                record.clientId = 0
                record.clientGe360Id = ""
                clearJobsiteOfOtherClient()
            } else {
                applyClient(rows[choice.index], overwriteNames = true)
            }
            render(scrollTop = false)
        }
    }

    private fun pickJobsite() {
        val all = runCatching { jobsites.list() }.getOrElse { emptyList() }
        val own = all.filter { sameClient(it) }
        val rows = own.ifEmpty { all }
        val options = listOf(Choice(-1, "Nessun cantiere")) + rows.mapIndexed { i, j ->
            Choice(i, listOf(j.code, j.displayTitle()).filter { it.isNotBlank() }.joinToString(" · "))
        }
        pickFromList("Collega un cantiere", options) { choice ->
            if (choice.index < 0) clearJobsite() else applyJobsite(rows[choice.index])
            render(scrollTop = false)
        }
    }

    private fun sameClient(job: JobsiteRecord): Boolean =
        (record.clientGe360Id.isNotBlank() && job.clientGe360Id == record.clientGe360Id) ||
            (record.clientId > 0 && job.clientId == record.clientId)

    private fun applyClient(client: ClientRecord, overwriteNames: Boolean) {
        record.clientId = client.id
        record.clientGe360Id = client.ge360Id
        record.clientName = client.fullName()
        if (overwriteNames || EstimateParty.fullName(record.clientFirstName, record.clientLastName).isEmpty()) {
            record.clientFirstName = client.firstName.trim()
            record.clientLastName = client.lastName.trim()
        }
        if (record.workAddress.isBlank()) record.workAddress = client.address.trim()
        EstimateParty.syncClientName(record, clearWhenEmpty = false)
        clearJobsiteOfOtherClient()
    }

    private fun clearJobsiteOfOtherClient() {
        if (record.jobsiteId.isBlank()) return
        val job = runCatching { jobsites.getByGe360Id(record.jobsiteId) }.getOrNull()
        if (job == null || !sameClient(job)) clearJobsite()
    }

    private fun clearJobsite() {
        record.jobsiteId = ""
        record.jobsiteCode = ""
        record.jobsiteTitle = ""
    }

    private fun applyJobsite(job: JobsiteRecord) {
        record.jobsiteId = job.ge360Id
        record.jobsiteCode = job.code
        record.jobsiteTitle = job.displayTitle()
        // L'indirizzo del cantiere è il luogo dei lavori: vince su quello del cliente.
        if (job.address.isNotBlank()) record.workAddress = job.address.trim()
        if (record.workType.isBlank()) record.workType = job.workType
        if (record.title.isBlank()) record.title = job.workType.ifBlank { job.displayTitle() }
        val client = job.clientGe360Id.takeIf { it.isNotBlank() }
            ?.let { id -> runCatching { clients.getByGe360Id(id) }.getOrNull() }
        if (client != null) {
            applyClient(client, overwriteNames = false)
        } else if (record.clientName.isBlank() && job.clientName.isNotBlank()) {
            record.clientName = job.clientName.trim()
            if (EstimateParty.fullName(record.clientFirstName, record.clientLastName).isEmpty()) {
                record.clientFirstName = record.clientName
            }
        }
    }

    // ---------------------------------------------------------------------
    // Passaggio 2 · Lavori
    // ---------------------------------------------------------------------

    private fun renderWorks() {
        header(if (record.id > 0) "Preventivo ${record.number}" else "Nuovo preventivo",
            record.workAddress.ifBlank { record.jobsiteTitle })
        stepsBar(STEP_WORKS)
        body.addView(card(fill = Ge360Brand.Inverse, stroke = Ge360Brand.Inverse, onClick = {
            hideKeyboard()
            clientFromSummary = false
            step = STEP_CLIENT
            render()
        }) {
            addView(label("CLIENTE", GeType.CAPTION, true, Ge360Brand.OnInverse))
            addView(label(record.clientName.ifBlank { "Scegli cliente" }, GeType.TITLE, true,
                Ge360Brand.OnInverse), lp(top = GeSpace.XS))
            addView(label(record.title.ifBlank { "Modifica i dati del preventivo" }, GeType.BODY,
                color = Ge360Brand.OnInverse), lp(top = GeSpace.SM))
        }, lp(top = GeSpace.MD))
        body.addView(label("Misure dei lavori", GeType.H2, true), lp(top = GeSpace.XL))
        body.addView(measureChoice("Da un rilievo",
            record.surveyTitle.ifBlank { "Scegli stanza e superficie" }, "Apri", true) { openSurvey() },
            lp(top = GeSpace.MD))
        body.addView(measureChoice("Inserimento manuale", "Puoi aggiungere solo il nome",
            "Aggiungi", false) { addCustomWork() }, lp(top = GeSpace.MD))
        body.addView(sectionTitle("Catalogo lavori"), lp(top = GeSpace.XL))
        body.addView(geSearchInput("Cerca un lavoro, es. piastrelle").apply {
            setText(query)
            doAfterTextChanged {
                query = it?.toString().orEmpty()
                refreshList()
            }
        })
        val groups = choices.map { it.category }.distinct().sortedBy { QuickEstimateInput.normalized(it) }
        if (group != ALL_GROUPS && group !in groups) group = ALL_GROUPS
        body.addView(geFilterRow(listOf(ALL_GROUPS) + groups, group) { selected ->
            group = selected
            refreshList()
        })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listBox = box
        body.addView(box, lp(top = GeSpace.XS))
        refreshList()
        renderWorksFooter()
    }

    private fun openSurvey(pickOnly: Boolean = false, fromEditor: Boolean = false) {
        hideKeyboard()
        val intent = Intent().setClassName(this, SurveyEstimateContract.PICKER_CLASS)
            .putExtra(SurveyEstimateContract.PICK_PLAN, pickOnly)
            .putExtra(SurveyEstimateContract.PLAN_ID, record.surveyId)
            .putExtra(SurveyEstimateContract.PLAN_SITE, record.jobsiteId)
        if (fromEditor) {
            intent.putStringArrayListExtra(SurveyEstimateContract.INITIAL_ROOMS,
                this.intent.getStringArrayListExtra(SurveyEstimateContract.INITIAL_ROOMS))
            intent.putExtra(SurveyEstimateContract.INITIAL_SURFACE,
                this.intent.getStringExtra(SurveyEstimateContract.INITIAL_SURFACE))
            intent.putExtra(SurveyEstimateContract.INITIAL_3D,
                this.intent.getBooleanExtra(SurveyEstimateContract.INITIAL_3D, false))
        }
        runCatching { surveyLauncher.launch(intent) }
            .onFailure { toast("Il rilievo non è disponibile in questa versione dell'app") }
    }

    private fun addSurveyLines(json: String) {
        val lines = SurveyEstimateLine.listFromJson(json).filter { it.valid() }
        if (lines.isEmpty()) return
        lines.forEach { record.items.add(it.toEstimateItem()) }
        recalc()
        toast(if (lines.size == 1) "Aggiunta 1 voce dal rilievo" else "Aggiunte ${lines.size} voci dal rilievo")
        step = STEP_WORKS
        render()
    }

    private fun refreshList() {
        val box = listBox ?: return
        box.removeAllViews()
        val words = QuickEstimateInput.words(query)
        fun matches(vararg parts: String): Boolean {
            val haystack = QuickEstimateInput.normalized(parts.joinToString(" "))
            return words.all { it in haystack }
        }
        val inEstimate = record.items.filter { matches(it.name, it.category, it.description) }
        if (inEstimate.isNotEmpty()) {
            box.addView(sectionTitle("Nel preventivo (${record.items.size})"), lp(top = GeSpace.MD))
            inEstimate.forEach { item ->
                box.addView(workRow(item.name.ifBlank { "Lavoro senza nome" }, SimpleEstimatePricing.lineLabel(item),
                    selected = true, warning = SimpleEstimatePricing.isToDefine(item), action = "Tocca per modificare") {
                    openItem(item, isNew = false)
                }, lp(top = GeSpace.SM))
            }
        }
        val present = record.items.map { it.priceListCode }.toSet()
        val catalog = QuickEstimateInput.search(choices, query, if (group == ALL_GROUPS) "Tutte" else group, emptyList())
            .filterNot { it.code.startsWith(StandardWorkCatalog.PREFIX) && it.code in present }
        box.addView(sectionTitle(if (record.items.isEmpty()) "Scegli i lavori da fare" else "Aggiungi altri lavori"),
            lp(top = GeSpace.LG))
        if (catalog.isEmpty()) {
            box.addView(label("Nessun lavoro trovato: puoi aggiungerlo come lavoro non in elenco.",
                GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.SM))
        }
        catalog.forEach { choice ->
            box.addView(workRow(choice.name, catalogDetail(choice), selected = false, warning = false,
                action = "Tocca per aggiungere") { openItem(newItemFor(choice), isNew = true) }, lp(top = GeSpace.SM))
        }
        box.addView(secondary("+ Lavoro non in elenco") { addCustomWork() }, lp(top = GeSpace.MD))
    }

    private fun addCustomWork() {
        openItem(EstimateItem(ge360Id = UUID.randomUUID().toString(), name = query.trim(),
            category = "Personalizzate", unit = "m²", priceMode = "unit"), isNew = true)
    }

    private fun measureChoice(title: String, detail: String, action: String, highlighted: Boolean,
                              onClick: () -> Unit): View =
        card(fill = if (highlighted) Ge360Brand.ForestSoft else Ge360Brand.Surface, onClick = onClick) {
            val stacked = resources.configuration.screenWidthDp < 350 || resources.configuration.fontScale > 1.25f
            addView(LinearLayout(context).apply {
                orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(GeTouch.COMFORTABLE)
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(title, GeType.H3, true))
                    addView(label(detail, GeType.BODY_SM, color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))
                }, if (stacked) lp() else LinearLayout.LayoutParams(0, -2, 1f))
                addView(label(action, GeType.BODY_SM, true,
                    if (highlighted) Ge360Brand.OnSecondary else Ge360Brand.Text).apply {
                    gravity = Gravity.CENTER
                    minWidth = dp(90)
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                    background = brandRounded(fill = if (highlighted) Ge360Brand.Forest else Ge360Brand.Background,
                        radiusDp = GeRadius.CONTROL, strokeDp = 0)
                }, LinearLayout.LayoutParams(-2, -2).apply {
                    if (stacked) topMargin = dp(GeSpace.SM) else marginStart = dp(GeSpace.SM)
                })
            })
        }

    private fun renderWorksFooter() {
        recalc()
        val count = record.items.size
        val pending = SimpleEstimatePricing.pendingItems(record).size
        if (count == 0) {
            footer.addView(primary("Scegli un rilievo") { openSurvey() }.apply {
                minimumHeight = dp(GeTouch.COMFORTABLE)
            }, lp())
            return
        }
        val counter = when (count) {
            1 -> "1 lavoro scelto"
            else -> "$count lavori scelti"
        }
        val counterText = if (pending > 0) "$counter · $pending da completare" else counter
        footer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(counterText, GeType.BODY_SM, color = Ge360Brand.TextSecondary))
                addView(label(SimpleEstimatePricing.money(record.finalTotal), GeType.TITLE, bold = true,
                    color = Ge360Brand.ForestDark))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(primary("Avanti") {
                hideKeyboard()
                step = STEP_SUMMARY
                render()
            }.apply { isEnabled = count > 0 }, LinearLayout.LayoutParams(dp(140), dp(52)))
        })
    }

    private fun buildChoices(): List<QuickWorkChoice> {
        val pricedCodes = prices.map { it.code }.toSet()
        val technical = StandardWorkCatalog.entries.associateBy { it.code }
        return prices.filter { it.name.isNotBlank() }.map {
            QuickWorkChoice(it.code, it.name, QuickEstimateInput.catalogCategory(it.code, it.category), it.unit,
                it.suggestedPrice?.takeIf { p -> p.isFinite() && p > 0.0 },
                it.category + " " + technical[it.code]?.searchableText().orEmpty())
        } + StandardWorkCatalog.entries.filter { it.code !in pricedCodes }.map {
            QuickWorkChoice(it.code, it.title, QuickEstimateInput.catalogCategory(it.code, it.group), it.unit,
                null, it.searchableText())
        }
    }

    private fun catalogDetail(choice: QuickWorkChoice): String {
        val usual = "di solito " + unitShort(choice.unit)
        return choice.price?.let { "$usual · listino ${SimpleEstimatePricing.money(it)}" } ?: usual
    }

    private fun unitShort(unit: String): String = when (unit) {
        "corpo", "forfait" -> "a corpo"
        "m²" -> "a m²"
        "ml" -> "a metro"
        "cad." -> "a pezzo"
        else -> "a $unit"
    }

    private fun newItemFor(choice: QuickWorkChoice): EstimateItem {
        val standard = StandardWorkCatalog.entries.firstOrNull { it.code == choice.code }
        val price = prices.firstOrNull { it.code == choice.code }
        val item = standard?.toEstimateItem() ?: EstimateItem(
            ge360Id = UUID.randomUUID().toString(), priceListCode = choice.code,
            category = price?.category ?: choice.category, name = choice.name, unit = choice.unit,
            priceMode = price?.priceMode ?: "unit")
        if (price != null) {
            item.unit = price.unit
            item.priceMode = price.priceMode
            item.unitPrice = price.suggestedPrice?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        }
        return item
    }

    // ---------------------------------------------------------------------
    // Scheda del singolo lavoro
    // ---------------------------------------------------------------------

    private fun openItem(item: EstimateItem, isNew: Boolean) {
        hideKeyboard()
        editing = item.copy()
        editingIsNew = isNew
        editMode = SimpleEstimatePricing.modeOf(item)
        editUnit = SimpleEstimatePricing.measureUnit(item.unit)
        editName = item.name
        val known = item.unitPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: if (isNew) runCatching { history.latest(item)?.item?.unitPrice }.getOrNull()?.takeIf { it > 0.0 } else null
        editQuantity = if (editMode == SimplePriceMode.LUMP_SUM || (isNew && item.quantity <= 1.0)) ""
            else SimpleEstimatePricing.inputText(item.quantity, decimals = false)
        editRate = if (editMode == SimplePriceMode.MEASURED) known?.let { SimpleEstimatePricing.inputText(it, true) }.orEmpty() else ""
        editLump = if (editMode == SimplePriceMode.LUMP_SUM) known?.let { SimpleEstimatePricing.inputText(it, true) }.orEmpty() else ""
        step = STEP_ITEM
        render()
    }

    private fun renderItem() {
        val item = editing ?: run { step = STEP_WORKS; render(); return }
        val free = item.priceListCode.isBlank()
        header(if (free && editingIsNew) "Lavoro non in elenco" else item.name.ifBlank { "Lavoro" },
            item.category.takeIf { it.isNotBlank() && it != "Personalizzate" }.orEmpty())
        if (free) {
            body.addView(fieldLabel("Nome del lavoro"), lp(top = GeSpace.MD))
            body.addView(geInput(hint = "Es. Posa battiscopa in legno", initial = editName).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                doAfterTextChanged {
                    editName = it?.toString().orEmpty()
                    updateItemPreview()
                }
            }, lp(top = GeSpace.XS))
        }

        body.addView(sectionTitle("Come lo metti nel preventivo?"), lp(top = GeSpace.LG))
        body.addView(label("Basta il nome del lavoro. Puoi aggiungere quantità e prezzo più tardi.", GeType.BODY_SM), lp(top = GeSpace.XS))
        val unitName = SimpleEstimatePricing.unitName(editUnit)
        val rateLabel = SimpleEstimatePricing.unitPriceLabel(editUnit).lowercase()
        listOf(
            Triple(SimplePriceMode.MEASURED, "$unitName con prezzo", "$editUnit × $rateLabel"),
            Triple(SimplePriceMode.MEASURED_TO_DEFINE, "$unitName senza prezzo",
                "Puoi lasciare vuota anche la quantità"),
            Triple(SimplePriceMode.LUMP_SUM, "A corpo", "Un prezzo unico per tutto il lavoro")
        ).forEach { (mode, title, detail) ->
            body.addView(modeOption(title, detail, mode == editMode) {
                if (editMode != mode) {
                    editMode = mode
                    render(scrollTop = false)
                }
            }, lp(top = GeSpace.SM))
        }

        body.addView(card {
            if (editMode != SimplePriceMode.LUMP_SUM) {
                addView(unitChips())
                addView(fieldLabel(unitName), lp(top = GeSpace.MD))
                addView(numberRow(editQuantity, editUnit) {
                    editQuantity = it
                    updateItemPreview()
                }, lp(top = GeSpace.XS))
                if (editUnit == "m²") addView(secondary("Calcola lunghezza × larghezza") {
                    askDimensions { area ->
                        editQuantity = SimpleEstimatePricing.inputText(area, decimals = false)
                        render(scrollTop = false)
                    }
                }, lp(top = GeSpace.SM, height = dp(GeTouch.MINIMUM)))
            }
            if (editMode != SimplePriceMode.MEASURED_TO_DEFINE) {
                val lump = editMode == SimplePriceMode.LUMP_SUM
                addView(fieldLabel(if (lump) "Prezzo a corpo" else SimpleEstimatePricing.unitPriceLabel(editUnit)),
                    lp(top = GeSpace.MD))
                addView(numberRow(if (lump) editLump else editRate, "€") {
                    if (lump) editLump = it else editRate = it
                    updateItemPreview()
                }, lp(top = GeSpace.XS))
                lastPriceHint(item)?.let { addView(it, lp(top = GeSpace.XS)) }
            }
            addView(divider())
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label("Totale lavoro", GeType.H3, bold = true, color = Ge360Brand.TextSecondary),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(label("", GeType.TITLE, bold = true, color = Ge360Brand.ForestDark).also { itemTotal = it })
            })
        }, lp(top = GeSpace.MD))

        body.addView(card(fill = Ge360Brand.SurfaceWarm) {
            addView(label("Anteprima lavorazione", GeType.CAPTION, bold = true, color = Ge360Brand.TextSecondary))
            addView(label("", GeType.BODY, color = Ge360Brand.Text).also { itemPreview = it }, lp(top = GeSpace.XS))
        }, lp(top = GeSpace.MD))
        body.addView(label("", GeType.BODY_SM, bold = true, color = Ge360Brand.Danger).apply {
            visibility = View.GONE
            itemError = this
        }, lp(top = GeSpace.SM))

        footer.addView(primary(if (editingIsNew) "Aggiungi al preventivo" else "Salva il lavoro") { commitItem() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        if (!editingIsNew) footer.addView(secondary("Togli dal preventivo") { confirmRemove() },
            lp(top = GeSpace.SM, height = dp(GeTouch.MINIMUM)))
        updateItemPreview()
    }

    private fun unitChips(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(label("Unità", GeType.BODY_SM, bold = true, color = Ge360Brand.TextSecondary),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(GeSpace.SM) })
        SimpleEstimatePricing.MEASURE_UNITS.forEach { unit ->
            val selected = unit == editUnit
            addView(MaterialButton(context).apply {
                text = if (unit == "cad.") "pezzi" else unit
                if (selected) applyGe360Primary() else applyGe360Secondary()
                contentDescription = SimpleEstimatePricing.unitName(unit) + if (selected) ", scelto" else ""
                setOnClickListener {
                    if (editUnit != unit) {
                        editUnit = unit
                        editRate = ""  // un prezzo al m² non vale al metro o al pezzo
                        render(scrollTop = false)
                    }
                }
            }, LinearLayout.LayoutParams(0, dp(GeTouch.MINIMUM), 1f).apply { marginStart = dp(GeSpace.XS) })
        }
    }

    private fun lastPriceHint(item: EstimateItem): View? {
        val probe = item.copy(unit = if (editMode == SimplePriceMode.LUMP_SUM) "corpo" else editUnit,
            priceMode = if (editMode == SimplePriceMode.LUMP_SUM) "body" else "unit")
        val last = runCatching { history.latest(probe) }.getOrNull() ?: return null
        val price = last.item.unitPrice.takeIf { it.isFinite() && it > 0.0 } ?: return null
        val text = SimpleEstimatePricing.inputText(price, decimals = true)
        val suffix = if (editMode == SimplePriceMode.LUMP_SUM) "" else " al ${editUnit}"
        return label("L'ultima volta: ${SimpleEstimatePricing.money(price)}$suffix · usa", GeType.BODY_SM,
            bold = true, color = Ge360Brand.Accent).apply {
            minHeight = dp(GeTouch.MINIMUM)
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            contentDescription = "Usa l'ultimo prezzo, ${SimpleEstimatePricing.money(price)}$suffix"
            setOnClickListener {
                if (editMode == SimplePriceMode.LUMP_SUM) editLump = text else editRate = text
                render(scrollTop = false)
            }
        }
    }

    private fun applyDraft(item: EstimateItem) = SimpleEstimatePricing.applyDraft(
        item, editMode, editQuantity, editUnit, if (editMode == SimplePriceMode.LUMP_SUM) editLump else editRate)

    private fun trialItem(): EstimateItem? {
        val item = editing ?: return null
        val copy = item.copy(name = if (item.priceListCode.isBlank()) editName.trim() else item.name)
        return runCatching {
            applyDraft(copy)
            copy
        }.getOrNull()
    }

    private fun updateItemPreview() {
        val trial = trialItem()
        itemTotal?.text = when {
            trial == null -> "—"
            SimpleEstimatePricing.isToDefine(trial) -> "da definire"
            else -> SimpleEstimatePricing.money(trial.total)
        }
        itemPreview?.text = trial?.let {
            if (SimpleEstimatePricing.isToDefine(it)) SimpleEstimatePricing.pendingLabel(it) else EstimateDocumentFormatter.customerItem(it).lineSequence().first().removePrefix("• ")
        } ?: "Completa i campi per vedere la riga"
        itemError?.visibility = View.GONE
    }

    private fun commitItem() {
        val item = editing ?: return
        val name = if (item.priceListCode.isBlank()) editName.trim() else item.name
        if (name.isBlank()) { showItemError("Scrivi il nome del lavoro"); return }
        try { applyDraft(item) } catch (e: IllegalArgumentException) {
            showItemError(e.message ?: "Controlla i valori")
            return
        }
        item.name = name
        val index = record.items.indexOfFirst { it.ge360Id == item.ge360Id }
        if (index >= 0) record.items[index] = item else record.items.add(item)
        recalc()
        editing = null
        hideKeyboard()
        step = STEP_WORKS
        render()
    }

    private fun showItemError(message: String) {
        itemError?.apply {
            text = message
            visibility = View.VISIBLE
            announceForAccessibility(message)
        }
    }

    private fun confirmRemove() {
        val item = editing ?: return
        AlertDialog.Builder(this)
            .setTitle("Togliere il lavoro?")
            .setMessage("«${item.name}» non sarà più nel preventivo.")
            .setPositiveButton("Togli") { _, _ ->
                record.items.removeAll { it.ge360Id == item.ge360Id }
                recalc()
                editing = null
                step = STEP_WORKS
                render()
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun askDimensions(onResult: (Double) -> Unit) {
        val length = numberInput("Lunghezza in metri")
        val width = numberInput("Larghezza o altezza in metri")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), 0)
            addView(length, lp())
            addView(width, lp(top = GeSpace.SM))
        }
        AlertDialog.Builder(this)
            .setTitle("Calcola i metri quadri")
            .setView(box)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Usa") { _, _ ->
                val l = SimpleEstimatePricing.parseNumber(length.text.toString())
                val w = SimpleEstimatePricing.parseNumber(width.text.toString())
                if (l == null || w == null || l <= 0.0 || w <= 0.0) toast("Inserisci le due misure")
                else onResult(round(l * w * 100.0) / 100.0)
            }
            .show()
    }

    // ---------------------------------------------------------------------
    // Passaggio 3 · Riepilogo
    // ---------------------------------------------------------------------

    private fun renderSummary() {
        recalc()
        header("Riepilogo", subtitleText())
        stepsBar(STEP_SUMMARY)
        if (record.surveyId.isNotBlank()) body.addView(choiceCard("Rilievo collegato",
            record.surveyTitle, true) { openSurvey(true) }, lp(top = GeSpace.SM))
        val pending = SimpleEstimatePricing.pendingItems(record)
        if (pending.isNotEmpty()) {
            body.addView(card(fill = Ge360Brand.WarningSoft, stroke = Ge360Brand.Warning,
                onClick = { openItem(pending.first(), isNew = false) }) {
                addView(label(if (pending.size == 1) "1 lavoro da completare"
                    else "${pending.size} lavori da completare", GeType.H3, bold = true, color = Ge360Brand.Warning))
                addView(label("Il preventivo resta in bozza finché mancano quantità o prezzi. Tocca per completare.",
                    GeType.BODY_SM, color = Ge360Brand.Text), lp(top = GeSpace.XS))
            }, lp(top = GeSpace.MD))
        }

        body.addView(card {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label("Cliente e luogo", GeType.H3, bold = true, color = Ge360Brand.ForestDark),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(linkText("Modifica") { clientFromSummary = true; step = STEP_CLIENT; render() })
            })
            addView(label(record.clientName.ifBlank { "Cliente non indicato" }, GeType.BODY, bold = record.clientName.isNotBlank(),
                color = if (record.clientName.isBlank()) Ge360Brand.TextSecondary else Ge360Brand.Text), lp(top = GeSpace.XS))
            val place = EstimateParty.workPlace(record)
            addView(label(place.ifBlank { "Via e piano non indicati" }, GeType.BODY_SM,
                color = Ge360Brand.TextSecondary), lp(top = GeSpace.XS))
        }, lp(top = GeSpace.MD))

        body.addView(card {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label("Lavori (${record.items.size})", GeType.H3, bold = true, color = Ge360Brand.ForestDark),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(linkText("Modifica") { step = STEP_WORKS; render() })
            })
            if (record.items.isEmpty()) {
                addView(label("Nessun lavoro: tocca Modifica per sceglierli.", GeType.BODY_SM,
                    color = Ge360Brand.TextSecondary), lp(top = GeSpace.SM))
            }
            record.items.forEach { item ->
                addView(divider())
                addView(summaryRow(item))
            }
        }, lp(top = GeSpace.MD))

        body.addView(card {
            addView(optionRow("Validità", "${record.validityDays} giorni") { askValidity() })
            addView(divider())
            addView(optionRow("Sconto", discountText()) { askDiscount() })
            addView(divider())
            addView(optionRow("Stato", record.status) { askStatus() })
        }, lp(top = GeSpace.MD))

        body.addView(card(fill = Ge360Brand.Inverse, stroke = Ge360Brand.Inverse) {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label("Totale preventivo", GeType.H3, bold = true, color = Ge360Brand.OnInverse),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(label(SimpleEstimatePricing.money(record.finalTotal), GeType.TITLE, bold = true,
                    color = Ge360Brand.OnInverse))
            })
            if (pending.isNotEmpty()) addView(label("Senza i lavori ancora da completare", GeType.BODY_SM,
                color = Ge360Brand.OnInverse))
        }, lp(top = GeSpace.MD))

        body.addView(linkText("Apri nell'editor completo") { openInFullEditor() }, lp(top = GeSpace.SM))

        footer.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(secondary("Salva") { if (save()) { toast("Preventivo salvato"); render(scrollTop = false) } },
                LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(GeSpace.SM) })
            addView(primary("PDF e invio") { sendPdf() }, LinearLayout.LayoutParams(0, dp(52), 1f))
        })
    }

    private fun summaryRow(item: EstimateItem): View = LinearLayout(this).apply {
        val pending = SimpleEstimatePricing.isToDefine(item)
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(GeTouch.COMFORTABLE)
        isClickable = true
        isFocusable = true
        setOnClickListener { openItem(item, isNew = false) }
        val detail = if (pending) SimpleEstimatePricing.pendingLabel(item) else when (SimpleEstimatePricing.modeOf(item)) {
            SimplePriceMode.MEASURED -> "${SimpleEstimatePricing.quantity(item.quantity)} ${item.unit} × " +
                SimpleEstimatePricing.money(item.unitPrice)
            SimplePriceMode.MEASURED_TO_DEFINE -> "${SimpleEstimatePricing.quantity(item.quantity)} ${item.unit}"
            SimplePriceMode.LUMP_SUM -> "a corpo"
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(item.name, GeType.BODY, bold = true))
            addView(label(detail, GeType.BODY_SM, color = Ge360Brand.TextSecondary))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(label(if (pending) "da definire" else SimpleEstimatePricing.money(item.total), GeType.BODY,
            bold = true, color = if (pending) Ge360Brand.Warning else Ge360Brand.Text).apply {
            setPadding(dp(GeSpace.SM), 0, 0, 0)
        })
    }

    private fun discountText(): String = when (record.discountType) {
        "percent" -> SimpleEstimatePricing.inputText(record.discountValue, decimals = false).ifEmpty { "0" } + " %"
        "fixed" -> SimpleEstimatePricing.money(record.discountValue)
        else -> "Nessuno"
    }

    private fun askValidity() {
        askNumber("Validità in giorni", record.validityDays.toString()) { value ->
            val days = value.toInt()
            if (value % 1.0 != 0.0 || days !in 1..365) toast("Scegli da 1 a 365 giorni")
            else { record.validityDays = days; render(scrollTop = false) }
        }
    }

    private fun askDiscount() {
        val options = arrayOf("Nessuno sconto", "Sconto in percentuale", "Sconto in euro")
        AlertDialog.Builder(this)
            .setTitle("Sconto")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        record.discountType = "none"
                        record.discountValue = 0.0
                        render(scrollTop = false)
                    }
                    1 -> askNumber("Sconto in %", if (record.discountType == "percent")
                        SimpleEstimatePricing.inputText(record.discountValue, false) else "") { value ->
                        if (value <= 0.0 || value > 100.0) toast("Lo sconto va da 0 a 100 %")
                        else {
                            record.discountType = "percent"
                            record.discountValue = value
                            render(scrollTop = false)
                        }
                    }
                    else -> askNumber("Sconto in €", if (record.discountType == "fixed")
                        SimpleEstimatePricing.inputText(record.discountValue, true) else "") { value ->
                        if (value <= 0.0 || value > record.subtotal) toast("Lo sconto non può superare il totale dei lavori")
                        else {
                            record.discountType = "fixed"
                            record.discountValue = value
                            render(scrollTop = false)
                        }
                    }
                }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun askStatus() {
        val options = listOf(EstimateStatuses.DRAFT, EstimateStatuses.REVIEW, EstimateStatuses.READY,
            EstimateStatuses.SENT, EstimateStatuses.REJECTED)
        AlertDialog.Builder(this)
            .setTitle("Stato del preventivo")
            .setSingleChoiceItems(options.toTypedArray(), options.indexOf(record.status)) { dialog, which ->
                val status = options[which]
                if (!SimpleEstimatePricing.mayUseStatus(record, status)) {
                    toast("Completa prima quantità e prezzi mancanti")
                } else {
                    record.status = status
                    dialog.dismiss()
                    render(scrollTop = false)
                }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    private fun sendPdf() {
        val pending = SimpleEstimatePricing.pendingItems(record)
        if (pending.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Lavorazioni da completare")
                .setMessage("Prima di inviare completa queste voci: " + pending.joinToString(", ") { it.name } + ".")
                .setPositiveButton("Completa ora") { _, _ -> openItem(pending.first(), isNew = false) }
                .setNegativeButton("Annulla", null)
                .show()
            return
        }
        if (record.items.isEmpty()) { toast("Aggiungi almeno un lavoro"); return }
        // Chi prepara il PDF per inviarlo ha finito la bozza: senza questo il PDF uscirebbe con la scritta BOZZA.
        if (record.status in SimpleEstimatePricing.OPEN_STATES) record.status = EstimateStatuses.READY
        if (!save()) return
        openFullEditor(record.ge360Id, pdf = true)
        finish()
    }

    private fun openInFullEditor() {
        if (record.id == 0L || hasEdits()) {
            if (!save()) return
        }
        openFullEditor(record.ge360Id, pdf = false)
        finish()
    }

    private fun openFullEditor(id: String, pdf: Boolean) {
        startActivity(Intent(this, EstimatesActivity::class.java)
            .putExtra(EstimatesActivity.EXTRA_ESTIMATE_ID, id)
            .putExtra(EstimatesActivity.EXTRA_OPEN_PDF, pdf))
    }

    // ---------------------------------------------------------------------
    // Salvataggio
    // ---------------------------------------------------------------------

    private fun recalc() {
        runCatching { recalculateEstimate(record) }
    }

    private fun snapshot(): String =
        EstimateJsonCodec.recordToJson(record).apply { remove("updatedAt") }.toString()

    private fun markSaved() {
        recalc()
        savedSnapshot = snapshot()
    }

    private fun hasEdits(): Boolean {
        recalc()
        return snapshot() != savedSnapshot
    }

    private fun save(): Boolean {
        recalc()
        EstimateParty.syncClientName(record, clearWhenEmpty = true)
        return runCatching { store.save(record) }
            .onSuccess { id ->
                store.get(id)?.let { record = it }
                markSaved()
            }
            .onFailure { toast(it.message ?: "Salvataggio non riuscito") }
            .isSuccess
    }

    // ---------------------------------------------------------------------
    // Piccoli componenti
    // ---------------------------------------------------------------------

    private fun header(title: String, subtitle: String) {
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("‹", 30f, bold = true, color = Ge360Brand.ForestDark).apply {
                gravity = Gravity.CENTER
                contentDescription = "Indietro"
                isClickable = true
                isFocusable = true
                setOnClickListener { goBack() }
            }, LinearLayout.LayoutParams(dp(GeTouch.MINIMUM), dp(GeTouch.MINIMUM)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("GE360  /  PREVENTIVI", GeType.CAPTION, true, Ge360Brand.Accent))
                addView(label(title, GeType.DISPLAY, bold = true, color = Ge360Brand.ForestDark))
                if (subtitle.isNotBlank()) addView(label(subtitle, GeType.BODY_SM, color = Ge360Brand.TextSecondary)
                    .apply { maxLines = 2 })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(GeSpace.XS) })
        })
    }

    private fun subtitleText(): String =
        listOf(record.clientName, record.jobsiteCode).filter { it.isNotBlank() }.joinToString(" · ")

    private fun stepsBar(current: Int) {
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        STEP_NAMES.forEachIndexed { index, name ->
            val done = index < current
            val active = index == current
            val color = when {
                done -> Ge360Brand.Success
                active -> Ge360Brand.PrimaryDark
                else -> Ge360Brand.TextSecondary
            }
            val text = "${index + 1} · $name" + (if (done) " ✓" else "")
            bar.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
                contentDescription = "Passaggio ${index + 1} di ${STEP_NAMES.size}, $name" +
                    (if (done) ", fatto" else if (active) ", in corso" else "")
                addView(View(context).apply {
                    background = brandRounded(fill = if (done || active) color else Ge360Brand.Border,
                        stroke = Ge360Brand.Border, radiusDp = 2, strokeDp = 0)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)))
                addView(label(text, GeType.CAPTION, bold = done || active, color = color).apply {
                    setPadding(0, dp(GeSpace.XS), 0, 0)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index < STEP_NAMES.lastIndex) marginEnd = dp(6)
            })
        }
        body.addView(bar, lp(top = GeSpace.SM))
    }

    private fun label(value: String, size: Float = GeType.BODY, bold: Boolean = false,
                      color: Int = Ge360Brand.Text): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun sectionTitle(value: String): TextView =
        label(value, GeType.H3, bold = true, color = Ge360Brand.ForestDark)

    private fun fieldLabel(value: String): TextView =
        label(value, GeType.BODY_SM, bold = true, color = Ge360Brand.TextSecondary)

    private fun lp(top: Int = 0, height: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height).apply { topMargin = dp(top) }

    private fun primary(value: String, action: () -> Unit): MaterialButton =
        gePrimaryButton(value, action).apply { textSize = GeType.H3 }

    private fun secondary(value: String, action: () -> Unit): MaterialButton =
        geSecondaryButton(value, action)

    private fun divider(): View = View(this).apply {
        setBackgroundColor(Ge360Brand.Border)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(GeSpace.SM)
            bottomMargin = dp(GeSpace.SM)
        }
    }

    private fun linkText(value: String, action: () -> Unit): TextView =
        label(value, GeType.BODY, bold = true, color = Ge360Brand.Accent).apply {
            minHeight = dp(GeTouch.MINIMUM)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(GeSpace.SM), 0, dp(GeSpace.SM), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun card(fill: Int = Ge360Brand.Surface, stroke: Int = Ge360Brand.Border,
                     onClick: (() -> Unit)? = null, content: LinearLayout.() -> Unit): MaterialCardView =
        MaterialCardView(this).apply {
            applyGe360Card(fill = fill, stroke = stroke, radiusDp = GeRadius.CARD)
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                setOnClickListener { onClick() }
            }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.MD))
                content()
            })
        }

    private fun choiceCard(title: String, detail: String, filled: Boolean, onClick: () -> Unit): View =
        card(onClick = onClick) {
            minimumHeight = dp(GeTouch.COMFORTABLE)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(title, GeType.H3, bold = filled,
                        color = if (filled) Ge360Brand.Text else Ge360Brand.TextSecondary))
                    addView(label(detail, GeType.BODY_SM, color = Ge360Brand.TextSecondary))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(label("›", 24f, bold = true, color = Ge360Brand.Accent).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                })
            })
        }

    private fun workRow(title: String, detail: String, selected: Boolean, warning: Boolean, action: String,
                        onClick: () -> Unit): View = MaterialCardView(this).apply {
        applyGe360Card(fill = Ge360Brand.Surface, stroke = if (selected) Ge360Brand.PrimaryDark else Ge360Brand.Border,
            radiusDp = GeRadius.CONTROL)
        strokeWidth = dp(if (selected) 2 else 1)
        isClickable = true
        isFocusable = true
        contentDescription = "$title. $detail. $action"
        setOnClickListener { onClick() }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(GeTouch.COMFORTABLE)
            setPadding(dp(14), dp(10), dp(12), dp(10))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, GeType.H3, bold = true))
                addView(label(detail, GeType.BODY_SM, bold = selected, color = when {
                    warning -> Ge360Brand.Warning
                    selected -> Ge360Brand.Accent
                    else -> Ge360Brand.TextSecondary
                }))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(label(if (selected) "✓" else "+", 18f, bold = true,
                color = if (selected) Ge360Brand.OnPrimary else Ge360Brand.PrimaryDark).apply {
                gravity = Gravity.CENTER
                background = brandRounded(fill = if (selected) Ge360Brand.PrimaryDark else Ge360Brand.Surface,
                    stroke = Ge360Brand.PrimaryDark, radiusDp = 16, strokeDp = 2)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(10) })
        })
    }

    private fun modeOption(title: String, detail: String, selected: Boolean, onClick: () -> Unit): View =
        MaterialCardView(this).apply {
            applyGe360Card(fill = if (selected) Ge360Brand.PrimarySoft else Ge360Brand.Surface,
                stroke = if (selected) Ge360Brand.PrimaryDark else Ge360Brand.Border, radiusDp = GeRadius.CONTROL)
            strokeWidth = dp(if (selected) 2 else 1)
            isClickable = true
            isFocusable = true
            isSelected = selected
            contentDescription = (if (selected) "Scelto: " else "") + "$title. $detail"
            setOnClickListener { onClick() }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(GeTouch.COMFORTABLE)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                addView(View(context).apply {
                    background = brandRounded(fill = if (selected) Ge360Brand.PrimaryDark else Ge360Brand.Surface,
                        stroke = if (selected) Ge360Brand.PrimaryDark else Ge360Brand.BorderStrong,
                        radiusDp = 11, strokeDp = 2)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(dp(22), dp(22)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(label(title, GeType.H3, bold = true))
                    addView(label(detail, GeType.BODY_SM, color = Ge360Brand.TextSecondary))
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(GeSpace.MD) })
            })
        }

    private fun optionRow(title: String, value: String, onClick: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(GeTouch.MINIMUM)
        isClickable = true
        isFocusable = true
        contentDescription = "$title: $value. Tocca per cambiare"
        setOnClickListener { onClick() }
        addView(label(title, GeType.BODY), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(label("$value  ›", GeType.BODY, color = Ge360Brand.TextSecondary))
    }

    private fun numberInput(hint: String, value: String = "") = geInput(
        hint = hint,
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
        initial = value
    )

    private fun numberRow(value: String, suffix: String, onChange: (String) -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(numberInput("0", value).apply {
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            doAfterTextChanged { onChange(it?.toString().orEmpty()) }
        }, LinearLayout.LayoutParams(0, dp(56), 1f))
        addView(label(suffix, GeType.H3, bold = true, color = Ge360Brand.TextSecondary).apply {
            setPadding(dp(GeSpace.MD), 0, 0, 0)
        })
    }

    private fun askNumber(title: String, initial: String, onValue: (Double) -> Unit) {
        val input = numberInput(title, initial)
        val box = LinearLayout(this).apply {
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Annulla", null)
            .setPositiveButton("OK") { _, _ ->
                val value = SimpleEstimatePricing.parseNumber(input.text.toString())
                if (value == null) toast("Numero non valido") else onValue(value)
            }
            .show()
    }

    private fun pickFromList(title: String, options: List<Choice>, onPick: (Choice) -> Unit) {
        val listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, options.toMutableList())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), 0)
        }
        if (options.size > 8) box.addView(geSearchInput("Cerca").apply {
            doAfterTextChanged { listAdapter.filter.filter(it) }
        })
        val list = ListView(this)
        list.adapter = listAdapter
        box.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            if (options.size > 6) dp(360) else ViewGroup.LayoutParams.WRAP_CONTENT))
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Annulla", null)
            .create()
        list.setOnItemClickListener { _, _, position, _ ->
            listAdapter.getItem(position)?.let { choice ->
                dialog.dismiss()
                onPick(choice)
            }
        }
        dialog.show()
    }

    private fun hideKeyboard() {
        val focus = currentFocus ?: return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(focus.windowToken, 0)
        focus.clearFocus()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_ESTIMATE_ID = "ge360_simple_estimate_id"

        private const val STEP_CLIENT = 0
        private const val STEP_WORKS = 1
        private const val STEP_SUMMARY = 2
        private const val STEP_ITEM = 3
        private const val ALL_GROUPS = "Tutti"
        private val STEP_NAMES = listOf("Cliente", "Lavori", "Riepilogo")

        private const val STATE_RECORD = "simple_estimate_record"
        private const val STATE_RECORD_ID = "simple_estimate_record_id"
        private const val STATE_SAVED = "simple_estimate_saved"
        private const val STATE_STEP = "simple_estimate_step"
        private const val STATE_START_STEP = "simple_estimate_start_step"
        private const val STATE_GROUP = "simple_estimate_group"
        private const val STATE_QUERY = "simple_estimate_query"
        private const val STATE_EDITING = "simple_estimate_editing"
        private const val STATE_EDITING_NEW = "simple_estimate_editing_new"
        private const val STATE_EDIT_MODE = "simple_estimate_edit_mode"
        private const val STATE_EDIT_UNIT = "simple_estimate_edit_unit"
        private const val STATE_EDIT_QTY = "simple_estimate_edit_qty"
        private const val STATE_EDIT_RATE = "simple_estimate_edit_rate"
        private const val STATE_EDIT_LUMP = "simple_estimate_edit_lump"
        private const val STATE_EDIT_NAME = "simple_estimate_edit_name"
        private const val STATE_CLIENT_FROM_SUMMARY = "simple_estimate_client_from_summary"

        /** Nuovo preventivo (facoltativamente da un cantiere) o modifica di uno esistente. */
        fun newIntent(context: Context, estimateId: String = "", jobsiteId: String = ""): Intent =
            Intent(context, SimpleEstimateActivity::class.java).apply {
                if (estimateId.isNotBlank()) putExtra(EXTRA_ESTIMATE_ID, estimateId)
                if (jobsiteId.isNotBlank()) putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsiteId)
            }
    }
}
