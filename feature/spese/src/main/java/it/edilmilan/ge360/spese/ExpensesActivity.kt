package it.edilmilan.ge360.spese

import android.app.Activity
import android.content.Intent
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeFilterRow
import it.edilmilan.ge360.core.common.ui.GeListContainer
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.applyGe360Subtitle
import it.edilmilan.ge360.core.common.ui.applyGe360Title
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.core.common.ui.geChoiceButton
import it.edilmilan.ge360.core.common.ui.geCancelPending
import it.edilmilan.ge360.core.common.ui.geEmptyState
import it.edilmilan.ge360.core.common.ui.geFieldLabel
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.geLoadDebounced
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSearchInput
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geStatRow
import it.edilmilan.ge360.core.common.ui.geStatTile
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Dashboard movimenti.
 *
 * Schermata di riferimento per la migrazione al design system: qui non ci sono
 * piu' colori scritti a mano, numeri di padding inventati, letture del database
 * sul thread della UI ne' righe di lista ricostruite da zero a ogni scorrimento.
 */
class ExpensesActivity : BaseGeActivity() {

    private lateinit var store: FinanceStore
    private lateinit var jobsiteStore: JobsiteStore

    private lateinit var searchInput: EditText
    private lateinit var monthLabel: TextView
    private lateinit var balanceValue: TextView
    private lateinit var balanceDetail: TextView
    private lateinit var incomeValue: TextView
    private lateinit var expenseValue: TextView
    private lateinit var businessValue: TextView
    private lateinit var businessDetail: TextView
    private lateinit var privateValue: TextView
    private lateinit var privateDetail: TextView
    private lateinit var visibleCountLabel: TextView
    private lateinit var listContainer: GeListContainer
    private lateinit var filterButton: com.google.android.material.button.MaterialButton
    private var siteScope = ""
    private val expenseLoader = it.edilmilan.ge360.core.common.ui.GeReadLoader<Screen>()

    private val adapter = FinanceAdapter()
    private var activeFilter = FinanceStore.FILTER_ALL
    private var pendingImportReplace = false

    /** Token del caricamento ritardato della ricerca, per annullarlo in uscita. */
    private val searchToken = Any()

    /** Istantanea dei dati che servono alla schermata, calcolata in background. */
    private data class Screen(
        val rows: List<FinanceRecord>,
        val month: MonthFinanceSummary
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FinanceStore(this).managed()
        jobsiteStore = JobsiteStore(this).managed()
        siteScope = savedInstanceState?.getString("expense_site_scope") ?: intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        activeFilter = savedInstanceState?.getString("expense_filter")?.takeIf { it in FinanceStore.FILTERS } ?: FinanceStore.FILTER_ALL
        if (siteScope.isNotBlank() && jobsiteStore.getByGe360Id(siteScope) == null) {
            toast("Cantiere non disponibile")
            finish()
            return
        }
        setContentView(buildScreen())
        searchInput.setText(savedInstanceState?.getString("expense_query").orEmpty())
        reload()

        // Arrivo diretto da "Oggi": apre subito il form, cosi' segnare uno
        // scontrino e' un tocco invece di tre.
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_NEW_EXPENSE, false)) {
            val type = if (intent.getBooleanExtra(EXTRA_AS_INCOME, false)) {
                FinanceType.INCOME
            } else {
                FinanceType.EXPENSE
            }
            newMovement(type)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("expense_site_scope", siteScope)
        outState.putString("expense_filter", activeFilter)
        outState.putString("expense_query", if (::searchInput.isInitialized) searchInput.text.toString() else "")
        super.onSaveInstanceState(outState)
    }

    private fun newMovement(type: FinanceType) {
        val job = if (siteScope.isBlank()) null else jobsiteStore.getByGe360Id(siteScope)
        if (siteScope.isNotBlank() && job == null) { toast("Cantiere non disponibile"); return }
        showEditor(FinanceRecord(date = LocalDate.now().toString(), type = type,
            jobsiteId = job?.ge360Id.orEmpty(), jobsiteCode = job?.code.orEmpty(),
            jobsiteTitle = job?.displayTitle().orEmpty()), type)
    }

    private fun scanExpense() {
        val launch = Intent(Ge360Contracts.ACTION_SCAN_EXPENSE).setPackage(packageName)
        if (siteScope.isNotBlank()) launch.putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, siteScope)
        if (launch.resolveActivity(packageManager) == null) toast("Scanner non disponibile")
        else startActivity(launch)
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onDestroy() {
        expenseLoader.cancel()
        geCancelPending(searchToken)
        super.onDestroy()
    }

    // -----------------------------------------------------------------------
    // Costruzione della schermata
    // -----------------------------------------------------------------------

    private fun buildScreen(): View {
        val root = geScreen()

        root.addView(
            buildScreenHeaderWithSubtitle(
                context = this,
                title = "Spese",
                subtitle = "Entrate, uscite, privato e azienda",
                onBack = { finish() },
                trailingLabel = "Dati",
                onTrailingClick = { showDataMenu() }
            )
        )

        val scopeButton = geSecondaryButton("") {}
        fun updateScopeLabel() {
            scopeButton.text = if (siteScope.isBlank()) "Tutti i movimenti · cambia"
                else "Cantiere: " + (jobsiteStore.getByGe360Id(siteScope)?.displayTitle() ?: "non disponibile")
        }
        updateScopeLabel()
        scopeButton.setOnClickListener {
            val sites = jobsiteStore.list()
            val labels = listOf("Tutti i movimenti") + sites.map { it.code + " · " + it.displayTitle() }
            val selected = if (siteScope.isBlank()) 0 else sites.indexOfFirst { it.ge360Id == siteScope }.let { if (it < 0) -1 else it + 1 }
            geSearchChoice("Filtra per cantiere", labels, selected, fixedCount = 1) { index ->
                siteScope = if (index == 0) "" else sites[index - 1].ge360Id
                updateScopeLabel()
                setActiveFilter(FinanceStore.FILTER_ALL)
            }
        }
        root.addView(scopeButton)
        root.addView(geActionBar(
            gePrimaryButton("+ Uscita") { newMovement(FinanceType.EXPENSE) },
            geSecondaryButton("Scansiona scontrino") { scanExpense() }
        ))
        val scrollable = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val stats = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        monthLabel = TextView(this).apply {
            applyGe360Title(GeType.H2)
            setPadding(dp(GeSpace.XS), dp(GeSpace.SM), dp(GeSpace.XS), dp(GeSpace.SM))
        }
        scrollable.addView(monthLabel)

        // Saldo: il numero che conta, a tutta larghezza e senza vicini.
        scrollable.addView(
            geStatTile(
                label = "Saldo del mese",
                onClick = { setActiveFilter(FinanceStore.FILTER_ALL) }
            ) { value, detail ->
                balanceValue = value
                balanceDetail = detail
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        stats.addView(
            geStatRow(
                geStatTile(
                    label = "Entrate",
                    accent = Ge360Brand.Success,
                    onClick = { setActiveFilter("Entrate") }
                ) { value, _ -> incomeValue = value },
                geStatTile(
                    label = "Uscite",
                    accent = Ge360Brand.Danger,
                    onClick = { setActiveFilter("Uscite") }
                ) { value, _ -> expenseValue = value }
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(GeSpace.SM) }
        )

        stats.addView(
            geStatRow(
                geStatTile(
                    label = "Azienda",
                    onClick = { setActiveFilter("Azienda") }
                ) { value, detail ->
                    businessValue = value
                    businessDetail = detail
                },
                geStatTile(
                    label = "Privato",
                    accent = Ge360Brand.TechnicalBlue,
                    onClick = { setActiveFilter("Privato") }
                ) { value, detail ->
                    privateValue = value
                    privateDetail = detail
                }
            ),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(GeSpace.SM) }
        )

        geAdvancedSection(scrollable, stats, false, "Entrate, uscite e ambiti")
        root.addView(
            ScrollView(this).apply {
                isFillViewport = true
                addView(scrollable)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        searchInput = geSearchInput("Cerca categoria, nota, cantiere, data…").apply {
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) =
                    reload(debounced = true)

                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        root.addView(searchInput)

        filterButton = geChoiceButton("Filtro: $activeFilter ▾", "Filtra movimenti",
            options = { FinanceStore.FILTERS }, selectedIndex = { FinanceStore.FILTERS.indexOf(activeFilter) }) {
            setActiveFilter(FinanceStore.FILTERS[it])
        }
        root.addView(filterButton)

        visibleCountLabel = TextView(this).apply {
            applyGe360Subtitle(GeType.CAPTION)
            setPadding(dp(GeSpace.XS), dp(GeSpace.MD), dp(GeSpace.XS), dp(GeSpace.XS))
        }
        root.addView(visibleCountLabel)

        listContainer = GeListContainer(this).apply {
            list.layoutManager = LinearLayoutManager(this@ExpensesActivity)
            list.adapter = adapter
            list.setHasFixedSize(true)
        }
        root.addView(
            listContainer,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        root.addView(geActionBar(
            geSecondaryButton("Riepilogo cantieri") { showJobsiteSummary() },
            geSecondaryButton("+ Entrata") { newMovement(FinanceType.INCOME) }
        ))

        return root
    }

    // -----------------------------------------------------------------------
    // Caricamento dati
    // -----------------------------------------------------------------------

    private fun setActiveFilter(filter: String) {
        activeFilter = filter
        filterButton.text = "Filtro: $filter ▾"
        reload()
    }

    /**
     * Ricarica la schermata.
     *
     * Tutto il lavoro sul database sta dentro [load]: gira su un thread di
     * background e il risultato arriva solo se la schermata e' ancora aperta.
     * Con [debounced] la partenza aspetta che l'utente smetta di scrivere.
     */
    private fun reload(debounced: Boolean = false) {
        if (!::listContainer.isInitialized) return
        val query = if (::searchInput.isInitialized) searchInput.text.toString() else ""
        val filter = activeFilter
        val month = YearMonth.now()
        val scope = siteScope
        monthLabel.text = if (scope.isBlank()) "Tutti i movimenti · caricamento" else "Cantiere · caricamento"
        listOf(balanceValue, incomeValue, expenseValue, businessValue, privateValue).forEach { it.text = "—" }
        listOf(balanceDetail, businessDetail, privateDetail).forEach { it.text = "In verifica" }
        visibleCountLabel.text = "Caricamento movimenti…"
        adapter.submit(emptyList())
        listContainer.showMessage(geEmptyState("Caricamento", "Lettura del registro in corso…"))
        val app = applicationContext
        expenseLoader.submit(delayMs = if (debounced) 220 else 0, work = {
            FinanceStore(app).use { reader ->
                Screen(rows = reader.search(query, filter, scope),
                    month = reader.monthSummary(month.toString(), scope))
            }
        }) { outcome ->
            if (!isFinishing && !isDestroyed) outcome
                .onSuccess { render(month, it) }
                .onFailure { showLoadError(it) }
        }
    }

    private fun render(month: YearMonth, screen: Screen) {
        val summary = screen.month

        monthLabel.text = "${
            month.month.getDisplayName(TextStyle.FULL, Locale.ITALIAN)
                .replaceFirstChar { it.uppercase() }
        } ${month.year}" + if (siteScope.isBlank()) " · tutti i movimenti" else " · cantiere"

        balanceValue.text = euro(summary.balance)
        balanceValue.setTextColor(
            if (summary.balance < 0) Ge360Brand.Danger else Ge360Brand.ForestDark
        )
        balanceDetail.text = "Entrate ${euro(summary.income)} · Uscite ${euro(summary.expense)}"

        incomeValue.text = euro(summary.income)
        expenseValue.text = euro(summary.expense)

        businessValue.text = euro(summary.businessBalance)
        businessDetail.text =
            "Entrate ${euro(summary.businessIncome)}\nUscite ${euro(summary.businessExpense)}"

        privateValue.text = euro(summary.privateBalance)
        privateDetail.text =
            "Entrate ${euro(summary.privateIncome)}\nUscite ${euro(summary.privateExpense)}"

        visibleCountLabel.text = if (activeFilter == FinanceStore.FILTER_ALL) {
            "Movimenti · ${screen.rows.size} visibili"
        } else {
            "Movimenti · ${screen.rows.size} visibili · $activeFilter"
        }

        adapter.submit(screen.rows)
        if (screen.rows.isEmpty()) {
            listContainer.showMessage(emptyStateView())
        } else {
            listContainer.showList()
        }
    }

    private fun emptyStateView(): View {
        val searching = searchInput.text.isNotBlank() || activeFilter != FinanceStore.FILTER_ALL || siteScope.isNotBlank()
        return if (searching) {
            geEmptyState(
                title = "Nessun movimento",
                message = "Nessun risultato per questa ricerca o questo filtro.",
                actionLabel = "Azzera filtri"
            ) {
                searchInput.setText("")
                setActiveFilter(FinanceStore.FILTER_ALL)
            }
        } else {
            geEmptyState(
                title = "Ancora nessun movimento",
                message = "Registra la prima uscita o entrata: il saldo del mese si aggiorna da solo.",
                actionLabel = "+ Uscita"
            ) {
                newMovement(FinanceType.EXPENSE)
            }
        }
    }

    /**
     * Un errore di lettura non lascia piu' la schermata vuota e muta.
     */
    private fun showLoadError(error: Throwable) {
        monthLabel.text = "Riepilogo non disponibile"
        listOf(balanceDetail, businessDetail, privateDetail).forEach { it.text = "Dati non verificati" }
        visibleCountLabel.text = "Movimenti non disponibili"
        listContainer.showMessage(
            geEmptyState(
                title = "Dati non leggibili",
                message = "Non riesco a leggere l'archivio movimenti.\n${error.message.orEmpty().take(140)}",
                actionLabel = "Riprova"
            ) { reload() }
        )
    }

    // -----------------------------------------------------------------------
    // Lista
    // -----------------------------------------------------------------------

    /** Le viste di una riga, costruite una volta sola e poi riusate. */
    private class RowViews(
        val card: MaterialCardView,
        val accent: View,
        val title: TextView,
        val amount: TextView,
        val meta: TextView
    )

    private inner class FinanceHolder(val views: RowViews) : RecyclerView.ViewHolder(views.card)

    private inner class FinanceAdapter : RecyclerView.Adapter<FinanceHolder>() {

        private var items: List<FinanceRecord> = emptyList()

        fun submit(rows: List<FinanceRecord>) {
            items = rows
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FinanceHolder {
            val context = this@ExpensesActivity

            val accent = View(context)
            val title = TextView(context).apply {
                applyGe360Title(GeType.H3)
                maxLines = 1
            }
            val amount = TextView(context).apply {
                textSize = GeType.H3
                setTypeface(typeface, Typeface.BOLD)
            }
            val meta = TextView(context).apply {
                applyGe360Subtitle(GeType.CAPTION)
                setPadding(0, context.dp(GeSpace.XS), 0, 0)
            }

            val texts = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(
                        title,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    )
                    addView(amount)
                })
                addView(meta)
            }

            val body = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(
                    context.dp(GeSpace.MD),
                    context.dp(GeSpace.MD),
                    context.dp(GeSpace.MD),
                    context.dp(GeSpace.MD)
                )
                addView(
                    accent,
                    LinearLayout.LayoutParams(context.dp(4), context.dp(36)).apply {
                        marginEnd = context.dp(GeSpace.MD)
                    }
                )
                addView(
                    texts,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
            }

            val card = MaterialCardView(context).apply {
                applyGe360Card()
                isClickable = true
                isFocusable = true
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = context.dp(GeSpace.XS)
                    bottomMargin = context.dp(GeSpace.XS)
                }
                addView(body)
            }

            return FinanceHolder(RowViews(card, accent, title, amount, meta))
        }

        override fun onBindViewHolder(holder: FinanceHolder, position: Int) {
            val record = items[position]
            val views = holder.views
            val income = record.type == FinanceType.INCOME
            val color = if (income) Ge360Brand.Success else Ge360Brand.Danger

            views.accent.background = brandRounded(
                fill = color,
                stroke = color,
                radiusDp = GeRadius.SMALL,
                strokeDp = 0
            )

            views.title.text = record.category
            views.amount.text = (if (income) "+" else "−") + euro(record.amount)
            views.amount.setTextColor(if (income) Ge360Brand.Success else Ge360Brand.Text)

            val scope = if (record.scope == FinanceScope.BUSINESS) "Azienda" else "Privato"
            val jobsite =
                if (record.jobsiteCode.isBlank()) "" else " · ${record.jobsiteCode} ${record.jobsiteTitle}"
            val firefly = when (record.fireflyStatus) {
                FireflySyncStatus.SYNCED -> " · Firefly ✓"
                FireflySyncStatus.ERROR -> " · Firefly ⚠"
                FireflySyncStatus.PENDING -> " · Firefly …"
                // Non si sa se la transazione e' stata creata: va guardata su
                // Firefly, non ritentata alla cieca.
                FireflySyncStatus.UNCERTAIN -> " · Firefly da verificare"
            }
            val note = if (record.note.isBlank()) "" else "\n${record.note}"
            views.meta.text = "$scope · ${formatDate(record.date)}$jobsite$firefly$note"

            views.card.setOnClickListener { showEditor(record) }
            views.card.setOnLongClickListener {
                AlertDialog.Builder(this@ExpensesActivity).setTitle("Movimento")
                    .setItems(arrayOf("Storico rettifiche","Elimina movimento")) { _, which ->
                        if (which == 0) showAuditHistory(record) else confirmDelete(record)
                    }.show()
                true
            }
        }
    }

    // -----------------------------------------------------------------------
    // Editor movimento
    // -----------------------------------------------------------------------

    private fun showEditor(source: FinanceRecord, initialType: FinanceType? = null) {
        val record = source.copy()
        if (record.id == 0L && initialType != null) record.type = initialType

        var selectedType = record.type
        var selectedScope = record.scope

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), dp(GeSpace.SM))
        }

        val scopeHint = TextView(this).apply {
            applyGe360Subtitle(GeType.CAPTION)
            setPadding(dp(GeSpace.XS), dp(GeSpace.XS), dp(GeSpace.XS), dp(GeSpace.XS))
        }

        val amount = geInput(
            hint = "0,00",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL,
            initial = if (record.amount > 0) record.amount.toString().replace('.', ',') else ""
        ).apply { textSize = GeType.TITLE }

        val category = Spinner(this)

        val jobsites: List<JobsiteRecord> = runCatching { jobsiteStore.list() }.getOrElse {
            toast("Archivio cantieri non disponibile"); return
        }
        var selectedJobId = record.jobsiteId
        val jobButton = geSecondaryButton("") {}
        fun refreshJobLabel() {
            jobButton.text = jobsites.firstOrNull { it.ge360Id == selectedJobId }?.displayTitle()
                ?: if (selectedJobId.isBlank()) "Nessun cantiere" else "Collegamento non disponibile · mantenuto"
        }
        refreshJobLabel()
        jobButton.setOnClickListener {
            val recent = SmartExpenseEntry.recentSites(store.search("", "Azienda").map { it.jobsiteId },
                jobsites.filter { it.status != JobsiteStore.STATUS_ARCHIVED }.map { it.ge360Id }.toSet())
            val ordered = jobsites.sortedBy { recent.indexOf(it.ge360Id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            val missing = selectedJobId.isNotBlank() && ordered.none { it.ge360Id == selectedJobId }
            val fixed = if (missing) listOf("Nessun cantiere", "Mantieni collegamento non disponibile") else listOf("Nessun cantiere")
            val labels = fixed + ordered.map { (if (it.ge360Id in recent) "Recente · " else "") + it.code + " · " + it.displayTitle() }
            val selected = if (selectedJobId.isBlank()) 0 else if (missing) 1 else ordered.indexOfFirst { it.ge360Id == selectedJobId } + fixed.size
            geSearchChoice("Scegli cantiere", labels, selected, fixedCount = fixed.size) { index ->
                if (index == 0) selectedJobId = ""
                else if (index >= fixed.size) selectedJobId = ordered[index - fixed.size].ge360Id
                refreshJobLabel()
            }
        }
        val jobsiteBlock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(geFieldLabel("Cantiere (facoltativo)"))
            addView(jobButton)
        }

        val date = geInput(initial = record.date.ifBlank { LocalDate.now().toString() })

        val note = geInput(
            hint = "Es. acquisto piastrelle, spesa supermercato, acconto cliente…",
            singleLine = false,
            initial = record.note
        ).apply { minLines = 3 }

        fun categoriesFor(type: FinanceType, scope: FinanceScope): List<String> = when {
            type == FinanceType.EXPENSE && scope == FinanceScope.BUSINESS -> FinanceStore.BUSINESS_EXPENSE_CATEGORIES
            type == FinanceType.EXPENSE && scope == FinanceScope.PRIVATE -> FinanceStore.PRIVATE_EXPENSE_CATEGORIES
            type == FinanceType.INCOME && scope == FinanceScope.BUSINESS -> FinanceStore.BUSINESS_INCOME_CATEGORIES
            else -> FinanceStore.PRIVATE_INCOME_CATEGORIES
        }

        fun refreshCategories(preferred: String? = null) {
            val values = categoriesFor(selectedType, selectedScope)
            val previous = preferred ?: category.selectedItem?.toString().orEmpty()
            category.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                values
            )
            val wanted = when {
                previous in values -> previous
                record.category in values -> record.category
                "Altro" in values -> "Altro"
                else -> values.first()
            }
            val index = values.indexOf(wanted)
            if (index >= 0) category.setSelection(index)
        }

        fun refreshScopeUi() {
            scopeHint.text = if (selectedScope == FinanceScope.BUSINESS) {
                "Movimento dell'impresa. Puoi anche collegarlo a un cantiere."
            } else {
                "Movimento personale. Non verrà collegato ai cantieri."
            }
            jobsiteBlock.visibility =
                if (selectedScope == FinanceScope.BUSINESS) View.VISIBLE else View.GONE
        }

        // I selettori si creano ora: le loro callback usano le funzioni qui
        // sopra, e la riga di filtri aggiorna da sola il proprio stato visivo.
        val typeSelector = geFilterRow(
            listOf("Uscita", "Entrata"),
            if (selectedType == FinanceType.INCOME) "Entrata" else "Uscita"
        ) { choice ->
            val previous = category.selectedItem?.toString()
            selectedType = if (choice == "Entrata") FinanceType.INCOME else FinanceType.EXPENSE
            refreshCategories(previous)
        }
        val scopeSelector = geFilterRow(
            listOf("Azienda", "Privato"),
            if (selectedScope == FinanceScope.BUSINESS) "Azienda" else "Privato"
        ) { choice ->
            val previous = category.selectedItem?.toString()
            selectedScope = if (choice == "Azienda") FinanceScope.BUSINESS else FinanceScope.PRIVATE
            refreshScopeUi()
            refreshCategories(previous)
        }

        content.addView(geFieldLabel("Importo €"))
        content.addView(amount, LinearLayout.LayoutParams(-1, -2))
        content.addView(geFieldLabel("Tipo movimento"))
        content.addView(typeSelector)
        content.addView(geFieldLabel("È un movimento aziendale o privato?"))
        content.addView(scopeSelector)
        content.addView(scopeHint)
        content.addView(geFieldLabel("Categoria"))
        content.addView(
            category,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
        )
        content.addView(jobsiteBlock)
        val advanced = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(geFieldLabel("Data (AAAA-MM-GG)"))
            addView(date)
            addView(geSecondaryButton("Scegli data") {
                val day = runCatching { LocalDate.parse(date.text.toString()) }.getOrDefault(LocalDate.now())
                android.app.DatePickerDialog(this@ExpensesActivity, { _, y, m, d ->
                    date.setText(LocalDate.of(y, m + 1, d).toString())
                }, day.year, day.monthValue - 1, day.dayOfMonth).show()
            })
        }
        geAdvancedSection(content, advanced, record.id > 0, "Data: " + date.text)
        content.addView(geFieldLabel("Nota / fornitore"))
        content.addView(note, LinearLayout.LayoutParams(-1, -2))
        content.addView(geSecondaryButton("Suggerisci categoria dalla nota") {
            val values = categoriesFor(selectedType, selectedScope)
            val suggested = SmartExpenseEntry.suggestedCategory(note.text.toString(), values)
            if (suggested == null) toast("Nessun suggerimento univoco")
            else AlertDialog.Builder(this).setTitle("Categoria suggerita: $suggested")
                .setMessage("Applica solo se corrisponde alla spesa.")
                .setNegativeButton("Annulla", null)
                .setPositiveButton("Applica") { _, _ -> category.setSelection(values.indexOf(suggested)) }.show()
        })
        content.addView(geSecondaryButton("Fornitori già registrati") {
            if (selectedScope == FinanceScope.BUSINESS && selectedType == FinanceType.EXPENSE) {
                val suppliers = SmartExpenseEntry.frequentSuppliers(store.search("", "Uscite azienda").map { it.note })
                if (suppliers.isEmpty()) toast("Nessun fornitore ricavabile dagli scontrini registrati")
                else geSearchChoice("Scegli fornitore", suppliers) { index ->
                    val old = note.text.toString().trim()
                    val name = suppliers[index]
                    if (old.isBlank()) note.setText(name)
                    else if (!old.startsWith(name + " · ") && old != name) note.setText("$name · $old")
                }
            } else toast("Suggerimenti disponibili per uscite aziendali")
        })

        refreshScopeUi()
        refreshCategories(record.category)

        val title = when {
            record.id > 0 -> "Modifica movimento"
            selectedType == FinanceType.INCOME -> "Nuova entrata"
            else -> "Nuova uscita"
        }

        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton("Salva", null)
            .setNegativeButton("Annulla", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = amount.text.toString().replace(',', '.').toDoubleOrNull()
                if (value == null || !value.isFinite() || value <= 0 || !runCatching {
                        EconomicEngine.euroDouble(EconomicEngine.cents(value)) == value
                    }.getOrDefault(false)) {
                    amount.error = "Inserisci un importo valido"
                    return@setOnClickListener
                }
                val parsedDate = runCatching { LocalDate.parse(date.text.toString().trim()) }.getOrNull()
                if (parsedDate == null) {
                    if (advanced.visibility != View.VISIBLE) content.getChildAt(content.indexOfChild(advanced) - 1).performClick()
                    date.error = "Usa il formato AAAA-MM-GG"
                    return@setOnClickListener
                }

                record.type = selectedType
                record.scope = selectedScope
                record.amount = value
                record.category = category.selectedItem?.toString().orEmpty().ifBlank { "Altro" }
                record.note = note.text.toString().trim()
                record.date = parsedDate.toString()

                if (record.scope == FinanceScope.BUSINESS && selectedJobId.isNotBlank()) {
                    val jobsite = jobsiteStore.getByGe360Id(selectedJobId)
                    if (jobsite != null) {
                        record.jobsiteId = jobsite.ge360Id
                        record.jobsiteCode = jobsite.code
                        record.jobsiteTitle = jobsite.displayTitle()
                    } else if (selectedJobId == source.jobsiteId) {
                        record.jobsiteId = source.jobsiteId
                        record.jobsiteCode = source.jobsiteCode
                        record.jobsiteTitle = source.jobsiteTitle
                    } else {
                        toast("Cantiere non disponibile: scegli di nuovo")
                        return@setOnClickListener
                    }
                } else {
                    record.jobsiteId = ""
                    record.jobsiteCode = ""
                    record.jobsiteTitle = ""
                }

                fun saveConfirmed(reason: String? = null) {
                val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                if (!positive.isEnabled) return
                positive.isEnabled = false
                dialog.setCancelable(false)
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
                geLoad({ store.save(record, reason) }) { outcome ->
                    if (isFinishing || isDestroyed) return@geLoad
                    positive.isEnabled = true
                    dialog.setCancelable(true)
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    outcome.onSuccess {
                        dialog.dismiss()
                        reload()
                        FireflyFinanceSync.syncAsync(this, record) { result ->
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    reload()
                                    if (!result.ok) {
                                        toast(
                                            if (result.uncertain) {
                                                "Salvato sul telefono · controlla su Firefly: l'esito non è confermato"
                                            } else {
                                                "Salvato sul telefono · Firefly da riprovare"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }.onFailure {
                        if (it is PossibleDuplicateExpense) {
                            val reasonInput = android.widget.EditText(this@ExpensesActivity).apply {
                                hint = "Motivo: pagamento distinto, riferimento..."
                            }
                            val confirm = AlertDialog.Builder(this@ExpensesActivity)
                                .setTitle("Possibile duplicato")
                                .setMessage("${it.count} movimenti simili. Non confermare se rappresentano la stessa operazione.")
                                .setView(reasonInput).setNegativeButton("Annulla", null)
                                .setPositiveButton("Registra distinto", null).create()
                            confirm.setOnShowListener {
                                confirm.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                    val why = reasonInput.text.toString().trim()
                                    if (why.length < 8) reasonInput.error = "Motivazione di almeno 8 caratteri"
                                    else { confirm.dismiss(); saveConfirmed(why) }
                                }
                            }
                            confirm.show()
                        } else toast("Salvataggio non riuscito: ${it.message}")
                    }
                }
                }
                saveConfirmed()
            }
        }
        dialog.show()
    }

    private fun showAuditHistory(record: FinanceRecord? = null) {
        geLoad({ store.auditHistory(record?.ge360Id) }) { outcome ->
            outcome.onSuccess { rows ->
                val content = rows.joinToString("\n\n") { event ->
                    val before = event.before.takeIf { it.isNotBlank() }?.let { org.json.JSONObject(it).optDouble("amount") }
                    val after = event.after.takeIf { it.isNotBlank() }?.let { org.json.JSONObject(it).optDouble("amount") }
                    "${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(event.createdAt))} · ${event.type} · ${event.financeUuid.takeLast(12)}\n" +
                        "${before?.let { euro(it) } ?: "—"} → ${after?.let { euro(it) } ?: "—"}\n${event.reason}"
                }.ifBlank { "Nessuna rettifica registrata dal nuovo sistema." }
                AlertDialog.Builder(this).setTitle("Storico movimento").setMessage(content)
                    .setPositiveButton("Chiudi",null).show()
            }.onFailure { toast("Storico non disponibile") }
        }
    }

    private fun confirmDelete(record: FinanceRecord) {
        AlertDialog.Builder(this)
            .setTitle("Elimina movimento")
            .setMessage("Eliminare ${record.category} da ${euro(record.amount)} del ${formatDate(record.date)}?")
            .setPositiveButton("Elimina") { _, _ ->
                geLoad({ store.delete(record.id) }) { outcome ->
                    outcome.onSuccess { reload() }
                        .onFailure { toast("Eliminazione non riuscita: ${it.message}") }
                }
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    // -----------------------------------------------------------------------
    // Riepiloghi e dati
    // -----------------------------------------------------------------------

    private fun showJobsiteSummary() {
        geLoad({
            jobsiteStore.list()
                .mapNotNull { jobsite ->
                    val summary = store.jobsiteSummary(jobsite.ge360Id)
                    if (summary.movements == 0) null else jobsite to summary
                }
        }) { outcome ->
            outcome.onSuccess { rows -> renderJobsiteSummary(rows) }
                .onFailure { toast("Riepilogo non disponibile: ${it.message}") }
        }
    }

    private fun renderJobsiteSummary(rows: List<Pair<JobsiteRecord, JobsiteFinanceSummary>>) {
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(GeSpace.XL), dp(GeSpace.SM), dp(GeSpace.XL), dp(GeSpace.SM))
        }
        if (rows.isEmpty()) {
            body.addView(TextView(this).apply {
                text = "Nessun movimento è ancora collegato a un cantiere."
                applyGe360Subtitle(GeType.BODY)
            })
        } else {
            rows.forEach { (jobsite, summary) ->
                body.addView(
                    MaterialCardView(this).apply {
                        applyGe360Card()
                        addView(LinearLayout(this@ExpensesActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(
                                dp(GeSpace.LG),
                                dp(GeSpace.MD),
                                dp(GeSpace.LG),
                                dp(GeSpace.MD)
                            )
                            addView(TextView(this@ExpensesActivity).apply {
                                text = "${jobsite.code} · ${jobsite.displayTitle()}"
                                applyGe360Title(GeType.H3)
                            })
                            addView(TextView(this@ExpensesActivity).apply {
                                text = "Entrate ${euro(summary.income)} · Uscite ${euro(summary.expense)}\n" +
                                    "Saldo ${euro(summary.balance)} · ${summary.movements} registrazioni"
                                applyGe360Subtitle(GeType.BODY_SM)
                                setPadding(0, dp(GeSpace.XS), 0, 0)
                            })
                        })
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(GeSpace.SM) }
                )
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Riepilogo per cantiere")
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Chiudi", null)
            .show()
    }

    private fun showDataMenu() {
        val choices = arrayOf(
            "Esporta backup JSON",
            "Importa e unisci",
            "Importa e sostituisci",
            "Esporta CSV",
            "Riprova sincronizzazione Firefly",
            "Forza anche i movimenti da verificare",
            "Storico rettifiche (anche eliminati)"
        )
        AlertDialog.Builder(this)
            .setTitle("Dati Spese")
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_TITLE, "ge360-spese-backup.json")
                    }, REQ_EXPORT_JSON)

                    1 -> {
                        pendingImportReplace = false
                        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            type = "application/json"
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }, REQ_IMPORT_JSON)
                    }

                    2 -> {
                        pendingImportReplace = true
                        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                            type = "application/json"
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }, REQ_IMPORT_JSON)
                    }

                    3 -> startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_TITLE, "ge360-spese.csv")
                    }, REQ_EXPORT_CSV)

                    4 -> retryFirefly(includeUncertain = false)
                    5 -> confirmForceUncertain()
                    6 -> showAuditHistory()
                }
            }
            .show()
    }

    private fun retryFirefly(includeUncertain: Boolean) {
        geLoad({ store.all() }) { outcome ->
            outcome.onSuccess { records ->
                FireflyFinanceSync.syncPendingAsync(this, records, includeUncertain) { result ->
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            toast(result.message)
                            reload()
                        }
                    }
                }
            }.onFailure { toast("Lettura movimenti non riuscita: ${it.message}") }
        }
    }

    /**
     * Il reinvio forzato puo' creare un doppione se il server non rispetta la
     * chiave di idempotenza: va chiesto, non fatto di nascosto.
     */
    private fun confirmForceUncertain() {
        AlertDialog.Builder(this)
            .setTitle("Forzare i movimenti da verificare?")
            .setMessage(
                "Questi movimenti potrebbero essere già stati registrati su Firefly: " +
                    "la risposta del server si era persa.\n\n" +
                    "Controlla su Firefly prima di procedere, altrimenti rischi un movimento doppio."
            )
            .setPositiveButton("Ho verificato, procedi") { _, _ ->
                retryFirefly(includeUncertain = true)
            }
            .setNegativeButton("Annulla", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != Activity.RESULT_OK || data?.data == null) return
        val uri = data.data!!
        when (requestCode) {
            REQ_EXPORT_JSON -> exportTo(uri, "Backup JSON esportato") { store.exportJson() }
            REQ_EXPORT_CSV -> exportTo(uri, "CSV esportato") { store.exportCsv() }
            REQ_IMPORT_JSON -> {
                val replace = pendingImportReplace
                geLoad({
                    val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("File non leggibile")
                    store.importJson(text, replace)
                }) { outcome ->
                    outcome.onSuccess { count ->
                        toast("Importati $count movimenti")
                        reload()
                    }.onFailure { toast("Importazione non riuscita: ${it.message}") }
                }
            }
        }
    }

    /** Export: serializzazione e scrittura del file fuori dal thread della UI. */
    private fun exportTo(uri: android.net.Uri, message: String, produce: () -> String) {
        geLoad({
            val text = produce()
            contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(text) }
                ?: error("File non scrivibile")
        }) { outcome ->
            outcome.onSuccess { toast(message) }
                .onFailure { toast("Esportazione non riuscita: ${it.message}") }
        }
    }

    // -----------------------------------------------------------------------

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun euro(value: Double): String =
        NumberFormat.getCurrencyInstance(Locale.ITALY).format(value)

    private fun formatDate(value: String): String = runCatching {
        LocalDate.parse(value).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
    }.getOrDefault(value)

    companion object {
        /** Apre la schermata con il form del nuovo movimento gia' aperto. */
        const val EXTRA_NEW_EXPENSE = "ge360_new_expense"

        /** Da usare con [EXTRA_NEW_EXPENSE] per partire da un'entrata. */
        const val EXTRA_AS_INCOME = "ge360_new_expense_income"

        private const val REQ_EXPORT_JSON = 501
        private const val REQ_IMPORT_JSON = 502
        private const val REQ_EXPORT_CSV = 503
    }
}
