package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.CheckBox
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.geActionBar
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.giornata.PersonnelAssignment
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.agenda.AgendaActivity
import it.edilmilan.ge360.agenda.AgendaDayPlan
import it.edilmilan.ge360.agenda.AgendaDaySnapshot
import it.edilmilan.ge360.agenda.AgendaSourceProjection
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.agenda.OperationalDayActivity
import it.edilmilan.ge360.agenda.OperationsPlanningActivity
import it.edilmilan.ge360.agenda.CrewPlannerActivity
import it.edilmilan.ge360.agenda.WeeklySitePlannerActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.geActionTile
import it.edilmilan.ge360.core.common.ui.geResponsiveTiles
import it.edilmilan.ge360.core.common.ui.geCompactHeader
import it.edilmilan.ge360.core.common.ui.GeRadius
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.applyGe360Subtitle
import it.edilmilan.ge360.core.common.ui.applyGe360Title
import it.edilmilan.ge360.core.common.ui.brandRounded
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.core.common.ui.GeReadLoader
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsPlanningState
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import it.edilmilan.ge360.centrocantiere.QuickCapturePolicy
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.cantieri.JobsitesActivity
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.WorkSession
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.giornata.DailyWorkActivity
import it.edilmilan.ge360.jarvis.ProactiveAlertsActivity
import it.edilmilan.ge360.jarvis.JarvisActivity
import it.edilmilan.ge360.scanner.ScannerActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Oggi": la schermata che si apre per prima.
 *
 * Sostituisce la Home a catalogo. Quella elencava otto moduli numerati, di cui
 * tre erano gia' nella barra in basso, e non diceva niente della giornata: per
 * registrare le ore o scattare una foto servivano tre o quattro tocchi dentro
 * "Altro".
 *
 * Qui il lavoro quotidiano e' un'azione: ore e timer nella scheda operativa,
 * creazione diretta di preventivi e rilievi, foto, spese e scansioni. La barra
 * principale apre gli archivi, mentre le azioni rapide aprono la creazione.
 *
 * **Vincolo di avvio.** Come la vecchia `SafeHomeFragment`, niente su questa
 * schermata apre SQLite prima del primo frame: titolo, azioni e collegamenti si
 * disegnano senza leggere nulla. Il piano del giorno arriva dopo, in background
 * e dentro runCatching per ogni fonte, quindi un modulo rotto o dati legacy
 * lasciano la schermata perfettamente usabile invece di impedire l'avvio.
 *
 * Il piano del giorno riusa [AgendaDayPlan], non lo riscrive: la vista completa
 * resta [OperationalDayActivity].
 */
class TodayFragment : Fragment() {

    private lateinit var operationsBody: LinearLayout
    private var operationsRead: OperationsBoardRead? = null
    private var operationsBusy = false
    private var quickCaptureDialog: androidx.appcompat.app.AlertDialog? = null
    private var completedExpanded = false
    private val expandedOperationsSites = mutableSetOf<String>()
    private var lastCompleted: OperationsWorkflowItem? = null
    private lateinit var dayTitle: TextView
    private lateinit var dayBody: LinearLayout
    private lateinit var dayWarning: TextView
    private lateinit var workBody: LinearLayout
    private lateinit var workTitle: TextView
    private lateinit var workDetail: TextView
    private val loader = GeReadLoader<HomeSnapshot>()
    private lateinit var preferences: DashboardPreferences
    private lateinit var dashboard: DashboardPolicy.Layout
    private lateinit var shortcutsBody: LinearLayout
    private lateinit var teamCard: View
    private lateinit var teamBody: LinearLayout
    private lateinit var jarvisCard: View
    private lateinit var organizationCard: View
    private lateinit var dayHeader: TextView
    private var dashboardDate: LocalDate = LocalDate.now()

    private data class HomeSnapshot(
        val plan: AgendaDaySnapshot,
        val operations: OperationsBoardRead?,
        val warnings: List<String>,
        val jobs: List<JobsiteRecord>?,
        val timers: List<WorkSession>?,
        val assignments: List<PersonnelAssignment>?
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                context.dp(GeSpace.LG),
                context.dp(GeSpace.LG),
                context.dp(GeSpace.LG),
                context.dp(104)
            )
        }

        preferences = DashboardPreferences(context)
        dashboard = preferences.load()
        body.addView(buildHeader(context))
        body.addView(buildOperationsCard(context))
        body.addView(context.geActionBar(
            context.geSecondaryButton("Cerca in GE360") { (activity as? MainActivity)?.showUniversalSearch() },
            context.geSecondaryButton("Personalizza") { customizeDashboard() }
        ))
        shortcutsBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(shortcutsBody)
        body.addView(buildDayCard(context))
        body.addView(buildWorkCard(context))
        teamCard = buildTeamCard(context)
        body.addView(teamCard)
        jarvisCard = buildJarvisCard(context)
        body.addView(jarvisCard)
        organizationCard = card(context) {
            addView(context.ge360Eyebrow("Organizzazione"))
            addView(buildShortcuts(context))
        }
        body.addView(organizationCard)
        body.addView(context.geSecondaryButton("Tutti gli strumenti") {
            (activity as? MainActivity)?.showUniversalSearch()
        })
        applyDashboard()

        return ScrollView(context).apply {
            setBackgroundColor(Ge360Brand.Background)
            isFillViewport = true
            clipToPadding = false
            addView(body)
        }
    }

    override fun onResume() {
        super.onResume()
        if (dashboardDate != LocalDate.now()) {
            dashboardDate = LocalDate.now()
            dayHeader.text = formattedDate(dashboardDate)
        }
        loadDay()
    }

    override fun onStop() {
        loader.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        quickCaptureDialog?.dismiss()
        quickCaptureDialog = null
        loader.cancel()
        super.onDestroyView()
    }

    // -----------------------------------------------------------------------
    // Testata
    // -----------------------------------------------------------------------

    private fun formattedDate(today: LocalDate): String =
        runCatching { today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN))
            .replaceFirstChar { it.uppercase() } }.getOrDefault(today.toString())

    private fun buildHeader(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("GE360 ONE · Centro operativo"))
        addView(context.geSignatureText("Oggi", GeType.TITLE, true))
        dayHeader = context.geSignatureText(formattedDate(dashboardDate), GeType.BODY_SM)
        addView(dayHeader)
        addView(context.geSecondaryButton("Riepilogo completo") {
            (activity as? MainActivity)?.openFullDashboard()
        })
    }

    private fun applyDashboard() {
        val context = requireContext()
        shortcutsBody.removeAllViews()
        shortcutsBody.addView(context.ge360Eyebrow("Azioni rapide").apply {
            setPadding(0, context.dp(GeSpace.MD), 0, context.dp(GeSpace.SM))
        })
        dashboard.shortcuts.chunked(2).forEach { group ->
            shortcutsBody.addView(context.geActionBar(*group.map { shortcut ->
                context.geSecondaryButton(shortcut.label) {
                    startActivity(SmartNavigation.intent(context, shortcut.route))
                }
            }.toTypedArray()))
        }
        shortcutsBody.addView(context.geSecondaryButton("Altre azioni") {
            val actions = DashboardPolicy.Shortcut.values().toList()
            context.geSearchChoice("Azioni rapide", actions.map { it.label }) { index ->
                startActivity(SmartNavigation.intent(context, actions[index].route))
            }
        })
        teamCard.visibility = if (dashboard.showTeam) View.VISIBLE else View.GONE
        jarvisCard.visibility = if (dashboard.showJarvis) View.VISIBLE else View.GONE
        organizationCard.visibility = if (dashboard.showOrganization) View.VISIBLE else View.GONE
    }

    private fun customizeDashboard() {
        val context = requireContext()
        var selected = dashboard.shortcuts
        val form = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(8))
        }
        form.addView(context.geSignatureText("Scegli da 1 a 4 azioni. L'ordine segue la selezione.", GeType.BODY_SM))
        DashboardPolicy.Shortcut.values().forEach { shortcut ->
            val choice = CheckBox(context).apply { text = shortcut.label; isChecked = shortcut in selected }
            choice.setOnClickListener {
                val next = DashboardPolicy.toggle(selected, shortcut, choice.isChecked)
                if (choice.isChecked && shortcut !in next) {
                    choice.isChecked = false
                    Toast.makeText(context, "Massimo 4 azioni rapide", Toast.LENGTH_SHORT).show()
                }
                selected = next
            }
            form.addView(choice)
        }
        form.addView(context.geSignatureText("Pannelli facoltativi", GeType.H3, true))
        val team = CheckBox(context).apply { text = "Squadra di oggi"; isChecked = dashboard.showTeam }
        val jarvis = CheckBox(context).apply { text = "Jarvis"; isChecked = dashboard.showJarvis }
        val organization = CheckBox(context).apply { text = "Organizzazione"; isChecked = dashboard.showOrganization }
        listOf(team, jarvis, organization).forEach { form.addView(it) }
        form.addView(context.geSignatureText("Priorità e timer restano sempre visibili.", GeType.BODY_SM))
        val dialog = MaterialAlertDialogBuilder(context).setTitle("Personalizza Oggi")
            .setView(ScrollView(context).apply { addView(form) })
            .setNegativeButton("Annulla", null)
            .setNeutralButton("Ripristina") { _, _ ->
                dashboard = DashboardPolicy.Layout()
                preferences.save(dashboard)
                applyDashboard()
                loadDay()
            }
            .setPositiveButton("Salva", null).create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (selected.isEmpty()) {
                    Toast.makeText(context, "Scegli almeno un'azione", Toast.LENGTH_SHORT).show()
                } else {
                    dashboard = DashboardPolicy.Layout(selected, team.isChecked, jarvis.isChecked, organization.isChecked)
                    preferences.save(dashboard)
                    applyDashboard()
                    dialog.dismiss()
                    loadDay()
                }
            }
        }
        dialog.show()
    }

    // -----------------------------------------------------------------------
    // Piano del giorno
    // -----------------------------------------------------------------------

    private fun card(context: Context, content: LinearLayout.() -> Unit): MaterialCardView =
        MaterialCardView(context).apply {
            applyGe360Card()
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(GeSpace.MD), context.dp(GeSpace.MD),
                    context.dp(GeSpace.MD), context.dp(GeSpace.MD))
                content()
            })
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.MD) }
        }

    private fun buildOperationsCard(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("OPERATIONS · OGGI"))
        addView(context.geSignatureText("Lavagna di cantiere", GeType.H2, true))
        addView(context.geSecondaryButton("Jarvis · briefing operativo") {
            startActivity(Intent(context, JarvisOperationsActivity::class.java))
        })
        addView(context.geSecondaryButton("Rapportino giornaliero") {
            startActivity(Intent(context, DailyReportEngineActivity::class.java))
        })
        addView(context.geSecondaryButton("Logistica · materiali e furgone") {
            startActivity(Intent(context, LogisticsActivity::class.java))
        })
        addView(context.geSecondaryButton("Calendario operativo") {
            startActivity(Intent(context, OperationsPlanningActivity::class.java))
        })
        operationsBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        operationsBody.addView(context.geSignatureText("Lettura lavorazioni…", GeType.BODY_SM))
        addView(operationsBody)
    }

    private fun renderOperations() {
        val context = requireContext()
        operationsBody.removeAllViews()
        val read = operationsRead
        if (read == null) {
            operationsBody.addView(context.geSignatureText("Lavorazioni non verificate. Nessun dato cancellato.", GeType.BODY_SM))
            operationsBody.addView(context.geSecondaryButton("Riprova") { loadDay() })
            return
        }
        val board = read.snapshot
        operationsBody.addView(context.gePrimaryButton("+ Nuova attività") {
            openQuickCapture(read)
        }.apply { isEnabled = !operationsBusy })
        if (board.warnings.isNotEmpty()) operationsBody.addView(context.geSignatureText(
            "Dati parziali · " + board.warnings.joinToString(" · "), GeType.BODY_SM).apply {
            setTextColor(Ge360Brand.Warning)
        })
        operationsBody.addView(context.geSignatureText(
            "${board.todayCount} oggi · ${board.overdueCount} in arretrato · ${board.unplannedCount} senza data",
            GeType.BODY_SM))
        if (board.plannedTodayTotal > 0) operationsBody.addView(context.geSignatureText(
            "Piano di oggi: ${board.plannedTodayDone}/${board.plannedTodayTotal} completate", GeType.BODY_SM))
        if (board.groups.isEmpty()) operationsBody.addView(context.geSignatureText(
            if (board.warnings.isEmpty()) "Nessuna lavorazione aperta per oggi o senza data."
            else "Non tutte le lavorazioni sono state verificate.", GeType.BODY_SM))

        board.groups.forEach { group ->
            operationsBody.addView(card(context) {
                addView(context.geSignatureText(group.site.label + " · " + group.rows.size, GeType.H3, true))
                addView(context.geSecondaryButton("+ Attività") { openQuickCapture(read, group.site.id) }
                    .apply { isEnabled = !operationsBusy })
                val expanded = group.site.id in expandedOperationsSites
                val shown = if (expanded) group.rows else group.rows.take(6)
                shown.forEach { addView(operationsRow(it, false)) }
                if (group.rows.size > 6) addView(context.geSecondaryButton(
                    if (expanded) "Mostra meno" else "Mostra altre ${group.rows.size - 6} attività") {
                    if (expanded) expandedOperationsSites.remove(group.site.id)
                    else expandedOperationsSites.add(group.site.id)
                    renderOperations()
                })
                read.jobs.firstOrNull { it.ge360Id == group.site.id }?.let { job ->
                    addView(context.geSecondaryButton("Apri cantiere") { openJobsite(job) })
                }
            })
        }
        if (board.futureCount > 0) operationsBody.addView(context.geSignatureText(
            "${board.futureCount} lavorazioni con data futura · consulta il cantiere o l'Agenda", GeType.BODY_SM))
        val last = lastCompleted
        if (last != null && board.completedToday.any { it.task == last }) {
            operationsBody.addView(context.geSecondaryButton("Annulla ultima spunta") {
                changeOperations(last, false)
            }.apply { isEnabled = !operationsBusy })
        }
        operationsBody.addView(context.geSecondaryButton(
            (if (completedExpanded) "Nascondi" else "Mostra") + " completate oggi (${board.completedToday.size})") {
            completedExpanded = !completedExpanded
            renderOperations()
        })
        if (completedExpanded) {
            if (board.completedToday.isEmpty()) operationsBody.addView(context.geSignatureText(
                "Nessun completamento registrato oggi.", GeType.BODY_SM))
            board.completedToday.forEach { addCompletedRow(it) }
        }
        if (board.warnings.isNotEmpty()) operationsBody.addView(context.geSecondaryButton("Riprova lettura") { loadDay() })
        operationsBody.addView(context.geSecondaryButton("Agenda · aggiungi o pianifica") {
            startActivity(Intent(context, AgendaActivity::class.java))
        })
    }

    private fun addCompletedRow(row: OperationsBoardRow) {
        operationsBody.addView(operationsRow(row, true))
    }

    private fun operationsRow(row: OperationsBoardRow, done: Boolean): View {
        val context = requireContext()
        val task = row.task
        val day = operationsRead?.snapshot?.day ?: LocalDate.now()
        val timing = when (task.planning(day)) {
            OperationsPlanningState.OVERDUE -> "In arretrato"
            OperationsPlanningState.TODAY -> "Oggi"
            OperationsPlanningState.UNPLANNED -> "Senza data"
            OperationsPlanningState.FUTURE -> "Data futura"
        }
        val status = when (task.state) {
            OperationsExecutionState.BLOCKED -> "Bloccata · apri la checklist"
            OperationsExecutionState.IN_PROGRESS -> "In corso"
            OperationsExecutionState.COMPLETED -> "Completata · togli la spunta per riaprire"
            else -> "Da fare"
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(GeTouch.MINIMUM)
            val choice = CheckBox(context).apply {
                isChecked = done
                isEnabled = !operationsBusy && OperationsTodayPolicy.canToggle(task) && (done || row.impediment==null)
                contentDescription = (if (done) "Riapri " else "Completa ") + task.title
                setOnClickListener {
                    isChecked = done // wait for the real transaction, never optimistically claim success
                    if(!done && row.technicalCheck) MaterialAlertDialogBuilder(context)
                        .setTitle("Verifica tecnica")
                        .setMessage("Hai verificato realmente che il materiale e il supporto siano idonei?")
                        .setNegativeButton("Annulla",null).setPositiveButton("Confermo verifica") { _,_ -> changeOperations(task,true) }.show()
                    else changeOperations(task, !done)
                }
            }
            addView(choice, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(context.geSignatureText(task.title, GeType.H3, true))
                addView(context.geSignatureText(listOfNotNull(
                    if (done) row.site.label else timing,
                    status, task.categoryLabel, task.ownerLabel.takeIf { it.isNotBlank() },
                    row.impediment.takeIf { !done }, if(row.technicalCheck && !done) "Verifica reale richiesta" else null
                ).joinToString(" · "), GeType.BODY_SM).apply {
                    if (task.state == OperationsExecutionState.BLOCKED ||
                        (!done && task.planning(day) == OperationsPlanningState.OVERDUE)) setTextColor(Ge360Brand.Danger)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun openQuickCapture(read: OperationsBoardRead, scope: String? = null) {
        if (operationsBusy || quickCaptureDialog?.isShowing == true) return
        val host = activity ?: return
        val app = host.applicationContext
        val prefs = app.getSharedPreferences("ge360-operations-capture", Context.MODE_PRIVATE)
        val preferred = scope ?: prefs.getString("last-site", null)
        quickCaptureDialog = QuickCaptureDialog(requireContext(), read, preferred) { request, finished ->
            if (operationsBusy) {
                finished(Result.failure(IllegalStateException("Operazione in corso")))
            } else {
                operationsBusy = true
                // Re-read the canonical site at write time; never fall back to general.
                host.geLoad(work = {
                    val workType = if (request.siteUuid == QuickCapturePolicy.GENERAL_SCOPE) "Generale"
                    else JobsiteStore(app).use { jobs ->
                        val job = jobs.getByGe360Id(request.siteUuid) ?: error("Cantiere non presente")
                        require(job.status != JobsiteStore.STATUS_ARCHIVED) { "Cantiere archiviato" }
                        job.workType
                    }
                    JobsiteWorkflowStore(app).use {
                        it.saveQuickCapture(request, request.siteUuid, workType)
                    }
                    Unit
                }) { result ->
                    operationsBusy = false
                    result.onSuccess {
                        prefs.edit().putString("last-site", request.siteUuid).apply()
                    }
                    finished(result)
                    if (isAdded && view != null && isResumed) {
                        if (result.isSuccess) Toast.makeText(requireContext(), "Attività salvata", Toast.LENGTH_SHORT).show()
                        loadDay()
                    }
                }
            }
        }.show()
    }

    private fun changeOperations(expected: OperationsWorkflowItem, done: Boolean) {
        if (operationsBusy) return
        val host = activity ?: return
        val app = host.applicationContext
        operationsBusy = true
        renderOperations()
        host.geLoad(work = {
            JobsiteWorkflowStore(app).use { it.setOperationsCompletion(expected, done) }
        }) { result ->
            operationsBusy = false
            if (!isAdded || view == null) return@geLoad
            result.onSuccess { updated ->
                lastCompleted = if (done) updated else null
                Toast.makeText(requireContext(), if (done) "Lavorazione completata" else "Lavorazione riaperta", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(requireContext(), "Modifica non confermata: verifica e riprova", Toast.LENGTH_LONG).show()
            }
            if (isResumed) loadDay()
        }
    }

    private fun buildDayCard(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("Agenda e altre scadenze"))
        dayTitle = context.geSignatureText("Piano del giorno", GeType.H2, true)
        addView(dayTitle)
        dayWarning = context.geSignatureText("", GeType.BODY_SM).apply {
            setTextColor(Ge360Brand.Warning)
            visibility = View.GONE
        }
        addView(dayWarning)
        dayBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        dayBody.addView(context.geSignatureText("Lettura in corso…", GeType.BODY_SM))
        addView(dayBody)
        addView(context.geSecondaryButton("Apri giornata") {
            startActivity(Intent(context, OperationalDayActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.SM) })
    }

    private fun buildWorkCard(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("Lavoro in corso"))
        workTitle = context.geSignatureText("Cantieri e squadra", GeType.H2, true)
        addView(workTitle)
        workDetail = context.geSignatureText("Lettura in corso…", GeType.BODY_SM)
        addView(workDetail)
        workBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(workBody)
        addView(context.gePrimaryButton("Ore e timer") {
            startActivity(SmartNavigation.intent(context, SmartNavigation.Route.HOURS))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.SM) })
    }

    private fun buildTeamCard(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("Squadra di oggi"))
        addView(context.geSecondaryButton("Organizza squadre") { startActivity(Intent(context, CrewPlannerActivity::class.java)) })
        teamBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        teamBody.addView(context.geSignatureText("Lettura in corso…", GeType.BODY_SM))
        addView(teamBody)
        addView(context.geSecondaryButton("Calendario squadre") {
            startActivity(SmartNavigation.intent(context, SmartNavigation.Route.WEEK_PLAN))
        })
    }

    private fun renderTeam(assignments: List<PersonnelAssignment>?) {
        val context = requireContext()
        teamBody.removeAllViews()
        if (assignments == null) {
            teamBody.addView(context.geSignatureText("Assegnazioni non verificate", GeType.BODY_SM))
            teamBody.addView(context.geSecondaryButton("Riprova") { loadDay() })
            return
        }
        teamBody.addView(context.geSignatureText(
            if (assignments.isEmpty()) "Nessuna assegnazione registrata oggi"
            else "${assignments.size} assegnazioni pianificate", GeType.H3, true))
        assignments.take(3).forEach { row ->
            val site = row.jobsiteTitle.ifBlank { row.jobsiteCode.ifBlank { "Cantiere non indicato" } }
            val minutes = row.plannedMinutes
            teamBody.addView(context.geSignatureText(
                row.personnelName.ifBlank { "Persona non indicata" } + " · " + site +
                    " · ${minutes / 60}h ${minutes % 60}m previste", GeType.BODY_SM))
        }
        if (assignments.size > 3) teamBody.addView(context.geSignatureText(
            "+ altre ${assignments.size - 3} assegnazioni nel calendario", GeType.BODY_SM))
    }

    /**
     * Independent read-only sources. The bounded loader prevents overlapping work,
     * discards stale callbacks and runs only after a short startup delay.
     * A failed source is not equivalent to an empty source.
     */
    private fun loadDay() {
        val app = activity?.applicationContext ?: return
        val day = LocalDate.now()
        val loadTeam = dashboard.showTeam
        operationsRead = null
        operationsBody.removeAllViews()
        operationsBody.addView(requireContext().geSignatureText("Aggiornamento lavorazioni…", GeType.BODY_SM))
        dayTitle.text = "Piano del giorno in verifica"
        dayTitle.setTextColor(Ge360Brand.Text)
        dayWarning.visibility = View.GONE
        dayBody.removeAllViews()
        dayBody.addView(requireContext().geSignatureText("Lettura in corso…", GeType.BODY_SM))
        workTitle.text = "Cantieri e timer in verifica"
        workDetail.text = "Lettura in corso…"
        workBody.removeAllViews()
        if (loadTeam) {
            teamBody.removeAllViews()
            teamBody.addView(requireContext().geSignatureText("Lettura in corso…", GeType.BODY_SM))
        }
        loader.submit(delayMs = 180, work = {
            val warnings = mutableListOf<String>()
            val entries = runCatching { AgendaStore(app).list() }
                .onFailure { warnings += "Agenda non disponibile" }.getOrDefault(emptyList())
            val external = runCatching { AgendaSourceProjection.read(app) }
                .onFailure { warnings += "Scadenze collegate non disponibili" }.getOrNull()
            warnings += external?.warnings.orEmpty()
            val operations = runCatching { OperationsTodayReader.read(app, day) }
                .onFailure { warnings += "Lavagna lavorazioni non disponibile" }.getOrNull()
            val visibleKeys = operations?.snapshot?.visibleKeys.orEmpty()
            val plan = AgendaDayPlan.build(entries, external?.deadlines.orEmpty().filterNot { it.key in visibleKeys })
            val jobs = runCatching {
                val store = JobsiteStore(app)
                try { store.list(status = JobsiteStore.STATUS_ACTIVE) }
                finally { store.close() }
            }.getOrNull()
            val timers = runCatching {
                val store = DailyStore(app)
                try {
                    buildList {
                        store.runningSession()?.let { add(it) }
                        addAll(store.runningPersonnelSessions())
                    }.distinctBy { it.ge360Id.ifBlank { "local:${it.id}" } }
                } finally { store.close() }
            }.getOrNull()
            val assignments = if (!loadTeam) null else runCatching {
                DailyStore(app).use { it.assignments(day, day) }
            }.getOrNull()
            HomeSnapshot(plan, operations, warnings.distinct(), jobs, timers, assignments)
        }) { outcome ->
            if (!isAdded || view == null) return@submit
            outcome.onSuccess { snapshot ->
                operationsRead = snapshot.operations
                renderOperations()
                renderDay(snapshot.plan, snapshot.warnings)
                renderWork(snapshot.jobs, snapshot.timers)
                if (dashboard.showTeam) renderTeam(snapshot.assignments)
            }.onFailure {
                operationsRead = null
                renderOperations()
                renderDayUnavailable()
                renderWork(null, null)
                if (dashboard.showTeam) renderTeam(null)
            }
        }
    }

    private fun renderDay(snapshot: AgendaDaySnapshot, warnings: List<String>) {
        val context = requireContext()
        val priority = HomeIntelligence.priority(snapshot, warnings.isNotEmpty())
        dayTitle.text = priority.title
        dayTitle.setTextColor(if (snapshot.overdue.isNotEmpty()) Ge360Brand.Danger else Ge360Brand.Text)
        dayWarning.text = if (warnings.isEmpty()) "" else "Dati parziali · " + warnings.joinToString(" · ")
        dayWarning.visibility = if (warnings.isEmpty()) View.GONE else View.VISIBLE
        dayBody.removeAllViews()
        if (priority.items.isEmpty()) {
            dayBody.addView(context.geSignatureText(priority.detail, GeType.BODY_SM))
        } else {
            priority.items.forEach { item ->
                val label = when {
                    item in snapshot.overdue -> "In arretrato"
                    item in snapshot.today -> "Oggi"
                    else -> "Promemoria senza data"
                }
                dayBody.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, context.dp(GeSpace.SM), 0, 0)
                    addView(context.geSignatureText(HomeAuditPolicy.priorityTitle(item.title, item.entry?.scope), GeType.H3, true))
                    addView(context.geSignatureText(label + if (item.description.isBlank()) "" else " · " + item.description,
                        GeType.BODY_SM).apply {
                        if (item in snapshot.overdue) setTextColor(Ge360Brand.Danger)
                    })
                })
            }
            if (priority.detail.isNotBlank()) dayBody.addView(context.geSignatureText(priority.detail, GeType.BODY_SM).apply {
                setPadding(0, context.dp(GeSpace.SM), 0, 0)
            })
        }
        if (warnings.isNotEmpty()) dayBody.addView(context.geSecondaryButton("Riprova lettura") { loadDay() })
    }

    private fun renderDayUnavailable() {
        val context = requireContext()
        dayTitle.text = "Piano del giorno non disponibile"
        dayTitle.setTextColor(Ge360Brand.Text)
        dayWarning.text = "Impossibile verificare gli impegni."
        dayWarning.visibility = View.VISIBLE
        dayBody.removeAllViews()
        dayBody.addView(context.geSecondaryButton("Riprova") { loadDay() })
    }

    private fun renderWork(jobs: List<JobsiteRecord>?, timers: List<WorkSession>?) {
        val context = requireContext()
        val summary = HomeIntelligence.work(jobs, timers)
        workTitle.text = summary.title
        workDetail.text = summary.detail
        workBody.removeAllViews()
        summary.jobs.forEach { job ->
            workBody.addView(context.geSecondaryButton(job.displayTitle().ifBlank { "Apri cantiere" }) {
                openJobsite(job)
            }.apply { minimumHeight = context.dp(GeTouch.MINIMUM) })
        }
        if ((jobs?.size ?: 0) > summary.jobs.size) {
            workBody.addView(context.geSecondaryButton("Tutti i cantieri attivi") {
                startActivity(Intent(context, JobsitesActivity::class.java))
            })
        }
        if (jobs == null || timers == null) workBody.addView(context.geSecondaryButton("Riprova lettura") { loadDay() })
    }

    private fun openJobsite(job: JobsiteRecord) {
        val context = requireContext()
        val intent = Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).apply {
            setPackage(context.packageName)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, job.id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, job.code)
        }
        if (intent.resolveActivity(context.packageManager) != null) startActivity(intent)
        else startActivity(Intent(context, JobsitesActivity::class.java))
    }

    private fun buildJarvisCard(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("Assistente"))
        addView(context.geSignatureText("Jarvis", GeType.H2, true))
        addView(context.geSignatureText("Apri l'assistente per una domanda o un'azione.", GeType.BODY_SM))
        addView(context.geActionBar(
            context.geSecondaryButton("Apri Jarvis") { startActivity(Intent(context, JarvisActivity::class.java)) },
            context.geSecondaryButton("Avvisi") { startActivity(Intent(context, ProactiveAlertsActivity::class.java)) }
        ))
    }

    // -----------------------------------------------------------------------
    // Azioni quotidiane, creazione diretta
    // -----------------------------------------------------------------------

    // -----------------------------------------------------------------------
    // Collegamenti secondari
    // -----------------------------------------------------------------------

    private fun buildShortcuts(context: Context): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL

            fun add(title: String, hint: String, target: Class<*>) {
                addView(
                    shortcutRow(context, title, hint) {
                        startActivity(Intent(context, target))
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { if (childCount > 0) topMargin = context.dp(GeSpace.SM) }
                )
            }

            add("Agenda", "Oggi, settimana e mese", AgendaActivity::class.java)
            add("Settimana cantieri", "Squadra, sopralluoghi, materiali", WeeklySitePlannerActivity::class.java)
            add("Avvisi Jarvis", "Scadenze, materiali, anomalie costi", ProactiveAlertsActivity::class.java)
        }

    private fun shortcutRow(
        context: Context,
        title: String,
        hint: String,
        onClick: () -> Unit
    ): View = MaterialCardView(context).apply {
        applyGe360Card()
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = context.dp(GeTouch.COMFORTABLE)
            setPadding(
                context.dp(GeSpace.LG),
                context.dp(GeSpace.MD),
                context.dp(GeSpace.LG),
                context.dp(GeSpace.MD)
            )
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = title
                    applyGe360Title(GeType.H3)
                })
                addView(TextView(context).apply {
                    text = hint
                    applyGe360Subtitle(GeType.CAPTION)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(context).apply {
                text = "›"
                textSize = GeType.TITLE
                setTextColor(Ge360Brand.TextSecondary)
            })
        })
    }
}
