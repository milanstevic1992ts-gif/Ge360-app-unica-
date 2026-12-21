package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.ui.gePageHeader
import it.edilmilan.ge360.attrezzi.TomorrowActivity
import it.edilmilan.ge360.home.AgentInsightsView
import it.edilmilan.ge360.home.DailySitesView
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
import it.edilmilan.ge360.core.common.ui.geLabeledField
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
import it.edilmilan.ge360.centrocantiere.SmartSchedulingPolicy
import it.edilmilan.ge360.centrocantiere.OperationsSchedulePolicy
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
    private var boardFilter=BoardFilter.FOCUS
    private var boardSite:String?=null
    private var boardPerson:String?=null
    private var groupPage=0
    private val taskPages=mutableMapOf<String,Int>()
    private var captureChanged=false
    private var lastCompleted: Pair<OperationsWorkflowItem,OperationsWorkflowItem>? = null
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
    private var dailySites: DailySitesView? = null
    private var insights: AgentInsightsView? = null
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
                context.dp(GeSpace.XL),
                context.dp(GeSpace.SM),
                context.dp(GeSpace.XL),
                context.dp(104)
            )
        }

        preferences = DashboardPreferences(context)
        dashboard = preferences.load()
        body.addView(buildHeader(context))
        shortcutsBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(shortcutsBody)
        body.addView(buildDayCard(context))
        body.addView(buildWorkCard(context))
        body.addView(context.geSecondaryButton("Altre azioni") {
            val actions = DashboardPolicy.Shortcut.values().toList()
            context.geSearchChoice("Azioni rapide", actions.map { it.label }) { index ->
                startActivity(SmartNavigation.intent(context, actions[index].route))
            }
        })
        body.addView(buildOperationsCard(context))
        // Cantiere per cantiere: avanzamento, scadenze, da portare e da comprare.
        insights = AgentInsightsView(context).also { body.addView(it) }
        dailySites = DailySitesView(context).also { body.addView(it) }
        body.addView(context.geActionBar(
            context.geSecondaryButton("Domani: porto e compro") {
                startActivity(android.content.Intent(context, TomorrowActivity::class.java))
            },
            context.geSecondaryButton("Conti e previsioni") { (activity as? MainActivity)?.openConti() }
        ))
        body.addView(context.geActionBar(
            context.geSecondaryButton("Personalizza") { customizeDashboard() }
        ))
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
        if(!operationsBusy && quickCaptureDialog?.isShowing!=true)loadDay()
        insights?.refresh()
        dailySites?.refresh()
    }

    override fun onStop() {
        loader.cancel()
        insights?.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        quickCaptureDialog?.setOnDismissListener(null)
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

    private fun buildHeader(context: Context): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(context.gePageHeader("Oggi", trailing = "Cerca", runAction = {
            (activity as? MainActivity)?.showUniversalSearch()
        }))
        dayHeader = context.geSignatureText(formattedDate(dashboardDate), 21f, true).apply {
            setTextColor(Ge360Brand.OnInverse)
        }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = context.brandRounded(Ge360Brand.Inverse, strokeDp = 0)
            val pad = context.dp(GeSpace.LG)
            minimumHeight = context.dp(133)
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(pad,pad,pad,pad)
            addView(dayHeader)
            addView(context.geActionBar(
                context.geSecondaryButton("Riepilogo") { (activity as? MainActivity)?.openFullDashboard() },
                context.gePrimaryButton("Rapportino") {
                    startActivity(Intent(context, it.edilmilan.ge360.giornata.DailyWorkActivity::class.java))
                }
            ))
        })
    }

    private fun applyDashboard() {
        val context = requireContext()
        shortcutsBody.removeAllViews()
        shortcutsBody.addView(context.ge360Eyebrow("Azioni rapide").apply {
            setPadding(0, context.dp(GeSpace.XL), 0, 0)
        })
        dashboard.shortcuts.chunked(2).forEach { group ->
            shortcutsBody.addView(context.geActionBar(*group.map { shortcut ->
                context.geSecondaryButton(shortcut.label) {
                    startActivity(SmartNavigation.intent(context, shortcut.route))
                }
            }.toTypedArray()))
        }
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

    private fun card(context: Context, fill: Int = Ge360Brand.Surface, content: LinearLayout.() -> Unit): MaterialCardView =
        MaterialCardView(context).apply {
            applyGe360Card(fill = fill, stroke = fill, radiusDp = 18)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(GeSpace.LG), context.dp(GeSpace.LG),
                    context.dp(GeSpace.LG), context.dp(GeSpace.LG))
                content()
            })
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.MD) }
        }

    private fun buildOperationsCard(context: Context): View = card(context) {
        addView(context.geSignatureText("Lavori di oggi", GeType.H2, true))
        operationsBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        operationsBody.addView(context.geSignatureText("Lettura lavorazioni…", GeType.BODY_SM))
        addView(operationsBody)
        addView(context.geActionBar(
            context.geSecondaryButton("Calendario") { startActivity(Intent(context,OperationsPlanningActivity::class.java)) },
            context.geSecondaryButton("Altri strumenti") {
                val options=listOf("Jarvis · briefing operativo","Rapportino giornaliero","Logistica · materiali e furgone")
                context.geSearchChoice("Strumenti operativi",options) { i ->
                    val screens=listOf(JarvisOperationsActivity::class.java,DailyReportEngineActivity::class.java,LogisticsActivity::class.java)
                    startActivity(Intent(context,screens[i]))
                }
            }))
    }

    private fun selectBoard(filter:BoardFilter) {
        boardFilter=filter;groupPage=0;taskPages.clear();renderOperations()
    }

    private fun boardFilters(read:OperationsBoardRead) {
        val context=requireContext()
        val sites=listOf<Pair<String?,String>>(null to "Tutti i cantieri")+
            read.jobs.map { it.ge360Id to it.displayTitle() }+
            listOf(QuickCapturePolicy.GENERAL_SCOPE to "Attività aziendali")
        val people=listOf<Pair<String?,String>>(null to "Tutti i dipendenti")+read.personnelNames.toList().sortedBy { it.second }
        val form=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL;setPadding(context.dp(16),context.dp(8),context.dp(16),context.dp(12)) }
        fun choice(options:List<Pair<String?,String>>,value:String?)=android.widget.Spinner(context).apply {
            adapter=android.widget.ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,options.map { it.second })
            setSelection(options.indexOfFirst { it.first==value }.coerceAtLeast(0))
        }
        val site=choice(sites,boardSite);val person=choice(people,boardPerson)
        form.geLabeledField("Cantiere", site)
        form.geLabeledField("Dipendente", person)
        MaterialAlertDialogBuilder(context).setTitle("Filtra lavorazioni")
            .setView(ScrollView(context).apply { addView(form) })
            .setNegativeButton("Annulla",null).setNeutralButton("Azzera"){_,_->boardSite=null;boardPerson=null;selectBoard(boardFilter)}
            .setPositiveButton("Applica"){_,_->
                boardSite=sites[site.selectedItemPosition].first;boardPerson=people[person.selectedItemPosition].first;selectBoard(boardFilter)
            }.show()
    }

    private fun renderOperations() {
        val context=requireContext()
        operationsBody.removeAllViews()
        val read=operationsRead
        if(read==null) {
            operationsBody.addView(context.geSignatureText("Lavorazioni non verificate. Nessun dato cancellato.",GeType.BODY_SM))
            operationsBody.addView(context.geSecondaryButton("Riprova") { loadDay() })
            return
        }
        val board=read.snapshot
        val index=read.index
        if(board.warnings.isNotEmpty()) operationsBody.addView(context.geSignatureText("Dati parziali · "+board.warnings.joinToString(" · "),GeType.BODY_SM).apply { setTextColor(Ge360Brand.Warning) })
        // Global overview: opening a category clears any previous site/person filter.
        listOf(
            BoardFilter.TODAY to "Da fare oggi",
            BoardFilter.ISSUES to "In ritardo o bloccate",
            BoardFilter.IN_PROGRESS to "Lavori in corso"
        ).forEach { (filter, label) ->
            val count = index.count(filter)
            val total = if (board.warnings.isEmpty()) "$count" else "$count verificate · dati parziali"
            val active = boardFilter == filter && boardSite == null && boardPerson == null
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = context.dp(GeTouch.COMFORTABLE)
                setPadding(context.dp(14),context.dp(8),context.dp(14),context.dp(8))
                isFocusable = true
                isSelected = active
                background = context.brandRounded(if (active) Ge360Brand.Forest else Ge360Brand.ForestSoft,
                    strokeDp = 0, radiusDp = GeRadius.CONTROL)
                val ink = if (active) Ge360Brand.OnSecondary else Ge360Brand.Forest
                addView(context.geSignatureText(label,GeType.BODY,true).apply { setTextColor(ink) },
                    LinearLayout.LayoutParams(0,-2,1f))
                addView(context.geSignatureText(count.toString(),GeType.H2,true).apply { setTextColor(ink) })
                contentDescription = "$label, $total" + if (active) ", selezionato" else ""
                setOnClickListener {
                    boardSite = null
                    boardPerson = null
                    selectBoard(filter)
                }
            }
            operationsBody.addView(row, LinearLayout.LayoutParams(-1,-2).apply { topMargin = context.dp(8) })
        }
        operationsBody.addView(context.geSignatureText("Una lavorazione può comparire in più categorie.", GeType.BODY_SM)
            .apply { setPadding(0, context.dp(8), 0, 0) })
        val attendance = context.geSecondaryButton("Presenze di oggi") {
            val sites = read.jobs.filter { it.ge360Id.isNotBlank() && it.status != JobsiteStore.STATUS_ARCHIVED && it.status != JobsiteStore.STATUS_COMPLETED }
            fun openSite(job: JobsiteRecord) {
                startActivity(SmartNavigation.jobsiteIntent(context, SmartNavigation.Route.JOBSITE_LABOR, job.ge360Id))
            }
            val current = sites.firstOrNull { it.ge360Id == boardSite }
            when {
                current != null -> openSite(current)
                sites.isEmpty() -> Toast.makeText(context, "Nessun cantiere attivo. Apri Cantieri per aggiungerne uno.", Toast.LENGTH_LONG).show()
                sites.size == 1 -> openSite(sites.single())
                else -> context.geSearchChoice("Dove ha lavorato?", sites.map { it.displayTitle() + " · " + it.code }) { openSite(sites[it]) }
            }
        }
        operationsBody.addView(context.geActionBar(attendance,
            context.gePrimaryButton("+ Registra") { openRegister(read,boardSite) }.apply { isEnabled = !operationsBusy }))
        operationsBody.addView(context.geSignatureText("Piano di oggi: ${board.plannedTodayDone}/${board.plannedTodayTotal} completate"+if(board.warnings.isNotEmpty()) " · conteggio parziale" else "",GeType.BODY_SM))
        if(board.plannedTodayTotal>0) operationsBody.addView(android.widget.ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=board.plannedTodayTotal;progress=board.plannedTodayDone;contentDescription="Completate ${board.plannedTodayDone} di ${board.plannedTodayTotal}"
        })
        operationsBody.addView(context.geActionBar(
            context.geSecondaryButton(boardFilter.label+" ▾") {
                val options=BoardFilter.values()
                context.geSearchChoice("Mostra",options.map { it.label+" ("+index.count(it)+")" }) { selectBoard(options[it]) }
            },
            context.geSecondaryButton(if(boardSite!=null || boardPerson!=null) "Filtri •" else "Filtri") { boardFilters(read) }))
        val filtered=index.rows(boardFilter,boardSite,boardPerson)
        if(boardSite!=null || boardPerson!=null) operationsBody.addView(context.geSignatureText(listOfNotNull(
            boardSite?.let { id -> read.jobs.firstOrNull { it.ge360Id==id }?.displayTitle() ?: if(id==QuickCapturePolicy.GENERAL_SCOPE) "Attività aziendali" else "Cantiere non verificato" },
            boardPerson?.let { read.personnelNames[it] ?: "Dipendente non verificato" }).joinToString(" · "),GeType.BODY_SM))
        operationsBody.addView(context.geSignatureText(boardFilter.label+" · "+filtered.size,GeType.H3,true))
        val last=lastCompleted
        if(last!=null && board.completedToday.any { it.task==last.first }) operationsBody.addView(context.geSecondaryButton("Annulla ultima spunta") { undoCompletion(last) }.apply { isEnabled=!operationsBusy })
        val groups=DashboardOperationsPolicy.groups(filtered)
        if(groups.isEmpty()) operationsBody.addView(context.geSignatureText(if(board.warnings.isEmpty()) "Nessuna attività in questa vista." else "Nessuna attività verificata in questa vista.",GeType.BODY_SM))
        val groupSlice=DashboardOperationsPolicy.page(groups,groupPage,DashboardOperationsPolicy.SITE_PAGE)
        groupPage=groupSlice.index
        groupSlice.items.forEach { group ->
            operationsBody.addView(card(context) {
                addView(context.geSignatureText(group.site.label+" · "+group.rows.size,GeType.H3,true))
                val slice=DashboardOperationsPolicy.page(group.rows,taskPages[group.site.id] ?: 0,DashboardOperationsPolicy.TASK_PAGE)
                taskPages[group.site.id]=slice.index
                slice.items.forEach { addView(operationsRow(it,it.task.state==OperationsExecutionState.COMPLETED)) }
                if(slice.pages>1) addView(context.geActionBar(
                    context.geSecondaryButton("‹"){taskPages[group.site.id]=slice.index-1;renderOperations()}.apply { isEnabled=slice.index>0;contentDescription="Attività precedenti" },
                    context.geSecondaryButton("Pagina "+(slice.index+1)+"/"+slice.pages+" ›"){taskPages[group.site.id]=slice.index+1;renderOperations()}.apply { isEnabled=slice.index+1<slice.pages;contentDescription="Altre attività" }))
                val job=read.jobs.firstOrNull { it.ge360Id==group.site.id }
                if(job!=null) addView(context.geActionBar(context.geSecondaryButton("+ Registra"){openRegister(read,group.site.id)}.apply { isEnabled=!operationsBusy },
                    context.geSecondaryButton("Apri cantiere"){openJobsite(job)}))
                else addView(context.geSecondaryButton("+ Registra"){openRegister(read,group.site.id)}.apply { isEnabled=!operationsBusy })
            })
        }
        if(groupSlice.pages>1) operationsBody.addView(context.geActionBar(
            context.geSecondaryButton("‹ Cantieri"){groupPage=groupSlice.index-1;renderOperations()}.apply { isEnabled=groupSlice.index>0 },
            context.geSecondaryButton("Cantieri "+(groupSlice.index+1)+"/"+groupSlice.pages+" ›"){groupPage=groupSlice.index+1;renderOperations()}.apply { isEnabled=groupSlice.index+1<groupSlice.pages }))
        if(board.warnings.isNotEmpty()) operationsBody.addView(context.geSecondaryButton("Riprova lettura"){loadDay()})
    }

    private fun operationsRow(row: OperationsBoardRow, done: Boolean): View {
        val context = requireContext()
        val task = row.task
        val day = operationsRead?.snapshot?.day ?: LocalDate.now()
        val timing = when (task.planning(day)) {
            OperationsPlanningState.OVERDUE -> "In arretrato"
            OperationsPlanningState.TODAY -> "Oggi"
            OperationsPlanningState.UNPLANNED -> "Senza data"
            OperationsPlanningState.FUTURE -> task.plannedDate?.let { formattedDate(it) } ?: "Data futura"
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
                val job = operationsRead?.jobs?.firstOrNull { it.ge360Id == row.site.id }
                if (job != null) {
                    isClickable = true
                    isFocusable = true
                    contentDescription = task.title + ", apri cantiere " + row.site.label
                    setOnClickListener { openJobsite(job) }
                }
                addView(context.geSignatureText(task.title, GeType.H3, true))
                addView(context.geSignatureText(listOfNotNull(
                    if (done) row.site.label else timing,
                    status, task.details.timeLabel(),task.details.priority.takeIf { it in setOf("HIGH","URGENT") }?.let { if(it=="URGENT") "Urgente" else "Alta priorità" },
                    task.categoryLabel, task.ownerLabel.takeIf { it.isNotBlank() },
                    DashboardOperationsPolicy.labels(row,operationsRead?.personnelNames.orEmpty()).take(3).joinToString(", ").takeIf { it.isNotBlank() },
                    task.details.materialIds.size.takeIf { it>0 }?.let { "$it materiali" },
                    row.impediment.takeIf { !done }, if(row.technicalCheck && !done) "Verifica reale richiesta" else null
                ).joinToString(" · "), GeType.BODY_SM).apply {
                    if (task.state == OperationsExecutionState.BLOCKED ||
                        (!done && task.planning(day) == OperationsPlanningState.OVERDUE)) setTextColor(Ge360Brand.Danger)
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if(!done && DashboardOperationsPolicy.canPostponeTomorrow(row,day)) addView(context.geSecondaryButton("Domani") { postponeTomorrow(row) }.apply { isEnabled=!operationsBusy })
        }
    }

    private fun openRegister(read: OperationsBoardRead, scope: String? = null) {
        if (operationsBusy) return
        val context = requireContext()
        fun chooseAction(job: JobsiteRecord?) {
            val labels = listOf("Attività", "Nota", "Foto · apri galleria", "Scansiona documento", "Spesa")
            context.geSearchChoice("Registra · " + (job?.displayTitle() ?: "Attività aziendali"), labels) { index ->
                if (index == 0) {
                    openQuickCapture(read, job?.ge360Id ?: QuickCapturePolicy.GENERAL_SCOPE)
                } else {
                    val route = listOf(SmartNavigation.Route.NOTE, SmartNavigation.Route.GALLERY,
                        SmartNavigation.Route.SCAN, SmartNavigation.Route.NEW_EXPENSE)[index - 1]
                    val target = if (job == null) SmartNavigation.intent(context, route)
                        else SmartNavigation.jobsiteIntent(context, route, job.ge360Id)
                    startActivity(target)
                }
            }
        }
        if (scope != null && scope != QuickCapturePolicy.GENERAL_SCOPE) {
            val job = read.jobs.firstOrNull { it.ge360Id == scope }
            if (job == null) Toast.makeText(context, "Cantiere non disponibile: aggiorna la giornata", Toast.LENGTH_LONG).show()
            else chooseAction(job)
            return
        }
        if (scope == QuickCapturePolicy.GENERAL_SCOPE) { chooseAction(null); return }
        val jobs = read.jobs.filter { it.ge360Id.isNotBlank() }
        context.geSearchChoice("Dove vuoi registrare?", listOf("Attività aziendali · senza cantiere") +
            jobs.map { it.displayTitle() + " · " + it.code }) { index ->
            chooseAction(if (index == 0) null else jobs[index - 1])
        }
    }

    private fun openQuickCapture(read: OperationsBoardRead, scope: String? = null) {
        if (operationsBusy || quickCaptureDialog?.isShowing == true) return
        val host = activity ?: return
        val app = host.applicationContext
        val prefs = app.getSharedPreferences("ge360-operations-capture", Context.MODE_PRIVATE)
        val preferred = scope ?: prefs.getString("last-site", null)
        captureChanged=false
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
                        require(job.status != JobsiteStore.STATUS_ARCHIVED && job.status != JobsiteStore.STATUS_COMPLETED) { "Cantiere non operativo" }
                        job.workType
                    }
                    JobsiteWorkflowStore(app).use {
                        it.saveQuickCapture(request, request.siteUuid, workType)
                    }
                    Unit
                }) { result ->
                    operationsBusy = false
                    result.onSuccess {
                        captureChanged=true
                        prefs.edit().putString("last-site", request.siteUuid).apply()
                    }
                    finished(result)
                    if (isAdded && view != null && isResumed && result.isSuccess)
                        Toast.makeText(requireContext(), "Attività salvata", Toast.LENGTH_SHORT).show()
                }
            }
        }.show()
        quickCaptureDialog?.setOnDismissListener {
            quickCaptureDialog=null
            if(captureChanged && isAdded && view!=null && isResumed) loadDay()
            captureChanged=false
        }
    }

    private fun verifyOperationalSite(app:Context,item:OperationsWorkflowItem) {
        if(item.jobsiteUuid==QuickCapturePolicy.GENERAL_SCOPE)return
        JobsiteStore(app).use { jobs ->
            val job=jobs.getByGe360Id(item.jobsiteUuid) ?: error("Cantiere non presente")
            require(job.status!=JobsiteStore.STATUS_ARCHIVED && job.status!=JobsiteStore.STATUS_COMPLETED)
        }
    }

    private fun postponeTomorrow(row:OperationsBoardRow) {
        if(operationsBusy || !DashboardOperationsPolicy.canPostponeTomorrow(row,LocalDate.now())) return
        val host=activity ?: return
        val app=host.applicationContext
        val item=row.task
        val target=LocalDate.now().plusDays(1)
        operationsBusy=true
        host.geLoad(work={
            verifyOperationalSite(app,item)
            val proposed=SmartSchedulingPolicy.proposed(item,target)
            JobsiteWorkflowStore(app).use { SmartSchedulingPolicy.conflicts(proposed,it.schedulingItems()) }
        }) { result ->
            operationsBusy=false
            if(!isAdded || view==null)return@geLoad
            result.onSuccess { conflicts ->
                fun persist() {
                    if(operationsBusy)return
                    operationsBusy=true
                    host.geLoad(work={
                        verifyOperationalSite(app,item)
                        JobsiteWorkflowStore(app).use { it.rescheduleOperations(item,target,"Rinvio da Oggi",
                            allowedConflicts=conflicts.map { c -> c.confirmationKey }.toSet()) }
                    }) { saved ->
                        operationsBusy=false
                        if(isAdded && view!=null) {
                            Toast.makeText(requireContext(),if(saved.isSuccess) "Spostata a domani" else "Modifica non confermata: verifica il calendario",Toast.LENGTH_LONG).show()
                            if(isResumed)loadDay()
                        }
                    }
                }
                val msg="Sposta l'intera lavorazione a domani, mantenendo durata e assegnazioni."+if(conflicts.isEmpty()) "" else
                    "\nPossibili sovrapposizioni: "+conflicts.take(8).joinToString(", "){it.title}
                if(conflicts.isEmpty() && (item.plannedEndDate==null || item.plannedEndDate==item.plannedDate) && item.details.series==null) persist()
                else MaterialAlertDialogBuilder(requireContext()).setTitle(item.title).setMessage(msg)
                    .setNegativeButton("Annulla",null).setPositiveButton("Sposta"){_,_->persist()}.show()
            }.onFailure { Toast.makeText(requireContext(),"Pianificazione non verificabile",Toast.LENGTH_LONG).show();if(isResumed)loadDay() }
        }
    }

    private fun undoCompletion(pair:Pair<OperationsWorkflowItem,OperationsWorkflowItem>) {
        if(operationsBusy)return
        val host=activity ?: return
        val app=host.applicationContext
        operationsBusy=true;renderOperations()
        host.geLoad(work={verifyOperationalSite(app,pair.first);JobsiteWorkflowStore(app).use { it.undoOperationsCompletion(pair.first,pair.second) }}) { result ->
            operationsBusy=false
            if(!isAdded || view==null)return@geLoad
            if(result.isSuccess) lastCompleted=null
            Toast.makeText(requireContext(),if(result.isSuccess) "Completamento annullato" else "Attività cambiata: annullamento non eseguito",Toast.LENGTH_LONG).show()
            if(isResumed)loadDay()
        }
    }

    private fun changeOperations(expected: OperationsWorkflowItem, done: Boolean) {
        if (operationsBusy) return
        val host = activity ?: return
        val app = host.applicationContext
        operationsBusy = true
        renderOperations()
        host.geLoad(work = {
            verifyOperationalSite(app,expected)
            JobsiteWorkflowStore(app).use { it.setOperationsCompletion(expected, done) }
        }) { result ->
            operationsBusy = false
            if (!isAdded || view == null) return@geLoad
            result.onSuccess { updated ->
                lastCompleted = if (done) updated to expected else null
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

    private fun buildWorkCard(context: Context): View = card(context, Ge360Brand.ForestSoft) {
        addView(context.ge360Eyebrow("Lavoro in corso").apply { setTextColor(Ge360Brand.Forest) })
        workTitle = context.geSignatureText("Cantieri e squadra", GeType.H2, true)
        addView(workTitle)
        workDetail = context.geSignatureText("Lettura in corso…", GeType.BODY_SM)
        addView(workDetail)
        workBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(context.gePrimaryButton("Ore e timer") {
            startActivity(SmartNavigation.intent(context, SmartNavigation.Route.HOURS))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.SM) })
        addView(workBody)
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
        if(dashboardDate!=day) { dashboardDate=day;dayHeader.text=formattedDate(day) }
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
            val visibleKeys = operations?.snapshot?.let { board -> board.visibleKeys+board.futureRows.map { "job-task:"+it.task.taskUuid } }.orEmpty()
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

            add("Calendario", "Appuntamenti, lavori, scadenze e squadra", OperationsPlanningActivity::class.java)
            add("Note e attività", "Taccuino e cose da fare", AgendaActivity::class.java)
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
