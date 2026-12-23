package it.edilmilan.ge360.home

import android.content.Intent
import android.content.Context
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeVisualPolicy
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.geFeedbackColor
import it.edilmilan.ge360.core.common.ui.GeSpace
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.setPadding
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.agenda.AgendaActivity
import it.edilmilan.ge360.agenda.AgendaCalendar
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.agenda.OperationalDayActivity
import it.edilmilan.ge360.agenda.WeeklySitePlannerActivity
import it.edilmilan.ge360.attrezzi.TomorrowActivity
import it.edilmilan.ge360.attrezzi.ToolsHubActivity
import it.edilmilan.ge360.backup.BackupActivity
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.cantieri.JobsitesActivity
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.core.common.Ge360Module
import it.edilmilan.ge360.fisco.FiscalActivity
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.DailyWorkActivity
import it.edilmilan.ge360.giornata.DailyReport
import it.edilmilan.ge360.marketing.MarketingActivity
import it.edilmilan.ge360.messaggi.MessagesActivity
import it.edilmilan.ge360.preventivi.EstimateRecord
import it.edilmilan.ge360.preventivi.EstimateStatuses
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.scanner.ScannerActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

class HomeFragment : Fragment(R.layout.fragment_home) {

    private val dashboardLoader = GeReadLoader<DashboardData>()
    private val syncLoader = GeReadLoader<FieldSync.Status>()
    private data class DashboardData(
        val jobsites: List<JobsiteRecord>, val counts: Map<String,Int>,
        val businessRows: List<FinanceRecord>, val monthRows: List<FinanceRecord>,
        val snapshots: List<JobSnapshot>, val agenda: Result<List<AgendaEntry>>
    )

    private val currency = NumberFormat.getCurrencyInstance(Locale.ITALY)

    private val modules = listOf(
        Ge360Module("clienti", "Clienti", "CRM, contatti, temperatura e follow-up", enabled = true),
        Ge360Module("cantieri", "Cantieri", "Centro operativo di ogni lavoro", enabled = true),
        Ge360Module("giornata", "Giornata", "Timer ore, costo manodopera e rapportino quotidiano", enabled = true),
        Ge360Module("piano-giornata", "La mia giornata", "Urgenze, appuntamenti e promemoria riuniti", enabled = true),
        Ge360Module("piano-settimana", "Settimana cantieri", "Squadra, sopralluoghi e materiali", enabled = true),
        Ge360Module("agenda", "Note e Agenda", "Promemoria, attività, calendario e appunti offline", enabled = true),
        Ge360Module("preventivi", "Preventivi", "Prezzario, lavorazioni, totali e margine con ore reali", enabled = true),
        Ge360Module("spese", "Spese", "Entrate, uscite, costi e saldo per cantiere", enabled = true),
        Ge360Module("scanner", "Scanner", "PDF, OCR locale e passaggio diretto a Spese", enabled = true),
        Ge360Module("attrezzi", "Attrezzi e materiali", "Pacchetti lavoro e modalità PREPARA FURGONE", enabled = true),
        Ge360Module("galleria", "Galleria cantieri", "Foto prima, durante, dopo, problemi e Drive", enabled = true),
        Ge360Module("messaggi", "Messaggi e prompt", "Template rapidi, Cliente/Cantiere e WhatsApp", enabled = true),
        Ge360Module("fisco", "Fisco", "Confronto regimi, soglie, INPS e simulazioni", enabled = true),
        Ge360Module("marketing", "Marketing", "KPI, lead, SEO, tracking e approvazioni", enabled = true),
        Ge360Module("jarvis", "Jarvis / IA", "Analizza, propone e agisce solo dopo conferma", enabled = true),
        Ge360Module("backup", "Backup e sincronizzazione", "Backup unico, ultimi 10, Drive e ripristino", enabled = true)
    )

    private data class JobSnapshot(
        val job: JobsiteRecord,
        val estimate: EstimateRecord?,
        val income: Double,
        val directExpense: Double,
        val laborCost: Double,
        val laborMinutes: Long,
        val lastReport: DailyReport?,
        val dateProgress: Int?,
        val daysLeft: Long?,
        val health: Health
    ) {
        val totalCost: Double get() = directExpense + laborCost
        val margin: Double? get() = estimate?.finalTotal?.minus(totalCost)
        val marginPercent: Double? get() = estimate?.finalTotal
            ?.takeIf { it > 0.0 }
            ?.let { (it - totalCost) / it * 100.0 }
    }

    private data class Health(
        val label: String,
        val color: Int,
        val background: Int,
        val reason: String
    )

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        Ge360Brand.sync(requireContext())
         view.findViewById<TextView>(R.id.homeDate).text =
            SimpleDateFormat("EEEE d MMMM", Locale.ITALY).format(Date())
                .replaceFirstChar { it.uppercase() }

        view.findViewById<TextView>(R.id.openJobsites).setOnClickListener { openModule("cantieri") }
        view.findViewById<TextView>(R.id.openExpenses).setOnClickListener { openModule("spese") }
        view.findViewById<TextView>(R.id.openOperationalDay).setOnClickListener { openModule("piano-giornata") }
        view.findViewById<TextView>(R.id.openTomorrow).setOnClickListener {
            startActivity(Intent(requireContext(), TomorrowActivity::class.java))
        }
        // Ogni giorno servono le cose di oggi; conti e andamento restano a un tocco.
        val weekly = view.findViewById<View>(R.id.weeklySection)
        view.findViewById<TextView>(R.id.toggleWeekly).setOnClickListener { toggle ->
            val open = weekly.visibility != View.VISIBLE
            weekly.visibility = if (open) View.VISIBLE else View.GONE
            (toggle as TextView).text = if (open) "Conti e andamento  ▴" else "Conti e andamento  ▾"
        }

        renderModules(view)
    }

    override fun onResume() {
        super.onResume()
        refreshDashboard()
    }

    override fun onDestroyView() {
        dashboardLoader.cancel()
        syncLoader.cancel()
        super.onDestroyView()
    }

    private fun refreshDashboard() {
        val root = view ?: return
        val context = requireContext().applicationContext
        val status = root.findViewById<TextView>(R.id.homeStatus)
        status.text = "Aggiornamento dati…"
        status.setOnClickListener(null)
        renderInsights(root)
        root.findViewById<LinearLayout>(R.id.dailySitesContainer)?.let { slot ->
            val sites = (slot.getChildAt(0) as? DailySitesView) ?: DailySitesView(requireContext()).also { slot.addView(it) }
            sites.refresh()
        }
        syncLoader.submit(work = { FieldSync.run(context) }) { outcome ->
            if (view === root) outcome.onSuccess { renderInsights(root, it) }
        }
        dashboardLoader.submit(work = { loadDashboard(context) }) { outcome ->
            if (view === root) outcome.onSuccess { renderDashboard(root,it) }.onFailure {
                status.text = "Dati non aggiornati · tocca per riprovare"
                status.setOnClickListener { refreshDashboard() }
            }
        }
    }

    private fun loadDashboard(context: Context): DashboardData {
        val (jobsites,counts) = JobsiteStore(context).use { it.list() to it.counts() }
        val businessRows = FinanceStore(context).use { it.all() }
            .filter { it.scope == FinanceScope.BUSINESS }
            .sortedWith(compareByDescending<FinanceRecord> { it.date }.thenByDescending { it.updatedAt })

        val monthKey = YearMonth.now().toString()
        val monthRows = businessRows.filter { it.date.startsWith(monthKey) }
        val estimatesByJob = EstimateStore(context).use { it.dashboardHeaders() }.groupBy { it.jobsiteId }
        val financeByJob = businessRows.filter { it.jobsiteId.isNotBlank() }.groupBy { it.jobsiteId }
        val (reportsByJob,labor) = DailyStore(context).use {
            it.reports(1000).groupBy { row -> row.jobsiteId } to
                it.dashboardLabor(jobsites.map { row -> row.ge360Id }.toSet(),System.currentTimeMillis())
        }

        val snapshots = jobsites.map { job ->
            buildSnapshot(
                job = job,
                estimates = estimatesByJob[job.ge360Id].orEmpty(),
                finance = financeByJob[job.ge360Id].orEmpty(),
                reports = reportsByJob[job.ge360Id].orEmpty(),
                labor = labor[job.ge360Id] ?: DailyStore.DashboardLabor()
            )
        }
        return DashboardData(jobsites,counts,businessRows,monthRows,snapshots,
            runCatching { AgendaStore(context).list() })
    }

    private fun renderDashboard(root: View, data: DashboardData) {
        val (jobsites,counts,businessRows,monthRows,snapshots,agenda) = data
        val active = counts[JobsiteStore.STATUS_ACTIVE] ?: 0
        val scheduled = counts[JobsiteStore.STATUS_SCHEDULED] ?: 0
        val totalIncome = businessRows.filter { it.type == FinanceType.INCOME }.sumOf { it.amount }
        val monthExpense = monthRows.filter { it.type == FinanceType.EXPENSE }.sumOf { it.amount }
        val activeSnapshots = snapshots.filter {
            it.job.status == JobsiteStore.STATUS_ACTIVE || it.job.status == JobsiteStore.STATUS_SCHEDULED
        }
        val projectMargin = activeSnapshots.mapNotNull { it.margin }.sum()
        val critical = activeSnapshots.count { it.health.label == "CRITICO" }
        val attention = activeSnapshots.count { it.health.label == "ATTENZIONE" }

        root.findViewById<TextView>(R.id.homeStatus).text = buildString {
            append("$active in corso · $scheduled programmati")
            if (critical > 0) append(" · $critical critici")
            else if (attention > 0) append(" · $attention da controllare")
            else append(" · situazione regolare")
        }

        renderAgendaSummary(root,agenda)
        renderKpis(root, active, totalIncome, monthExpense, projectMargin, activeSnapshots)
        renderPriorityJobs(root, snapshots)
        renderAlerts(root, snapshots, businessRows)
        renderJobsiteStats(root, counts, jobsites.size)
        renderCashflow(root, businessRows)
        renderExpenseCategories(root, monthRows)
        renderRecentMovements(root, businessRows)
    }

    private fun buildSnapshot(
        job: JobsiteRecord,
        estimates: List<EstimateRecord>,
        finance: List<FinanceRecord>,
        reports: List<DailyReport>,
        labor: DailyStore.DashboardLabor
    ): JobSnapshot {
        val estimate = preferredEstimate(estimates)
        val income = finance.filter { it.type == FinanceType.INCOME }.sumOf { it.amount }
        val directExpense = finance.filter { it.type == FinanceType.EXPENSE }.sumOf { it.amount }
        val laborCost = labor.cost
        val laborMinutes = labor.minutes
        val lastReport = reports.maxByOrNull { it.workDate }
        val dateProgress = timeProgress(job)
        val daysLeft = targetDaysLeft(job)
        val totalCost = directExpense + laborCost
        val health = calculateHealth(job, estimate, totalCost, lastReport, daysLeft)

        return JobSnapshot(
            job = job,
            estimate = estimate,
            income = income,
            directExpense = directExpense,
            laborCost = laborCost,
            laborMinutes = laborMinutes,
            lastReport = lastReport,
            dateProgress = dateProgress,
            daysLeft = daysLeft,
            health = health
        )
    }

    private fun preferredEstimate(rows: List<EstimateRecord>): EstimateRecord? {
        if (rows.isEmpty()) return null
        val approvedStatuses = setOf(
            EstimateStatuses.ACCEPTED,
            EstimateStatuses.IN_PROGRESS,
            EstimateStatuses.COMPLETED
        )
        return rows
            .filter { it.status in approvedStatuses && it.finalTotal > 0.0 }
            .maxByOrNull { it.updatedAt }
    }

    private fun calculateHealth(
        job: JobsiteRecord,
        estimate: EstimateRecord?,
        totalCost: Double,
        lastReport: DailyReport?,
        daysLeft: Long?
    ): Health {
        if (job.status == JobsiteStore.STATUS_PAUSED) {
            return Health("ATTENZIONE", Ge360Brand.Warning, Ge360Brand.WarningSoft, "Cantiere sospeso")
        }

        if (job.status != JobsiteStore.STATUS_ACTIVE && job.status != JobsiteStore.STATUS_SCHEDULED) {
            return Health("INFO", Ge360Brand.TextSecondary, Ge360Brand.SurfaceWarm, "Stato ${job.status}")
        }

        val budget = estimate?.finalTotal ?: 0.0
        if (budget > 0.0 && totalCost > budget) {
            return Health("CRITICO", Ge360Brand.Danger, Ge360Brand.DangerSoft, "Costi oltre il valore del preventivo")
        }
        if (daysLeft != null && daysLeft < 0 && job.status == JobsiteStore.STATUS_ACTIVE) {
            return Health("CRITICO", Ge360Brand.Danger, Ge360Brand.DangerSoft, "Data prevista superata")
        }
        if (budget > 0.0 && totalCost >= budget * 0.85) {
            return Health("ATTENZIONE", Ge360Brand.Warning, Ge360Brand.WarningSoft, "Costi oltre l'85% del preventivo")
        }

        val daysSinceReport = lastReport?.workDate?.let { safeDate(it) }
            ?.let { ChronoUnit.DAYS.between(it, LocalDate.now()) }

        if (
            job.status == JobsiteStore.STATUS_ACTIVE &&
            (lastReport == null || (daysSinceReport != null && daysSinceReport >= 4))
        ) {
            return Health("ATTENZIONE", Ge360Brand.Warning, Ge360Brand.WarningSoft, "Rapportino non aggiornato")
        }

        if (estimate == null) {
            return Health("DATI MANCANTI", Ge360Brand.TextSecondary, Ge360Brand.SurfaceWarm, "Manca un preventivo accettato collegato")
        }

        return Health("OK", Ge360Brand.Success, Ge360Brand.SuccessSoft, "Costi e scadenze sotto controllo")
    }

    /** Optional summary in the full dashboard, never in the protected bootstrap Home. */
    private fun renderAgendaSummary(root: View, agenda: Result<List<AgendaEntry>>) {
        val container = root.findViewById<LinearLayout>(R.id.agendaTodayContainer)
        container.removeAllViews()
        val rows = agenda.getOrElse {
            container.addView(createAlertCard(
                "Agenda da verificare", "I dati locali non sono stati modificati. Apri Note e Agenda per maggiori dettagli.",
                "agenda", Ge360Brand.WarningSoft))
            return
        }
        val now = System.currentTimeMillis()
        val todayEnd = AgendaCalendar.nextDay(now)
        val due = rows.filter {
            it.kind != AgendaEntry.NOTE && !it.completed && it.dueAt > 0 && it.dueAt < todayEnd
        }.sortedBy { it.dueAt }
        container.addView(sectionLead("Note e Agenda", if (due.isEmpty())
            "Niente in scadenza oggi · apri per scrivere una nota" else
            due.size.toString() + " impegni da seguire oggi o in ritardo"))
        if (due.isEmpty()) {
            container.addView(createAlertCard(
                "Apri la tua agenda", "Nuove note, sopralluoghi e attività in un solo posto.",
                "agenda", Ge360Brand.ForestSoft))
        } else {
            due.take(3).forEach { item ->
                container.addView(createAlertCard(
                    if (item.scope == AgendaEntry.PRIVATE) "Promemoria privato" else item.title,
                    if (item.dueAt < now) "Da controllare · già in scadenza" else
                        SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(item.dueAt)),
                    "agenda", if (item.priority == AgendaEntry.HIGH) Ge360Brand.WarningSoft else Ge360Brand.ForestSoft))
            }
            if (due.size > 3) container.addView(createAlertCard(
                "Altri impegni", (due.size - 3).toString() + " attività o appuntamenti da vedere",
                "agenda", Ge360Brand.ForestSoft))
        }
    }

    private fun renderKpis(
        root: View,
        active: Int,
        totalIncome: Double,
        monthExpense: Double,
        projectMargin: Double,
        activeSnapshots: List<JobSnapshot>
    ) {
        val container = root.findViewById<LinearLayout>(R.id.dashboardKpiContainer)
        container.removeAllViews()
        val quotedJobs = activeSnapshots.count { it.estimate != null }

        container.addView(createKpiCard("CANTIERI", active.toString(), "attivi adesso", "cantieri", Ge360Brand.WarningSoft))
        container.addView(createKpiCard("INCASSI", money(totalIncome), "movimenti aziendali", "spese", Ge360Brand.SuccessSoft))
        container.addView(createKpiCard("USCITE MESE", money(monthExpense), "mese corrente", "spese", Ge360Brand.DangerSoft))
        container.addView(
            createKpiCard(
                "MARGINE",
                if (quotedJobs > 0) money(projectMargin) else "—",
                if (quotedJobs > 0) "$quotedJobs cantieri con preventivo" else "collega preventivi accettati",
                "preventivi",
                if (projectMargin >= 0) Ge360Brand.ForestSoft else Ge360Brand.DangerSoft
            )
        )
    }

    private fun renderPriorityJobs(root: View, snapshots: List<JobSnapshot>) {
        val container = root.findViewById<LinearLayout>(R.id.jobsiteFinanceContainer)
        container.removeAllViews()

        val relevant = snapshots
            .filter {
                it.job.status == JobsiteStore.STATUS_ACTIVE ||
                    it.job.status == JobsiteStore.STATUS_SCHEDULED ||
                    it.health.label == "CRITICO" ||
                    it.health.label == "ATTENZIONE"
            }
            .sortedWith(
                compareBy<JobSnapshot> {
                    when (it.health.label) {
                        "CRITICO" -> 0
                        "ATTENZIONE" -> 1
                        "DATI MANCANTI" -> 2
                        else -> 3
                    }
                }.thenBy {
                    when (it.job.status) {
                        JobsiteStore.STATUS_ACTIVE -> 0
                        JobsiteStore.STATUS_SCHEDULED -> 1
                        else -> 2
                    }
                }.thenBy { it.daysLeft ?: Long.MAX_VALUE }
            )
            .take(6)

        if (relevant.isEmpty()) {
            container.addView(emptyState("Nessun cantiere da mostrare", "I cantieri attivi e programmati compariranno qui con costi, ore, margine e scadenze."))
            return
        }

        relevant.forEachIndexed { index, snapshot ->
            if (index > 0) container.addView(space(dp(10)))
            container.addView(createJobHealthCard(snapshot))
        }
    }

    private fun renderAlerts(root: View, snapshots: List<JobSnapshot>, businessRows: List<FinanceRecord>) {
        val container = root.findViewById<LinearLayout>(R.id.alertsContainer)
        container.removeAllViews()

        val critical = snapshots.filter { it.health.label == "CRITICO" }
        val warnings = snapshots.filter { it.health.label == "ATTENZIONE" }
        val missing = snapshots.filter {
            it.health.label == "DATI MANCANTI" &&
                (it.job.status == JobsiteStore.STATUS_ACTIVE || it.job.status == JobsiteStore.STATUS_SCHEDULED)
        }
        val unassignedExpenses = businessRows.count { it.type == FinanceType.EXPENSE && it.jobsiteId.isBlank() }

        var added = 0

        critical.take(2).forEach {
            container.addView(createAlertCard("🔴  ${it.job.displayTitle()}", it.health.reason, "cantieri", Ge360Brand.DangerSoft))
            added++
        }

        warnings.take(max(0, 3 - added)).forEach {
            container.addView(createAlertCard("🟠  ${it.job.displayTitle()}", it.health.reason, "cantieri", Ge360Brand.WarningSoft))
            added++
        }

        if (added < 3 && missing.isNotEmpty()) {
            container.addView(
                createAlertCard(
                    "⚪  ${missing.size} cantier${if (missing.size == 1) "e" else "i"} senza preventivo accettato",
                    "Collega il preventivo per calcolare budget e margine reale.",
                    "preventivi",
                    Ge360Brand.SurfaceWarm
                )
            )
            added++
        }

        if (added < 3 && unassignedExpenses > 0) {
            container.addView(
                createAlertCard(
                    "↗  $unassignedExpenses uscit${if (unassignedExpenses == 1) "a" else "e"} non associat${if (unassignedExpenses == 1) "a" else "e"}",
                    "Collegale ai cantieri: altrimenti il margine del lavoro risulta falsato.",
                    "spese",
                    Ge360Brand.ForestSoft
                )
            )
            added++
        }

        if (added == 0) {
            container.addView(createAlertCard("✓  Nessuna urgenza evidente", "I dati registrati non mostrano scadenze superate o costi fuori controllo.", "cantieri", Ge360Brand.SuccessSoft))
        }
    }

    private fun renderJobsiteStats(root: View, counts: Map<String, Int>, total: Int) {
        val container = root.findViewById<LinearLayout>(R.id.jobsiteStatsContainer)
        container.removeAllViews()
        container.addView(sectionLead("Portafoglio lavori", "$total cantieri registrati"))

        val states = listOf(
            Triple(JobsiteStore.STATUS_ACTIVE, Ge360Brand.Accent, "In lavorazione adesso"),
            Triple(JobsiteStore.STATUS_SCHEDULED, Ge360Brand.TechnicalBlue, "In partenza"),
            Triple(JobsiteStore.STATUS_ESTIMATE, Ge360Brand.Warning, "Preventivo aperto"),
            Triple(JobsiteStore.STATUS_INSPECTION, Ge360Brand.TextSecondary, "Da sopralluogo"),
            Triple(JobsiteStore.STATUS_PAUSED, Ge360Brand.Danger, "Da sbloccare"),
            Triple(JobsiteStore.STATUS_COMPLETED, Ge360Brand.Success, "Conclusi")
        )

        states.forEachIndexed { index, (status, color, subtitle) ->
            if (index > 0) container.addView(divider())
            container.addView(createStatusRow(status, subtitle, counts[status] ?: 0, max(total, 1), color))
        }
        container.setOnClickListener { openModule("cantieri") }
    }

    private fun renderCashflow(root: View, businessRows: List<FinanceRecord>) {
        val container = root.findViewById<LinearLayout>(R.id.cashflowContainer)
        container.removeAllViews()

        val now = YearMonth.now()
        val months = (5 downTo 0).map { now.minusMonths(it.toLong()) }
        val monthFormatter = DateTimeFormatter.ofPattern("MMM", Locale.ITALY)
        val totals = months.map { month ->
            val key = month.toString()
            val rows = businessRows.filter { it.date.startsWith(key) }
            val income = rows.filter { it.type == FinanceType.INCOME }.sumOf { it.amount }
            val expense = rows.filter { it.type == FinanceType.EXPENSE }.sumOf { it.amount }
            Triple(month, income, expense)
        }
        val maxValue = totals.maxOfOrNull { max(it.second, it.third) }?.coerceAtLeast(1.0) ?: 1.0

        container.addView(sectionLead("Entrate e uscite", "Ultimi 6 mesi · confronto movimenti aziendali"))

        if (totals.all { it.second == 0.0 && it.third == 0.0 }) {
            container.addView(emptyState("Dati insufficienti per il trend", "Il grafico inizierà a popolarsi con le prossime entrate e uscite aziendali."))
            return
        }

        totals.forEach { (month, income, expense) ->
            container.addView(
                createCashflowMonthRow(
                    month.format(monthFormatter).replaceFirstChar { it.uppercase() },
                    income,
                    expense,
                    maxValue
                )
            )
        }

        container.setOnClickListener { openModule("spese") }
    }

    private fun renderExpenseCategories(root: View, monthRows: List<FinanceRecord>) {
        val container = root.findViewById<LinearLayout>(R.id.categoryStatsContainer)
        container.removeAllViews()
        val expenses = monthRows.filter { it.type == FinanceType.EXPENSE }
        val total = expenses.sumOf { it.amount }

        container.addView(sectionLead("Dove stanno andando i soldi", "Questo mese · ${money(total)}"))

        val grouped = expenses
            .groupBy { it.category.ifBlank { "Altro" } }
            .mapValues { (_, rows) -> rows.sumOf { it.amount } }
            .toList()
            .sortedByDescending { it.second }
            .take(6)

        if (grouped.isEmpty()) {
            container.addView(emptyState("Nessuna uscita questo mese", "Le categorie appariranno qui appena registri una spesa aziendale."))
            return
        }

        val maxValue = grouped.maxOf { it.second }.coerceAtLeast(1.0)
        grouped.forEach { (category, value) -> container.addView(createCategoryRow(category, value, maxValue)) }
        container.setOnClickListener { openModule("spese") }
    }

    private fun renderRecentMovements(root: View, businessRows: List<FinanceRecord>) {
        val container = root.findViewById<LinearLayout>(R.id.recentMovementsContainer)
        container.removeAllViews()
        val rows = businessRows.take(5)

        if (rows.isEmpty()) {
            container.addView(emptyState("Ancora nessun movimento", "Entrate e uscite aziendali compariranno qui in ordine di data."))
            return
        }

        rows.forEachIndexed { index, record ->
            if (index > 0) container.addView(divider())
            container.addView(createMovementRow(record))
        }
        container.setOnClickListener { openModule("spese") }
    }

    private fun createJobHealthCard(snapshot: JobSnapshot): View {
        val context = requireContext()
        val estimate = snapshot.estimate
        val margin = snapshot.margin
        val marginPercent = snapshot.marginPercent

        return MaterialCardView(context).apply {
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = (Ge360Brand.Border)
            setCardBackgroundColor(Ge360Brand.Surface)
            rippleColor = geFeedbackColor(Ge360Brand.Text)
            isClickable = true
            isFocusable = true
            setOnClickListener { openModule("cantieri") }

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15))

                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL

                    addView(TextView(context).apply {
                        text = snapshot.health.label
                        textSize = GeType.CAPTION
                        setTextColor((snapshot.health.color))
                        setTypeface(typeface, Typeface.BOLD)
                        background = roundedBackground(snapshot.health.background, 10f)
                        setPadding(dp(9), dp(5), dp(9), dp(5))
                    })

                    addView(TextView(context).apply {
                        text = snapshot.job.status
                        textSize = GeType.CAPTION
                        setTextColor((Ge360Brand.TextSecondary))
                        gravity = Gravity.END
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                })

                addView(TextView(context).apply {
                    text = snapshot.job.displayTitle()
                    textSize = 18f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(11), 0, 0)
                })

                val subtitle = listOf(snapshot.job.code, snapshot.job.address).filter { it.isNotBlank() }.joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    addView(TextView(context).apply {
                        text = subtitle
                        textSize = GeType.BODY_SM
                        setTextColor((Ge360Brand.TextSecondary))
                        setPadding(0, dp(3), 0, 0)
                    })
                }

                addView(space(dp(13)))
                addView(metricGridRow("PREVENTIVO", estimate?.let { money(it.finalTotal) } ?: "—", "INCASSATO", money(snapshot.income)))
                addView(space(dp(10)))
                addView(metricGridRow("COSTI DIRETTI", money(snapshot.directExpense), "MANODOPERA", money(snapshot.laborCost)))
                addView(space(dp(10)))
                addView(
                    metricGridRow(
                        "MARGINE STIMATO",
                        margin?.let { money(it) } ?: "—",
                        "ORE LAVORATE",
                        formatMinutes(snapshot.laborMinutes),
                        leftValueColor = if ((margin ?: 0.0) < 0.0) Ge360Brand.Danger else Ge360Brand.Success
                    )
                )

                snapshot.dateProgress?.let { progress ->
                    addView(space(dp(14)))
                    addView(TextView(context).apply {
                        text = buildString {
                            append("TEMPO CANTIERE · $progress%")
                            snapshot.daysLeft?.let {
                                append(
                                    when {
                                        it > 1 -> " · $it giorni alla scadenza"
                                        it == 1L -> " · 1 giorno alla scadenza"
                                        it == 0L -> " · scade oggi"
                                        else -> " · ${-it} giorni oltre la data prevista"
                                    }
                                )
                            }
                        }
                        textSize = GeType.CAPTION
                        setTextColor((Ge360Brand.TextSecondary))
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    addView(progressBar(progress, if ((snapshot.daysLeft ?: 1) < 0) Ge360Brand.Danger else Ge360Brand.Accent))
                }

                addView(TextView(context).apply {
                    text = snapshot.health.reason
                    textSize = GeType.BODY_SM
                    setTextColor((snapshot.health.color))
                    setPadding(0, dp(11), 0, 0)
                    setTypeface(typeface, Typeface.BOLD)
                })

                val reportText = snapshot.lastReport?.let { "Ultimo rapportino: ${formatIsoDate(it.workDate)}" } ?: "Nessun rapportino giornaliero"
                addView(TextView(context).apply {
                    text = reportText
                    textSize = GeType.CAPTION
                    setTextColor((Ge360Brand.TextSecondary))
                    setPadding(0, dp(3), 0, 0)
                })

                marginPercent?.let {
                    addView(TextView(context).apply {
                        text = "Margine teorico ${String.format(Locale.ITALY, "%.1f", it)}% sul preventivo"
                        textSize = GeType.CAPTION
                        setTextColor((Ge360Brand.TextSecondary))
                        setPadding(0, dp(2), 0, 0)
                    })
                }
            })
        }
    }

    private fun metricGridRow(
        leftLabel: String,
        leftValue: String,
        rightLabel: String,
        rightValue: String,
        leftValueColor: Int = Ge360Brand.Text,
        rightValueColor: Int = Ge360Brand.Text
    ): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            val stacked = GeVisualPolicy.stackedHeader(resources.configuration.screenWidthDp, resources.configuration.fontScale)
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            addView(metricCell(leftLabel, leftValue, leftValueColor),
                if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f))
            addView(metricCell(rightLabel, rightValue, rightValueColor),
                (if (stacked) LinearLayout.LayoutParams(-1, -2) else LinearLayout.LayoutParams(0, -2, 1f)).apply {
                    if (stacked) topMargin = dp(GeSpace.SM) else marginStart = dp(GeSpace.MD)
                })
        }
    }

    private fun metricCell(label: String, value: String, valueColor: Int): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = label
                textSize = GeType.CAPTION
                setTextColor((Ge360Brand.TextSecondary))
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = value
                textSize = 16f
                setTextColor((valueColor))
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, dp(3), 0, 0)
            })
        }
    }

    private fun createKpiCard(label: String, value: String, subtitle: String, module: String, background: Int): View {
        val context = requireContext()
        return MaterialCardView(context).apply {
            radius = dp(18).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = (Ge360Brand.Border)
            setCardBackgroundColor((background))
            layoutParams = LinearLayout.LayoutParams(dp(if (resources.configuration.fontScale > 1.25f) 232 else 180), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(GeSpace.SM) }
            minimumHeight = dp(116)
            rippleColor = geFeedbackColor(Ge360Brand.Text)
            isClickable = true
            isFocusable = true
            setOnClickListener { openModule(module) }

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15))
                addView(TextView(context).apply {
                    text = label
                    textSize = GeType.CAPTION
                    setTextColor((Ge360Brand.TextSecondary))
                    setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(context).apply {
                    text = value
                    textSize = if (value.length > 10) 19f else 25f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                    setPadding(0, dp(7), 0, 0)
                })
                addView(TextView(context).apply {
                    text = subtitle
                    textSize = GeType.CAPTION
                    setTextColor((Ge360Brand.TextSecondary))
                    setPadding(0, dp(3), 0, 0)
                })
            })
        }
    }

    private fun createStatusRow(title: String, subtitle: String, count: Int, total: Int, color: Int): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        text = title
                        textSize = 14f
                        setTextColor((Ge360Brand.Text))
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = subtitle
                        textSize = GeType.CAPTION
                        setTextColor((Ge360Brand.TextSecondary))
                        setPadding(0, dp(2), 0, 0)
                    })
                })
                addView(TextView(context).apply {
                    text = count.toString()
                    textSize = 18f
                    setTextColor((color))
                    setTypeface(typeface, Typeface.BOLD)
                })
            })

            val percent = ((count.toDouble() / total.toDouble()) * 100.0).roundToInt()
            addView(progressBar(percent, color))
        }
    }

    private fun createCashflowMonthRow(label: String, income: Double, expense: Double, maxValue: Double): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(9), 0, dp(9))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = label
                    textSize = 13f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                addView(TextView(context).apply {
                    text = "Entrate ${money(income)} · Uscite ${money(expense)}"
                    textSize = GeType.CAPTION
                    setTextColor((Ge360Brand.TextSecondary))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
            })
            addView(valueBar(income / maxValue, Ge360Brand.Success))
            addView(valueBar(expense / maxValue, Ge360Brand.Danger))
        }
    }

    private fun createCategoryRow(category: String, value: Double, maxValue: Double): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(9), 0, dp(9))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = category
                    textSize = 13f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(context).apply {
                    text = money(value)
                    textSize = 13f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                })
            })
            addView(valueBar(value / maxValue, Ge360Brand.Accent))
        }
    }

    private fun createMovementRow(record: FinanceRecord): View {
        val context = requireContext()
        val income = record.type == FinanceType.INCOME
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))

            addView(TextView(context).apply {
                text = if (income) "↓" else "↑"
                textSize = 18f
                setTextColor((if (income) Ge360Brand.Success else Ge360Brand.Danger))
                gravity = Gravity.CENTER
                background = roundedBackground(if (income) Ge360Brand.SuccessSoft else Ge360Brand.DangerSoft, 12f)
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
            })

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(11) }
                addView(TextView(context).apply {
                    text = record.category.ifBlank { if (income) "Entrata" else "Uscita" }
                    textSize = 14f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(context).apply {
                    text = listOf(record.jobsiteTitle, record.note, formatIsoDate(record.date)).filter { it.isNotBlank() }.take(2).joinToString(" · ")
                    textSize = GeType.CAPTION
                    setTextColor((Ge360Brand.TextSecondary))
                    setPadding(0, dp(2), 0, 0)
                    maxLines = 1
                })
            })

            addView(TextView(context).apply {
                text = "${if (income) "+" else "-"}${money(record.amount)}"
                textSize = 14f
                setTextColor((if (income) Ge360Brand.Success else Ge360Brand.Danger))
                setTypeface(typeface, Typeface.BOLD)
            })
        }
    }

    private fun createAlertCard(title: String, subtitle: String, module: String, background: Int): View {
        val context = requireContext()
        return MaterialCardView(context).apply {
            radius = dp(15).toFloat()
            cardElevation = 0f
            strokeWidth = 0
            setCardBackgroundColor((background))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
            rippleColor = geFeedbackColor(Ge360Brand.Text)
            isClickable = true
            isFocusable = true
            setOnClickListener { openModule(module) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14))
                addView(TextView(context).apply {
                    text = title
                    textSize = 14f
                    setTextColor((Ge360Brand.Text))
                    setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(context).apply {
                    text = subtitle
                    textSize = GeType.BODY_SM
                    setTextColor((Ge360Brand.TextSecondary))
                    setPadding(0, dp(4), 0, 0)
                })
            })
        }
    }

    /** Consigli preparati dalle IA sul server, con risposta che torna indietro (due vie). */
    private fun renderInsights(root: View, status: FieldSync.Status? = null) {
        val container = root.findViewById<LinearLayout>(R.id.agentInsightsContainer) ?: return
        val context = requireContext()
        val cache = AgentInsightCache(context.applicationContext)
        val now = System.currentTimeMillis()
        val rows = AgentInsight.forToday(cache.insights(), cache.handled(), now)
        container.removeAllViews()
        container.addView(sectionLead("DAL SERVER",
            when {
                status != null && status.error.isNotBlank() -> status.error
                cache.lastSync() > 0 -> "Aggiornato alle " + SimpleDateFormat("HH:mm", Locale.ITALY).format(Date(cache.lastSync())) +
                    (status?.pendingEvents?.takeIf { it > 0 }?.let { " · $it dati in coda" } ?: "")
                else -> "Le IA locali preparano qui i consigli del giorno"
            }))
        if (rows.isEmpty()) {
            container.addView(emptyState("Nessun consiglio per ora", "Quando le IA trovano qualcosa da fare o da comprare, compare qui."))
            return
        }
        rows.forEach { insight ->
            val color = when (insight.priority) { 1 -> Ge360Brand.DangerSoft; 2 -> Ge360Brand.WarningSoft; else -> Ge360Brand.SurfaceWarm }
            container.addView(MaterialCardView(context).apply {
                radius = dp(15).toFloat()
                cardElevation = 0f
                strokeWidth = 0
                setCardBackgroundColor(color)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14))
                    addView(TextView(context).apply {
                        text = insight.title
                        textSize = 14f
                        setTextColor(Ge360Brand.Text)
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    if (insight.detail.isNotBlank()) addView(TextView(context).apply {
                        text = insight.detail
                        textSize = GeType.BODY_SM
                        setTextColor(Ge360Brand.TextSecondary)
                        setPadding(0, dp(4), 0, 0)
                    })
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(8), 0, 0)
                        fun action(label: String, outcome: String) = TextView(context).apply {
                            text = label
                            textSize = 14f
                            minHeight = dp(48)
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(0, 0, dp(22), 0)
                            setTextColor(Ge360Brand.PrimaryDark)
                            setTypeface(typeface, Typeface.BOLD)
                            setOnClickListener {
                                cache.answer(insight.id, outcome)
                                renderInsights(root, status)
                                com.google.android.material.snackbar.Snackbar
                                    .make(root, if (outcome == InsightFeedback.DONE) "Segnato come fatto" else "Consiglio nascosto",
                                        com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                                    .setAction("Annulla") { cache.undo(insight.id); renderInsights(root, status) }
                                    .show()
                            }
                        }
                        addView(action("✓ Fatto", InsightFeedback.DONE))
                        addView(action("Non serve", InsightFeedback.DISMISSED))
                    })
                })
            })
        }
    }

    private fun sectionLead(title: String, subtitle: String): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(7))
            addView(TextView(context).apply {
                text = title
                textSize = 15f
                setTextColor((Ge360Brand.Text))
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = GeType.CAPTION
                setTextColor((Ge360Brand.TextSecondary))
                setPadding(0, dp(2), 0, 0)
            })
        }
    }

    private fun emptyState(title: String, subtitle: String): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(8))
            addView(TextView(context).apply {
                text = title
                textSize = 14f
                setTextColor((Ge360Brand.Text))
                setTypeface(typeface, Typeface.BOLD)
            })
            addView(TextView(context).apply {
                text = subtitle
                textSize = GeType.BODY_SM
                setTextColor((Ge360Brand.TextSecondary))
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun progressBar(percent: Int, color: Int): View {
        val context = requireContext()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(7), 0, 0)
            addView(View(context).apply { background = roundedBackground(color, 4f) }, LinearLayout.LayoutParams(0, dp(6), percent.coerceIn(0, 100).toFloat()))
            addView(View(context).apply { background = roundedBackground(Ge360Brand.Border, 4f) }, LinearLayout.LayoutParams(0, dp(6), (100 - percent.coerceIn(0, 100)).toFloat()))
        }
    }

    private fun valueBar(ratio: Double, color: Int): View {
        val context = requireContext()
        val percent = (ratio.coerceIn(0.0, 1.0) * 100).roundToInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(5), 0, 0)
            addView(View(context).apply { background = roundedBackground(color, 4f) }, LinearLayout.LayoutParams(0, dp(5), percent.coerceAtLeast(1).toFloat()))
            addView(View(context).apply { background = roundedBackground(Ge360Brand.Border, 4f) }, LinearLayout.LayoutParams(0, dp(5), (100 - percent.coerceAtLeast(1)).coerceAtLeast(0).toFloat()))
        }
    }

    private fun divider(): View = View(requireContext()).apply {
        setBackgroundColor((Ge360Brand.Border))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    private fun space(height: Int): View = View(requireContext()).apply {
        layoutParams = LinearLayout.LayoutParams(1, height)
    }

    private fun roundedBackground(color: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp.toInt()).toFloat()
        setColor((color))
    }

    private fun renderModules(root: View) {
        val container = root.findViewById<LinearLayout>(R.id.moduleContainer)
        container.removeAllViews()
        modules.forEach { container.addView(createModuleCard(it)) }
    }

    private fun createModuleCard(module: Ge360Module): View {
        val context = requireContext()
        return MaterialCardView(context).apply {
            radius = dp(16).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = (Ge360Brand.Border)
            setCardBackgroundColor(Ge360Brand.Surface)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
            rippleColor = geFeedbackColor(Ge360Brand.Text)
            isClickable = module.enabled
            isFocusable = module.enabled
            setOnClickListener { if (module.enabled) openModule(module.id) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        text = module.title
                        textSize = 15f
                        setTextColor((Ge360Brand.Text))
                        setTypeface(typeface, Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = module.subtitle
                        textSize = GeType.BODY_SM
                        setTextColor((Ge360Brand.TextSecondary))
                        setPadding(0, dp(3), 0, 0)
                        })
                })
                addView(TextView(context).apply {
                    text = "›"
                    textSize = 24f
                    setTextColor((Ge360Brand.Accent))
                    setPadding(dp(10), 0, 0, 0)
                })
            })
        }
    }

    private fun openModule(id: String) {
        // Un solo Jarvis: quello con cui si parla sta nel modulo principale.
        if (id == "jarvis") return startActivity(Intent().setClassName(requireContext(), "it.edilmilan.ge360.TalkActivity"))
        val target = when (id) {
            "clienti" -> ClientsActivity::class.java
            "agenda" -> AgendaActivity::class.java
            "piano-giornata" -> OperationalDayActivity::class.java
            "piano-settimana" -> WeeklySitePlannerActivity::class.java
            "cantieri" -> JobsitesActivity::class.java
            "giornata" -> DailyWorkActivity::class.java
            "preventivi" -> EstimatesActivity::class.java
            "spese" -> ExpensesActivity::class.java
            "scanner" -> ScannerActivity::class.java
            "attrezzi" -> ToolsHubActivity::class.java
            "galleria" -> GalleryActivity::class.java
            "messaggi" -> MessagesActivity::class.java
            "fisco" -> FiscalActivity::class.java
            "marketing" -> MarketingActivity::class.java
            "backup" -> BackupActivity::class.java
            else -> null
        } ?: return
        startActivity(Intent(requireContext(), target))
    }

    private fun timeProgress(job: JobsiteRecord): Int? {
        val start = safeDate(job.startDate) ?: return null
        val end = safeDate(job.targetEndDate) ?: return null
        val total = ChronoUnit.DAYS.between(start, end).coerceAtLeast(1)
        val elapsed = ChronoUnit.DAYS.between(start, LocalDate.now())
        return ((elapsed.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
    }

    private fun targetDaysLeft(job: JobsiteRecord): Long? =
        safeDate(job.targetEndDate)?.let { ChronoUnit.DAYS.between(LocalDate.now(), it) }

    private fun safeDate(value: String): LocalDate? =
        runCatching { LocalDate.parse(value.trim()) }.getOrNull()

    private fun formatIsoDate(value: String): String {
        val date = safeDate(value) ?: return value
        return runCatching { date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)) }.getOrDefault(value)
    }

    private fun formatMinutes(minutes: Long): String {
        if (minutes <= 0) return "0 h"
        val hours = minutes / 60
        val rest = minutes % 60
        return if (rest == 0L) "$hours h" else "$hours h ${rest}m"
    }

    private fun money(value: Double): String = currency.format(value)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
