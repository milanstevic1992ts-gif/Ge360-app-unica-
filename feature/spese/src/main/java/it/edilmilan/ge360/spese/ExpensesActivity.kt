package it.edilmilan.ge360.spese

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.economy.ExpenseInbox
import it.edilmilan.ge360.core.common.economy.MoneyInput
import it.edilmilan.ge360.core.common.ui.*
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Daily register of company and personal money.
 *
 * Personal and company expenses are typed here in a few taps; purchase documents arrive from the
 * archive, collaborators' payments from Collaboratori. One month at a time, day by day.
 */
class ExpensesActivity : BaseGeActivity() {

    private lateinit var store: FinanceStore
    private lateinit var jobsiteStore: JobsiteStore
    private lateinit var searchInput: EditText
    private lateinit var monthButton: MaterialButton
    private lateinit var nextMonth: MaterialButton
    private lateinit var summary: LinearLayout
    private val adapter = Rows()
    private val loader = GeReadLoader<Screen>()

    private var siteScope = ""
    private var siteLabel = ""
    private var activeFilter = FinanceStore.FILTER_ALL
    /** Null shows every month. */
    private var month: YearMonth? = YearMonth.now()
    private var showCategories = false
    private var pendingImportReplace = false
    private var screen: Screen? = null

    /** Everything the screen needs, read in background. */
    private data class Screen(
        val rows: List<FinanceRecord>, val totals: MonthFinanceSummary,
        val spentByDay: Map<String, Long>, val categories: List<ExpenseOverview.CategoryTotal>,
        val documents: Int, val uncertain: Int, val everyMonth: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FinanceStore(this).managed()
        jobsiteStore = JobsiteStore(this).managed()
        siteScope = savedInstanceState?.getString("expense_site_scope") ?: intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        activeFilter = savedInstanceState?.getString("expense_filter")?.takeIf { it in FinanceStore.FILTERS } ?: FinanceStore.FILTER_ALL
        showCategories = savedInstanceState?.getBoolean("expense_categories") ?: false
        if (savedInstanceState != null) month = savedInstanceState.getString("expense_month").orEmpty()
            .let { saved -> runCatching { YearMonth.parse(saved) }.getOrNull() }
        if (siteScope.isNotBlank()) {
            val job = jobsiteStore.getByGe360Id(siteScope)
            if (job == null) { toast("Cantiere non disponibile"); finish(); return }
            siteLabel = job.displayTitle()
            // From a jobsite its whole history is what matters, not the current month.
            if (savedInstanceState == null) month = null
        }
        setContentView(buildScreen(savedInstanceState?.getString("expense_query").orEmpty()))
        if (savedInstanceState != null) return

        FireflyFinanceSync.syncOpening(this) { runOnUiThread { if (geIsAlive()) reload() } }
        // Arrivo diretto da "Oggi": apre subito il form, cosi' segnare una
        // spesa e' un tocco invece di tre.
        if (intent.getBooleanExtra(EXTRA_NEW_EXPENSE, false))
            newMovement(if (intent.getBooleanExtra(EXTRA_AS_INCOME, false)) FinanceType.INCOME else FinanceType.EXPENSE, FinanceScope.BUSINESS)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("expense_site_scope", siteScope)
        outState.putString("expense_filter", activeFilter)
        outState.putString("expense_month", month?.toString().orEmpty())
        outState.putBoolean("expense_categories", showCategories)
        outState.putString("expense_query", if (::searchInput.isInitialized) searchInput.text.toString() else "")
        super.onSaveInstanceState(outState)
    }

    override fun onResume() { super.onResume(); reload() }
    override fun onDestroy() { loader.cancel(); super.onDestroy() }

    // ---- Screen -----------------------------------------------------------

    private fun buildScreen(query: String): View = geScreen().apply {
        addView(buildScreenHeaderWithSubtitle(this@ExpensesActivity, "Spese", "Aziendali e personali, giorno per giorno",
            onBack = { finish() }, trailingLabel = "Dati", onTrailingClick = { showDataMenu() }))

        monthButton = geSecondaryButton("") { chooseMonth() }
        nextMonth = geSecondaryButton("›") { changeMonth((month ?: YearMonth.now()).plusMonths(1)) }
        nextMonth.contentDescription = "Mese successivo"
        val previous = geSecondaryButton("‹") { changeMonth((month ?: YearMonth.now().plusMonths(1)).minusMonths(1)) }
        previous.contentDescription = "Mese precedente"
        addView(LinearLayout(this@ExpensesActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            listOf(previous, nextMonth).forEach { it.minWidth = 0; it.minimumWidth = 0 }
            addView(previous, LinearLayout.LayoutParams(dp(56), -2))
            addView(monthButton, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(GeSpace.SM); marginEnd = dp(GeSpace.SM) })
            addView(nextMonth, LinearLayout.LayoutParams(dp(56), -2))
        })
        searchInput = geSearchInput("Cerca nota, categoria, importo o data…").apply { setText(query) }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = reload(debounced = true)
            override fun afterTextChanged(s: Editable?) = Unit
        })
        addView(searchInput)
        summary = LinearLayout(this@ExpensesActivity).apply { orientation = LinearLayout.VERTICAL }
        // The summary scrolls away with the list: on a small phone the movements keep the whole screen.
        addView(RecyclerView(this@ExpensesActivity).apply {
            layoutManager = LinearLayoutManager(this@ExpensesActivity)
            itemAnimator = null
            clipToPadding = false
            setPadding(0, dp(GeSpace.SM), 0, dp(GeSpace.LG))
            adapter = this@ExpensesActivity.adapter
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(geCompactRow(
            gePrimaryButton("+ Aziendale") { newMovement(FinanceType.EXPENSE, FinanceScope.BUSINESS) },
            gePrimaryButton("+ Personale") { newMovement(FinanceType.EXPENSE, FinanceScope.PRIVATE) }))
        addView(geCompactRow(
            geSecondaryButton("Scansiona") { scanExpense() },
            geSecondaryButton("+ Entrata") { newMovement(FinanceType.INCOME, FinanceScope.BUSINESS) }))
    }

    private fun changeMonth(value: YearMonth?) { month = value; reload() }

    private fun chooseMonth() {
        val current = YearMonth.now()
        val months = (0L until 36L).map { current.minusMonths(it) }
        geSearchChoice("Scegli il mese", listOf("Tutti i mesi") + months.map { monthLabel(it) },
            if (month == null) 0 else months.indexOf(month) + 1, fixedCount = 1) { index -> changeMonth(months.getOrNull(index - 1)) }
    }

    private fun setFilter(filter: String) { activeFilter = filter; reload() }

    /** Keeps what is on screen until the new data is ready: no flicker and no lost position. */
    private fun reload(debounced: Boolean = false) {
        if (!::summary.isInitialized) return
        monthButton.text = month?.let { monthLabel(it) } ?: "Tutti i mesi"
        nextMonth.isEnabled = month != null
        val query = searchInput.text.toString()
        val filter = activeFilter
        val scope = siteScope
        val period = month?.toString().orEmpty()
        val app = applicationContext
        if (screen == null) adapter.submit(null, "Caricamento movimenti…")
        loader.submit(delayMs = if (debounced) 220 else 0, work = {
            FinanceStore(app).use { reader ->
                // A search looks everywhere: what you look for is rarely in the month on screen.
                val rows = reader.search(query, filter, scope, if (query.isBlank()) period else "")
                Screen(rows, reader.monthSummary(period, scope), ExpenseOverview.spentByDay(rows), ExpenseOverview.byCategory(rows),
                    ExpenseInbox.count(app), reader.uncertainCount(), query.isNotBlank() || period.isBlank())
            }
        }) { outcome ->
            if (geIsAlive()) outcome.onSuccess { screen = it; render(it) }.onFailure { error ->
                screen = null
                summary.removeAllViews()
                summary.addView(geEmptyState("Dati non leggibili", "Non riesco a leggere l'archivio. Nessun dato è stato modificato.\n" +
                    error.message.orEmpty().take(140), "Riprova") { reload() })
                adapter.submit(null, "")
            }
        }
    }

    private fun render(data: Screen) {
        summary.removeAllViews()
        val totals = data.totals
        if (siteScope.isNotBlank()) summary.addView(geSecondaryButton("Cantiere: $siteLabel · mostra tutto") { setSite(null) }, spaced())
        summary.addView(geStatTile("Uscite", Ge360Brand.Danger, { setFilter("Uscite") }) { value, detail ->
            value.text = euro(totals.expense)
            detail.text = "Entrate ${euro(totals.income)} · Saldo ${euro(totals.balance)}"
        })
        summary.addView(geStatRow(
            geStatTile("Aziendali", Ge360Brand.Accent, { setFilter("Uscite azienda") }) { value, detail ->
                value.text = euro(totals.businessExpense); detail.text = "Entrate ${euro(totals.businessIncome)}"
            },
            geStatTile("Personali", Ge360Brand.TechnicalBlue, { setFilter("Uscite private") }) { value, detail ->
                value.text = euro(totals.privateExpense); detail.text = "Entrate ${euro(totals.privateIncome)}"
            }), spaced())
        if (data.documents > 0) summary.addView(gePrimaryButton(
            if (data.documents == 1) "1 documento da completare" else "${data.documents} documenti da completare") { openDocuments() }, spaced())
        if (data.uncertain > 0) summary.addView(geSecondaryButton(
            "Firefly: ${data.uncertain} da verificare") { explainUncertain(data.uncertain) }, spaced())
        summary.addView(geCompactRow(
            geSecondaryButton(filterLabel(activeFilter) + " ▾") {
                geSearchChoice("Quali movimenti?", FinanceStore.FILTERS.map { filterLabel(it) }, FinanceStore.FILTERS.indexOf(activeFilter)) {
                    setFilter(FinanceStore.FILTERS[it])
                }
            },
            geSecondaryButton(if (siteScope.isBlank()) "Cantiere ▾" else "Cambia cantiere") { chooseSite() }))
        if (data.categories.isNotEmpty()) {
            summary.addView(geSecondaryButton(if (showCategories) "Nascondi categorie" else "Dove vanno i soldi") {
                showCategories = !showCategories
                render(data)
            }, spaced())
            if (showCategories) summary.addView(geSectionCard { box ->
                data.categories.forEach { item ->
                    box.addView(geSignatureText(item.category + " · " + money(item.cents) + if (item.count == 1) "" else " (${item.count})", GeType.BODY, true).apply {
                        minimumHeight = dp(GeTouch.COMFORTABLE)
                        gravity = Gravity.CENTER_VERTICAL
                        setOnClickListener { searchInput.setText(item.category) }
                    })
                }
            }, spaced())
        }
        val count = if (data.rows.size == 1) "1 movimento" else "${data.rows.size} movimenti"
        summary.addView(geSignatureText(count + (if (activeFilter == FinanceStore.FILTER_ALL) "" else " · " + filterLabel(activeFilter)) +
            if (data.everyMonth) " · tutti i mesi" else "", GeType.CAPTION), spaced())
        adapter.submit(data, when {
            data.rows.isNotEmpty() -> ""
            searchInput.text.isNotBlank() -> "Nessun risultato per questa ricerca."
            else -> "Nessun movimento in questo periodo. Tocca + Aziendale o + Personale per segnare una spesa."
        })
    }

    private fun setSite(job: JobsiteRecord?) {
        siteScope = job?.ge360Id.orEmpty()
        siteLabel = job?.displayTitle().orEmpty()
        activeFilter = FinanceStore.FILTER_ALL
        month = if (job == null) YearMonth.now() else null
        reload()
    }

    private fun chooseSite() {
        geLoad({ jobsiteStore.list() }) { outcome ->
            outcome.onSuccess { sites ->
                geSearchChoice("Filtra per cantiere", listOf("Tutti i movimenti") + sites.map { it.code + " · " + it.displayTitle() },
                    sites.indexOfFirst { it.ge360Id == siteScope } + 1, fixedCount = 1) { index -> setSite(sites.getOrNull(index - 1)) }
            }.onFailure { toast("Archivio cantieri non disponibile") }
        }
    }

    private fun scanExpense() {
        val launch = Intent(Ge360Contracts.ACTION_SCAN_EXPENSE).setPackage(packageName)
        if (siteScope.isNotBlank()) launch.putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, siteScope)
        runCatching { startActivity(launch) }.onFailure { toast("Scanner non disponibile") }
    }

    private fun openDocuments() {
        runCatching { startActivity(Intent(Ge360Contracts.ACTION_DOCUMENT_EXPENSES).setPackage(packageName)) }
            .onFailure { toast("Documenti non disponibili") }
    }

    // ---- List -------------------------------------------------------------

    private class RowHolder(val root: LinearLayout, val day: TextView, val card: MaterialCardView,
                            val title: TextView, val amount: TextView, val meta: TextView) : RecyclerView.ViewHolder(root)
    private class SummaryHolder(val frame: FrameLayout) : RecyclerView.ViewHolder(frame)
    private class MessageHolder(val text: TextView) : RecyclerView.ViewHolder(text)

    /** Position 0 is the summary, then the movements or one line of explanation. */
    private inner class Rows : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<FinanceRecord> = emptyList()
        private var spent: Map<String, Long> = emptyMap()
        private var message = ""

        fun submit(data: Screen?, text: String) {
            items = data?.rows.orEmpty()
            spent = data?.spentByDay.orEmpty()
            message = text
            notifyDataSetChanged()
        }

        override fun getItemCount() = 1 + if (items.isEmpty()) 1 else items.size
        override fun getItemViewType(position: Int) = when { position == 0 -> 0; items.isEmpty() -> 1; else -> 2 }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val context = this@ExpensesActivity
            val wide = RecyclerView.LayoutParams(-1, -2)
            if (viewType == 0) return SummaryHolder(FrameLayout(context).apply { layoutParams = wide })
            if (viewType == 1) return MessageHolder(geSignatureText("", GeType.BODY).apply {
                setPadding(dp(GeSpace.SM), dp(GeSpace.XL), dp(GeSpace.SM), 0)
                layoutParams = wide
            })
            val day = geSectionLabel("")
            val title = geSignatureText("", GeType.H3, true).apply { maxLines = 2 }
            val amount = geSignatureText("", GeType.H3, true)
            val meta = geSignatureText("", GeType.BODY_SM)
            val card = geSectionCard { box ->
                box.addView(LinearLayout(context).apply {
                    addView(title, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(amount, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(GeSpace.SM) })
                })
                box.addView(meta)
            }
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = wide
                addView(day)
                addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.XS); bottomMargin = dp(GeSpace.XS) })
            }
            return RowHolder(root, day, card, title, amount, meta)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder) {
                is SummaryHolder -> if (summary.parent !== holder.frame) {
                    (summary.parent as? ViewGroup)?.removeView(summary)
                    holder.frame.addView(summary, FrameLayout.LayoutParams(-1, -2))
                }
                is MessageHolder -> holder.text.text = message
                is RowHolder -> bind(holder, position - 1)
            }
        }

        private fun bind(view: RowHolder, index: Int) {
            val record = items[index]
            val firstOfDay = index == 0 || items[index - 1].date != record.date
            view.day.visibility = if (firstOfDay) View.VISIBLE else View.GONE
            if (firstOfDay) view.day.text = dayLabel(record.date) + (spent[record.date]?.let { " · uscite " + money(it) } ?: "")
            val income = record.type == FinanceType.INCOME
            view.title.text = record.category
            view.amount.text = (if (income) "+" else "−") + euro(record.amount)
            view.amount.setTextColor(if (income) Ge360Brand.Success else Ge360Brand.Text)
            val firefly = when (record.fireflyStatus) {
                FireflySyncStatus.UNCERTAIN -> "Firefly da verificare"
                FireflySyncStatus.ERROR -> if (FireflyFinanceSync.enabled(this@ExpensesActivity)) "Firefly: errore" else ""
                else -> ""
            }
            view.meta.text = listOf(
                ExpenseOverview.readableNote(record.note),
                listOf(if (record.scope == FinanceScope.BUSINESS) "Aziendale" else "Personale",
                    listOf(record.jobsiteCode, record.jobsiteTitle).filter { it.isNotBlank() }.joinToString(" "),
                    if (InvoicePaymentLink.hasMarker(record.note)) "Fattura collegata" else "", firefly)
                    .filter { it.isNotBlank() }.joinToString(" · ")
            ).filter { it.isNotBlank() }.joinToString("\n")
            view.card.setOnClickListener { open(record) }
        }
    }

    /** Some movements belong to another section: say where to correct them instead of failing on save. */
    private fun open(record: FinanceRecord) {
        when {
            record.fireflyStatus == FireflySyncStatus.UNCERTAIN -> resolveUncertain(record)
            store.managedElsewhere(record) -> MaterialAlertDialogBuilder(this)
                .setTitle(record.category + " · " + euro(record.amount))
                .setMessage(ExpenseOverview.readableNote(record.note) +
                    "\n\nÈ un pagamento registrato in Collaboratori: si corregge o si annulla da lì, così i conti restano uguali.")
                .setNegativeButton("Chiudi", null)
                .setNeutralButton("Storico") { _, _ -> showAuditHistory(record) }
                .setPositiveButton("Apri Collaboratori") { _, _ ->
                    runCatching { startActivity(Intent().setClassName(packageName, COLLABORATORS_SCREEN)) }
                        .onFailure { toast("Sezione non disponibile") }
                }.show()
            else -> showEditor(record)
        }
    }

    // ---- Form -------------------------------------------------------------

    private fun newMovement(type: FinanceType, scope: FinanceScope, date: LocalDate = LocalDate.now()) {
        // With a jobsite on screen a company movement belongs to it; a personal one never does.
        val job = if (siteScope.isBlank() || scope == FinanceScope.PRIVATE) null else jobsiteStore.getByGe360Id(siteScope)
        showEditor(FinanceRecord(date = date.toString(), type = type, scope = scope, jobsiteId = job?.ge360Id.orEmpty(),
            jobsiteCode = job?.code.orEmpty(), jobsiteTitle = job?.displayTitle().orEmpty()))
    }

    private fun categoriesFor(type: FinanceType, scope: FinanceScope): List<String> = when {
        type == FinanceType.EXPENSE && scope == FinanceScope.BUSINESS -> FinanceStore.BUSINESS_EXPENSE_CATEGORIES
        type == FinanceType.EXPENSE -> FinanceStore.PRIVATE_EXPENSE_CATEGORIES
        scope == FinanceScope.BUSINESS -> FinanceStore.BUSINESS_INCOME_CATEGORIES
        else -> FinanceStore.PRIVATE_INCOME_CATEGORIES
    }

    private fun showEditor(source: FinanceRecord) {
        val existing = source.id > 0
        val invoiceLinked = InvoicePaymentLink.hasMarker(source.note)
        val collaborator = ExpenseOverview.collaboratorPayment(source.ge360Id)
        // Amount, date and jobsite of an invoice payment are checked against the invoice.
        val locked = invoiceLinked || collaborator
        var type = source.type
        var scope = source.scope
        var date = runCatching { LocalDate.parse(source.date) }.getOrDefault(LocalDate.now())
        var jobId = source.jobsiteId
        val jobsites = runCatching { jobsiteStore.list() }.getOrElse { toast("Archivio cantieri non disponibile"); return }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), dp(GeSpace.SM))
        }
        val amount = geMoneyInput(source.amount.takeIf { it > 0 }?.let { EconomicEngine.cents(it) }).apply { textSize = GeType.TITLE }
        val preview = geSignatureText("", GeType.BODY_SM)
        fun refreshPreview() {
            val value = MoneyInput.cents(amount.text.toString())
            preview.text = if (value == null || value <= 0) "Scrivi l'importo, per esempio 25 oppure 1.250,50" else "Importo: " + money(value)
        }
        watch(amount) { refreshPreview() }
        refreshPreview()

        val category = Spinner(this)
        var categoryTouched = existing
        val note = geInput(hint = "Es. spesa supermercato, piastrelle, gasolio", singleLine = false,
            initial = ExpenseOverview.readableNote(source.note)).apply { minLines = 2 }
        fun categories(): List<String> = categoriesFor(type, scope).let { standard ->
            // A category coming from a scan or an old backup must survive a simple correction.
            if (type == source.type && scope == source.scope && source.category.isNotBlank() && source.category !in standard) listOf(source.category) + standard
            else standard
        }
        fun showCategories(preferred: String) {
            val values = categories()
            category.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, values)
            category.setSelection(values.indexOf(preferred).takeIf { it >= 0 } ?: values.indexOf("Altro").coerceAtLeast(0))
        }
        showCategories(source.category)
        category.setOnTouchListener { _, _ -> categoryTouched = true; false }
        watch(note) {
            val suggestion = if (categoryTouched) null else SmartExpenseEntry.suggestedCategory(note.text.toString(), categories())
            if (suggestion != null) category.setSelection(categories().indexOf(suggestion))
        }

        val jobButton = geSecondaryButton("") {}
        fun showJob() {
            jobButton.text = "Cantiere: " + (jobsites.firstOrNull { it.ge360Id == jobId }?.displayTitle()
                ?: if (jobId.isBlank()) "nessuno" else source.jobsiteTitle.ifBlank { "archiviato" })
            jobButton.visibility = if (scope == FinanceScope.BUSINESS && !invoiceLinked) View.VISIBLE else View.GONE
        }
        showJob()
        jobButton.setOnClickListener {
            geLoad({ SmartExpenseEntry.recentSites(store.search("", "Azienda").map { it.jobsiteId },
                jobsites.filter { it.status != JobsiteStore.STATUS_ARCHIVED }.map { it.ge360Id }.toSet()) }) { outcome ->
                val recent = outcome.getOrDefault(emptyList())
                val ordered = jobsites.sortedBy { recent.indexOf(it.ge360Id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
                geSearchChoice("Scegli cantiere", listOf("Nessun cantiere") + ordered.map {
                    (if (it.ge360Id in recent) "Recente · " else "") + it.code + " · " + it.displayTitle()
                }, ordered.indexOfFirst { it.ge360Id == jobId } + 1, fixedCount = 1) { index ->
                    jobId = ordered.getOrNull(index - 1)?.ge360Id.orEmpty()
                    showJob()
                }
            }
        }

        if (!locked) {
            content.addView(geFilterRow(listOf("Aziendale", "Personale"), if (scope == FinanceScope.BUSINESS) "Aziendale" else "Personale") { choice ->
                scope = if (choice == "Aziendale") FinanceScope.BUSINESS else FinanceScope.PRIVATE
                showCategories(category.selectedItem?.toString().orEmpty())
                showJob()
            })
            content.addView(geFilterRow(listOf("Uscita", "Entrata"), if (type == FinanceType.INCOME) "Entrata" else "Uscita") { choice ->
                type = if (choice == "Entrata") FinanceType.INCOME else FinanceType.EXPENSE
                showCategories(category.selectedItem?.toString().orEmpty())
            })
        } else content.addView(geSignatureText(if (invoiceLinked)
            "Pagamento collegato a una fattura. Per cambiare importo, data o cantiere scollegalo prima dalla scheda fattura."
            else "Pagamento di un collaboratore: qui puoi cambiare importo, data e cantiere.", GeType.BODY_SM, true))
        content.geLabeledField("Importo in euro", amount)
        content.addView(preview)
        amount.isEnabled = !invoiceLinked
        content.addView(geDateButton("Data: ", date) { date = it }.apply { isEnabled = !invoiceLinked })
        if (!collaborator) {
            content.addView(geFieldLabel("Categoria"))
            content.addView(category, LinearLayout.LayoutParams(-1, dp(52)))
            content.geLabeledField("Nota o fornitore", note)
        } else content.addView(geSignatureText(ExpenseOverview.readableNote(source.note), GeType.BODY_SM))
        content.addView(jobButton, spaced())
        if (existing) content.addView(geSecondaryButton("Storico modifiche") { showAuditHistory(source) }, spaced())

        val title = if (existing) "Modifica movimento" else if (type == FinanceType.INCOME) "Nuova entrata" else "Nuova spesa"
        val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton("Salva", null).setNegativeButton("Annulla", null)
            .setNeutralButton(if (existing) "Elimina" else "Salva e altra", null).create()
        // A touch outside must not throw away what was typed.
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            fun submit(another: Boolean) {
                val cents = MoneyInput.cents(amount.text.toString())
                val value = cents?.takeIf { it > 0 }?.let { runCatching { EconomicEngine.euroDouble(it) }.getOrNull() }
                if (value == null) { amount.error = "Importo non valido"; return }
                val record = source.copy(type = type, scope = scope, amount = value, date = date.toString())
                if (!collaborator) {
                    record.category = category.selectedItem?.toString().orEmpty().ifBlank { "Altro" }
                    record.note = listOf(note.text.toString().trim(), ExpenseOverview.technicalNote(source.note)).filter { it.isNotBlank() }.joinToString("\n")
                }
                if (scope == FinanceScope.PRIVATE || jobId.isBlank()) {
                    record.jobsiteId = ""; record.jobsiteCode = ""; record.jobsiteTitle = ""
                } else if (jobId != source.jobsiteId) {
                    val job = jobsites.first { it.ge360Id == jobId }
                    record.jobsiteId = job.ge360Id; record.jobsiteCode = job.code; record.jobsiteTitle = job.displayTitle()
                }
                fun write(reason: String?) {
                    if (!save.isEnabled) return
                    save.isEnabled = false
                    neutral.isEnabled = false
                    geLoad({ store.save(record, reason) }) { outcome ->
                        save.isEnabled = true
                        neutral.isEnabled = true
                        outcome.onSuccess {
                            dialog.dismiss()
                            toast((if (type == FinanceType.INCOME) "Entrata" else "Spesa") + " salvata · " + euro(record.amount))
                            reload()
                            sendToFirefly(record)
                            if (another) newMovement(type, scope, date)
                        }.onFailure { error ->
                            if (error is PossibleDuplicateExpense) MaterialAlertDialogBuilder(this).setTitle("Già segnata?")
                                .setMessage("C'è già un movimento uguale: stessa data, importo, categoria e cantiere.")
                                .setNegativeButton("Controllo prima", null)
                                .setPositiveButton("È un altro movimento") { _, _ -> write("Movimento distinto confermato in Spese") }.show()
                            else toast("Non salvato: " + (error.message ?: "riprova"))
                        }
                    }
                }
                if (date.isAfter(LocalDate.now())) MaterialAlertDialogBuilder(this).setTitle("Data futura")
                    .setMessage("Il movimento porta la data " + date.format(DAY) + ". È giusta?")
                    .setNegativeButton("Correggo", null).setPositiveButton("Sì, salva") { _, _ -> write(null) }.show()
                else write(null)
            }
            save.setOnClickListener { submit(false) }
            neutral.setOnClickListener {
                if (!existing) submit(true)
                else if (invoiceLinked) toast("Scollega prima il pagamento dalla scheda fattura")
                else confirmDelete(source) { dialog.dismiss() }
            }
        }
        dialog.show()
    }

    private fun watch(input: EditText, changed: () -> Unit) = input.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = changed()
        override fun afterTextChanged(s: Editable?) = Unit
    })

    private fun sendToFirefly(record: FinanceRecord) = FireflyFinanceSync.syncAsync(this, record) { result ->
        runOnUiThread {
            if (geIsAlive()) {
                reload()
                // Nothing was sent: the movement waits by itself, no alarm for the operator.
                if (!result.ok && !result.deferred) toast(if (result.uncertain) "Salvato. Firefly da verificare" else "Salvato. Firefly lo ha rifiutato")
            }
        }
    }

    private fun confirmDelete(record: FinanceRecord, done: () -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle("Eliminare il movimento?")
            .setMessage(record.category + " · " + euro(record.amount) + " · " + dayLabel(record.date) +
                if (record.fireflyId.isBlank()) "" else "\nViene tolto anche da Firefly.")
            .setNegativeButton("Annulla", null)
            .setPositiveButton("Elimina") { _, _ ->
                geLoad({ store.delete(record.id) }) { outcome ->
                    outcome.onSuccess {
                        FireflyFinanceSync.deleteAsync(this, record.fireflyId)
                        done()
                        reload()
                    }.onFailure { toast("Non eliminato: " + (it.message ?: "riprova")) }
                }
            }.show()
    }

    // ---- Firefly ----------------------------------------------------------

    private fun resolveUncertain(record: FinanceRecord) {
        MaterialAlertDialogBuilder(this).setTitle("Da verificare su Firefly")
            .setMessage(record.category + " · " + euro(record.amount) + " · " + dayLabel(record.date) +
                "\n\nLa risposta del server si era persa. Guarda su Firefly: se il movimento non c'è, sbloccalo e potrai modificarlo o rimandarlo.")
            .setNegativeButton("Chiudi", null)
            .setPositiveButton("Non c'è: sblocca") { _, _ -> release(record.ge360Id) }.show()
    }

    private fun explainUncertain(count: Int) {
        MaterialAlertDialogBuilder(this).setTitle("$count da verificare su Firefly")
            .setMessage("Sono bloccati perché non si sa se sono arrivati. Se Firefly non lo usi, o hai controllato che non ci sono, sbloccali tutti." +
                "\n\nSe invece qualcuno c'è già, sbloccandolo verrebbe registrato due volte su Firefly: in quel caso aprili uno per uno.")
            .setNegativeButton("Chiudi", null)
            .setPositiveButton("Sblocca tutti") { _, _ -> release("") }.show()
    }

    private fun release(uuid: String) = geLoad({ store.releaseUncertain(uuid) }) { outcome ->
        outcome.onSuccess { toast(if (it == 1) "Movimento sbloccato" else "Sbloccati: $it"); reload() }
            .onFailure { toast("Non sbloccato: " + (it.message ?: "riprova")) }
    }

    private fun retryFirefly() = geLoad({ store.all() }) { outcome ->
        outcome.onSuccess { records ->
            FireflyFinanceSync.syncPendingAsync(this, records) { result ->
                runOnUiThread { if (geIsAlive()) { toast(result.message); reload() } }
            }
        }.onFailure { toast("Lettura movimenti non riuscita") }
    }

    // ---- History, jobsites, files -----------------------------------------

    private fun showAuditHistory(record: FinanceRecord? = null) {
        geLoad({ store.auditHistory(record?.ge360Id).take(MAX_HISTORY) }) { outcome ->
            outcome.onSuccess { rows ->
                val content = rows.joinToString("\n\n") { event ->
                    fun amount(json: String) = json.takeIf { it.isNotBlank() }?.let { euro(org.json.JSONObject(it).optDouble("amount")) }
                    val action = when (event.type) { "CREATE" -> "Creato"; "DELETE" -> "Eliminato"; else -> "Modificato" }
                    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT, Locale.ITALY)
                        .format(java.util.Date(event.createdAt)) + " · " + action + "\n" +
                        listOfNotNull(amount(event.before), amount(event.after)).joinToString(" → ") + " · " + event.reason
                }.ifBlank { "Nessuna modifica registrata." }
                MaterialAlertDialogBuilder(this).setTitle("Storico").setMessage(content).setPositiveButton("Chiudi", null).show()
            }.onFailure { toast("Storico non disponibile") }
        }
    }

    private fun showJobsiteSummary() {
        geLoad({
            jobsiteStore.list().mapNotNull { job -> store.jobsiteSummary(job.ge360Id).takeIf { it.movements > 0 }?.let { job to it } }
                .sortedByDescending { it.second.expense }
        }) { outcome ->
            outcome.onSuccess { rows ->
                if (rows.isEmpty()) { toast("Nessun movimento collegato a un cantiere"); return@geLoad }
                geSearchChoice("Spese per cantiere", rows.map { (job, total) ->
                    job.displayTitle() + "\nUscite " + euro(total.expense) + " · Entrate " + euro(total.income) + " · Saldo " + euro(total.balance)
                }) { index -> setSite(rows[index].first) }
            }.onFailure { toast("Riepilogo non disponibile") }
        }
    }

    private fun showDataMenu() {
        val actions = listOf<Pair<String, () -> Unit>>(
            "Documenti e spese" to { openDocuments() },
            "Riepilogo per cantiere" to { showJobsiteSummary() },
            "Storico modifiche ed eliminazioni" to { showAuditHistory() },
            "Invia a Firefly i movimenti in attesa" to { retryFirefly() },
            "Esporta per Excel (CSV)" to { createFile("text/csv", "ge360-spese.csv", REQ_EXPORT_CSV) },
            "Esporta backup (JSON)" to { createFile("application/json", "ge360-spese-backup.json", REQ_EXPORT_JSON) },
            "Importa backup e unisci" to { pickBackup(false) },
            "Importa backup e sostituisci tutto" to {
                MaterialAlertDialogBuilder(this).setTitle("Sostituire tutte le spese?")
                    .setMessage("I movimenti di adesso vengono cancellati e al loro posto entrano quelli del file. Prima esporta un backup.")
                    .setNegativeButton("Annulla", null).setPositiveButton("Scegli il file") { _, _ -> pickBackup(true) }.show()
                Unit
            }
        )
        MaterialAlertDialogBuilder(this).setTitle("Dati Spese")
            .setItems(actions.map { it.first }.toTypedArray()) { _, index -> actions[index].second() }.show()
    }

    private fun createFile(mime: String, name: String, request: Int) = startActivityForResult(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name), request)

    private fun pickBackup(replace: Boolean) {
        pendingImportReplace = replace
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE), REQ_IMPORT_JSON)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != Activity.RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_EXPORT_JSON -> exportTo(uri, "Backup esportato") { store.exportJson() }
            REQ_EXPORT_CSV -> exportTo(uri, "File per Excel esportato") { store.exportCsv() }
            REQ_IMPORT_JSON -> {
                val replace = pendingImportReplace
                geLoad({
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("File non leggibile")
                    store.importJson(text, replace)
                }) { outcome ->
                    outcome.onSuccess { count -> toast("Importati $count movimenti"); reload() }
                        .onFailure { toast("Importazione non riuscita: " + (it.message ?: "file non valido")) }
                }
            }
        }
    }

    private fun exportTo(uri: Uri, message: String, produce: () -> String) {
        geLoad({
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(produce()) } ?: error("File non scrivibile")
        }) { outcome ->
            outcome.onSuccess { toast(message) }.onFailure { toast("Esportazione non riuscita: " + (it.message ?: "riprova")) }
        }
    }

    // ---- Small helpers ----------------------------------------------------

    private fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) }
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    private fun euro(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value)
    private fun money(cents: Long): String = euro(EconomicEngine.euros(cents).toDouble())
    private fun monthLabel(value: YearMonth): String = value.atDay(1).format(MONTH).replaceFirstChar { it.titlecase(Locale.ITALY) }

    private fun dayLabel(value: String): String {
        val day = runCatching { LocalDate.parse(value) }.getOrNull() ?: return value
        val today = LocalDate.now()
        return when (day) {
            today -> "Oggi"
            today.minusDays(1) -> "Ieri"
            else -> day.format(if (day.year == today.year) LONG_DAY else DAY)
        }
    }

    /** The archive says "Privato"; on screen it is "personale". */
    private fun filterLabel(filter: String): String = when (filter) {
        FinanceStore.FILTER_ALL -> "Tutti"
        "Azienda" -> "Aziendali"
        "Privato" -> "Personali"
        "Uscite azienda" -> "Uscite aziendali"
        "Uscite private" -> "Uscite personali"
        "Entrate azienda" -> "Entrate aziendali"
        "Entrate private" -> "Entrate personali"
        else -> filter
    }

    companion object {
        /** Apre la schermata con il form del nuovo movimento gia' aperto. */
        const val EXTRA_NEW_EXPENSE = "ge360_new_expense"

        /** Da usare con [EXTRA_NEW_EXPENSE] per partire da un'entrata. */
        const val EXTRA_AS_INCOME = "ge360_new_expense_income"

        private const val COLLABORATORS_SCREEN = "it.edilmilan.ge360.giornata.CollaboratorsActivity"
        private const val MAX_HISTORY = 200
        private const val REQ_EXPORT_JSON = 501
        private const val REQ_IMPORT_JSON = 502
        private const val REQ_EXPORT_CSV = 503
        private val DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)
        private val LONG_DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALY)
        private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALY)
    }
}
