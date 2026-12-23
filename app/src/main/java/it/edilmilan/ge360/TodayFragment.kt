package it.edilmilan.ge360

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
import it.edilmilan.ge360.core.common.ui.GeHeroCard
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geHeroCard
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.economy.ExpenseInbox
import it.edilmilan.ge360.giornata.PayReminders
import it.edilmilan.ge360.core.common.ui.geAdvancedSection
import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.giornata.PersonnelAssignment
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.clienti.ClientCheckInSheet
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientJourneyPolicy
import it.edilmilan.ge360.core.common.ClientOutlook
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.agenda.AgendaDayItem
import it.edilmilan.ge360.agenda.AgendaEntry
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
 *
 * **Ordine (restyling 2026-12).** Dall'alto: cosa sta succedendo adesso (timer),
 * i quattro gesti di ogni giorno, una sola lista "Da fare oggi" (paghe da
 * registrare, fatture da quadrare, impegni), poi le lavorazioni per cantiere e
 * in fondo tutto il resto. Prima la stessa schermata apriva con quattro file di
 * bottoni uguali e il timer stava a meta' pagina.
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
    private lateinit var hero: GeHeroCard
    /** Start of the timer shown in the hero card, null when none is running. */
    private var heroStartedAt: Long? = null
    private val heroTicker = object : Runnable {
        override fun run() {
            val started = heroStartedAt ?: return
            if (!isAdded || view == null) return
            hero.value.text = elapsed(started)
            view?.postDelayed(this, TICK_MS)
        }
    }
    private val loader = GeReadLoader<HomeSnapshot>()
    /** Passo 3: fasi di oggi e carico di domani, letti a parte per non rallentare il resto. */
    private val siteDayLoader = GeReadLoader<SiteDayToday>()
    private val clientLoader = GeReadLoader<ClientOutlookReader.Alerts>()
    private lateinit var siteDayBody: LinearLayout
    private lateinit var clientsBody: LinearLayout
    private lateinit var toLogBody: LinearLayout
    private val toLogLoader = GeReadLoader<List<ClientOutlookReader.ToLog>>()

    private data class SiteDayToday(
        val today: List<SiteDayPlanner.PhaseDay>,
        val tomorrow: SiteDayPlanner.Load,
        val photos: Map<String, Int>
    )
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
        val assignments: List<PersonnelAssignment>?,
        /** Null when the pay archive could not be read: not the same as "nothing to pay". */
        val pays: List<PayReminders.Due>?,
        val inbox: ExpenseInbox.Summary?,
        /** Passo 6: auguri da inviare oggi e anteprima del lunedi'. Null = non verificati. */
        val greetings: GreetingsReader.Summary?,
        /** Trattative aperte per numero di preventivo: ordinano i ricontatti del giorno. */
        val deals: Map<String, DealBoard.Deal>
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            // The bottom padding clears the navigation bar and the + button.
            setPadding(
                context.dp(GeSpace.LG),
                context.dp(GeSpace.LG),
                context.dp(GeSpace.LG),
                context.dp(GeTouch.COMFORTABLE * 2)
            )
        }

        preferences = DashboardPreferences(context)
        dashboard = preferences.load()
        // 1. Chi sono, che giorno e'.
        body.addView(buildHeader(context))
        // 2. Adesso: il timer in corso, o il bottone per farlo partire.
        hero = context.geHeroCard()
        hero.show("Adesso", "Lettura timer…")
        hero.setAction("Ore e timer") { startActivity(SmartNavigation.intent(context, SmartNavigation.Route.HOURS)) }
        body.addView(hero.root)
        // Un tocco e si parla: la risposta è scritta e letta ad alta voce.
        body.addView(context.geSecondaryButton("Parla con Jarvis") { startActivity(TalkActivity.listening(context)) }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = context.dp(GeSpace.SM) }
        })
        // 2a. Un incontro appena finito: si segna subito, finche' te lo ricordi.
        toLogBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(toLogBody)
        // 2b. Passo 3: la fase di oggi per ogni cantiere e il carico di domani.
        siteDayBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(siteDayBody)
        // 2c. I clienti con un rischio aperto, e «Segna su un altro cliente» sempre a portata di mano.
        clientsBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        clientsBody.addView(checkInButton(context))
        body.addView(clientsBody)
        // 3. I quattro gesti di ogni giorno, scelti in Personalizza.
        shortcutsBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(shortcutsBody)
        // 4. Una sola lista di cose da fare.
        body.addView(buildDayCard(context))
        // 5. Lavorazioni per cantiere.
        body.addView(buildOperationsCard(context))
        // Cantiere per cantiere: avanzamento, scadenze, da portare e da comprare.
        insights = AgentInsightsView(context) { insight ->
            when (insight.kind) {
                "fatture" -> Intent(context, it.edilmilan.ge360.scanner.DocumentExpensesActivity::class.java)
                "scadenze" -> Intent(context, ObligationsActivity::class.java)
                else -> null
            }
        }.also { body.addView(it) }
        dailySites = DailySitesView(context).also { body.addView(it) }
        teamCard = buildTeamCard(context)
        body.addView(teamCard)
        jarvisCard = buildJarvisCard(context)
        body.addView(jarvisCard)
        organizationCard = card(context) {
            addView(context.ge360Eyebrow("Organizzazione"))
            addView(buildShortcuts(context))
        }
        body.addView(organizationCard)
        // 6. Tutto il resto, una riga per voce invece di bottoni a coppie.
        body.addView(buildMoreLinks(context))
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
            dayHeader.text = formattedDate(dashboardDate).uppercase()
        }
        if(!operationsBusy && quickCaptureDialog?.isShowing!=true)loadDay()
        loadSiteDay()
        loadClientAlerts()
        insights?.refresh()
        dailySites?.refresh()
        startTicker()
    }

    override fun onPause() {
        view?.removeCallbacks(heroTicker)
        super.onPause()
    }

    override fun onStop() {
        loader.cancel()
        siteDayLoader.cancel()
        clientLoader.cancel()
        toLogLoader.cancel()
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
    // Passo 3: oggi in cantiere e carico di domani
    // -----------------------------------------------------------------------

    private fun loadSiteDay() {
        val app = requireContext().applicationContext
        siteDayLoader.submit(delayMs = 120, work = {
            val today = SiteDayStore.today()
            val sites = SiteDayStore.sites(app).first
            val phases = SiteDayPlanner.activeOn(sites, today)
            val photos = phases.map { it.site.id }.distinct().associateWith { id ->
                runCatching { SiteDayStore.photosToday(app, id, today) }.getOrDefault(0)
            }
            SiteDayToday(phases, SiteDayStore.read(app, today.plusDays(1)).load, photos)
        }) { result ->
            if (!isAdded || view == null) return@submit
            // Un archivio illeggibile non deve togliere il resto della schermata: la card sparisce e basta.
            renderSiteDay(result.getOrNull())
        }
    }

    /** Extra senza conferma, contestazioni, ritardi e pagamenti: gli stessi avvisi della scheda cliente. */
    private fun loadClientAlerts() {
        val app = requireContext().applicationContext
        toLogLoader.submit(delayMs = 150, work = { ClientOutlookReader.toLog(app) }) { result ->
            // Se l'agenda non si legge lo dice gia' «Da fare oggi».
            if (isAdded && view != null) renderToLog(result.getOrDefault(emptyList()))
        }
        clientLoader.submit(delayMs = 260, work = { ClientOutlookReader.alerts(app) }) { result ->
            if (!isAdded || view == null) return@submit
            val context = context ?: return@submit
            clientsBody.removeAllViews()
            val alerts = result.getOrNull()
            if (alerts != null && alerts.complete && alerts.rows.isEmpty()) {
                clientsBody.addView(checkInButton(context))
                return@submit
            }
            clientsBody.addView(context.geSectionLabel("Clienti da seguire"))
            alerts?.rows.orEmpty().forEach { row ->
                clientsBody.addView(context.geStatusRow(row.name + " · " + row.risk.title, row.risk.because, "",
                    if (row.risk.level == ClientOutlook.Level.HIGH) GeTone.DANGER else GeTone.ACCENT) {
                    ClientStoryActivity.open(context, row.clientId, row.jobId)
                })
            }
            val note = listOfNotNull(
                alerts?.others?.takeIf { it > 0 }?.let { if (it == 1) "E un altro cliente." else "E altri $it clienti." },
                if (alerts == null || !alerts.complete) "Qualche dato non si legge: può mancare un avviso." else null).joinToString(" ")
            if (note.isNotEmpty()) clientsBody.addView(context.geSignatureText(note, GeType.BODY_SM))
            clientsBody.addView(checkInButton(context))
        }
    }

    private fun renderToLog(rows: List<ClientOutlookReader.ToLog>) {
        val context = context ?: return
        toLogBody.removeAllViews()
        rows.take(MAX_TO_LOG).forEach { row ->
            toLogBody.addView(card(context) {
                addView(context.ge360Eyebrow("Da segnare"))
                addView(context.geSignatureText(row.meeting.title + if (row.name in row.meeting.title) "" else " · " + row.name, GeType.H3, true))
                addView(context.geSignatureText("Finito " + ClientJourneyPolicy.whenLabel(row.meeting.end, DealReader.zone), GeType.BODY_SM))
                addView(context.geActionBar(
                    context.geSecondaryButton("Non serve") {
                        ClientOutlookReader.skip(context, row.meeting.id)
                        loadClientAlerts()
                    },
                    context.gePrimaryButton("Segna com'è andata") { checkIn(row.meeting.clientId) }))
            })
        }
    }

    private fun checkInButton(context: Context): View = context.geSecondaryButton("Segna su un altro cliente") { chooseClient() }.apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = context.dp(GeSpace.SM) }
    }

    private fun chooseClient() {
        val host = activity ?: return
        val app = host.applicationContext
        host.geLoad(work = { ClientStore(app).use { it.search() }.filter { it.ge360Id.isNotBlank() } }) { result ->
            if (!isAdded || view == null) return@geLoad
            result.onSuccess { clients ->
                if (clients.isEmpty()) Toast.makeText(app, "Nessun cliente in archivio", Toast.LENGTH_LONG).show()
                // Il telefono distingue due clienti con lo stesso nome.
                else host.geSearchChoice("Quale cliente?", clients.map { listOf(it.fullName(), it.phone).filter { part -> part.isNotBlank() }.joinToString(" · ") }) {
                    checkIn(clients[it].ge360Id)
                }
            }.onFailure { Toast.makeText(app, "Clienti non leggibili: riprova", Toast.LENGTH_LONG).show() }
        }
    }

    private fun checkIn(clientId: String) {
        val host = activity ?: return
        // Una promessa appena fatta entra anche in «Da fare oggi».
        ClientCheckInSheet.show(host, clientId) { if (isAdded && view != null) { loadClientAlerts(); loadDay() } }
    }

    private fun renderSiteDay(data: SiteDayToday?) {
        val context = context ?: return
        siteDayBody.removeAllViews()
        if (data == null) return
        val today = SiteDayStore.today()
        data.today.forEach { phase ->
            val photos = data.photos[phase.site.id] ?: 0
            val needsPhoto = phase.photosRequired > 0 && photos == 0
            val detail = listOf(phase.dayLabel.replaceFirstChar { it.uppercase() },
                if (needsPhoto) "1 foto richiesta" else "${phase.tasks.count { it.done }} di ${phase.tasks.size} voci fatte")
                .filter { it.isNotBlank() }.joinToString("  ·  ")
            // Figma P3·2a: card bianca, sopratitolo arancione, titolo 21, riga grigia, "Apri fase" blu.
            val open = { startActivity(SiteDayPhaseActivity.launch(context, phase.site.id, today, phase.phase)) }
            siteDayBody.addView(com.google.android.material.card.MaterialCardView(context).apply {
                applyGe360Card(stroke = Ge360Brand.Surface, radiusDp = GeRadius.CARD + 2)
                strokeWidth = 0
                isClickable = true
                isFocusable = true
                contentDescription = "Oggi a ${phase.site.title}: ${phase.title}. $detail. Apri fase"
                setOnClickListener { open() }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    setPadding(context.dp(GeSpace.LG + 2), context.dp(GeSpace.LG), context.dp(GeSpace.LG + 2), context.dp(GeSpace.LG))
                    addView(context.ge360Eyebrow("Oggi a " + phase.site.title))
                    addView(TextView(context).apply {
                        text = phase.title
                        textSize = GeType.TITLE - 1
                        setTextColor(Ge360Brand.Text)
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setPadding(0, context.dp(GeSpace.XS), 0, 0)
                    })
                    addView(TextView(context).apply {
                        text = detail
                        textSize = GeType.BODY
                        setTextColor(Ge360Brand.TextSecondary)
                        setPadding(0, context.dp(GeSpace.XS), 0, 0)
                    })
                    addView(TextView(context).apply {
                        text = "Apri fase"
                        textSize = GeType.H3
                        setTextColor(Ge360Brand.TechnicalBlue)
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setPadding(0, context.dp(GeSpace.MD), 0, 0)
                    })
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(GeSpace.MD) })
        }
        val load = data.tomorrow
        if (!load.empty) {
            val text = listOfNotNull("${load.loaded} su ${load.total} caricati",
                load.toBuy.size.takeIf { it > 0 }?.let { "$it da comprare" },
                load.missing.takeIf { it > 0 }?.let { "$it mancanti" }).joinToString(" · ")
            siteDayBody.addView(context.geStatusRow("Carico di domani",
                load.sites.joinToString(", ") { it.site.title } + " · " + text,
                if (load.total > 0 && load.loaded == load.total) "Pronto" else "Apri",
                if (load.missing > 0) GeTone.DANGER else if (load.loaded == load.total) GeTone.SUCCESS else GeTone.ACCENT) {
                startActivity(Intent(context, SiteLoadActivity::class.java)
                    .putExtra(SiteLoadActivity.EXTRA_DATE, today.plusDays(1).toString()))
            })
        }
    }

    // -----------------------------------------------------------------------
    // Testata
    // -----------------------------------------------------------------------

    private fun formattedDate(today: LocalDate): String =
        runCatching { today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN))
            .replaceFirstChar { it.uppercase() } }.getOrDefault(today.toString())

    private fun greeting(): String = when (java.time.LocalTime.now().hour) {
        in 5..12 -> "Buongiorno"
        in 13..17 -> "Buon pomeriggio"
        else -> "Buonasera"
    }

    /** Date and greeting, with search one tap away. No card: the page itself is the frame. */
    private fun buildHeader(context: Context): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            dayHeader = context.ge360Eyebrow(formattedDate(dashboardDate))
            addView(dayHeader)
            addView(context.geSignatureText(greeting(), GeType.DISPLAY, true))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(context.geSecondaryButton("Cerca") {
            (activity as? MainActivity)?.showUniversalSearch()
        }.apply { contentDescription = "Cerca in GE360" })
    }

    private fun applyDashboard() {
        val context = requireContext()
        shortcutsBody.removeAllViews()
        shortcutsBody.addView(context.geSectionLabel("Registra"))
        shortcutsBody.addView(context.geResponsiveTiles(dashboard.shortcuts.map { shortcut ->
            // Figma "01 · Oggi": ogni gesto ha la sua icona in un quadrato tenue.
            val (icon, fill) = when (shortcut) {
                DashboardPolicy.Shortcut.HOURS -> R.drawable.ic_today_hours to Ge360Brand.Background
                DashboardPolicy.Shortcut.PHOTO -> R.drawable.ic_today_photo to Ge360Brand.ForestSoft
                DashboardPolicy.Shortcut.EXPENSE, DashboardPolicy.Shortcut.RECEIPT -> R.drawable.ic_today_expense to Ge360Brand.PrimarySoft
                DashboardPolicy.Shortcut.SCAN -> R.drawable.ic_today_scan to Ge360Brand.SuccessSoft
                else -> null to Ge360Brand.PrimarySoft
            }
            context.geActionTile(shortcut.label, shortcut.hint, icon, fill) {
                startActivity(SmartNavigation.intent(context, shortcut.route))
            }
        }))
        shortcutsBody.addView(context.geActionBar(
            context.geSecondaryButton("Altre azioni") {
                val actions = DashboardPolicy.Shortcut.values().toList()
                context.geSearchChoice("Azioni rapide", actions.map { it.label }) { index ->
                    startActivity(SmartNavigation.intent(context, actions[index].route))
                }
            },
            context.geSecondaryButton("Personalizza") { customizeDashboard() }
        ))
        teamCard.visibility = if (dashboard.showTeam) View.VISIBLE else View.GONE
        jarvisCard.visibility = if (dashboard.showJarvis) View.VISIBLE else View.GONE
        organizationCard.visibility = if (dashboard.showOrganization) View.VISIBLE else View.GONE
    }

    private fun customizeDashboard() {
        val context = requireContext()
        var selected = dashboard.shortcuts
        val team = CheckBox(context).apply { text = "Squadra di oggi"; isChecked = dashboard.showTeam }
        val jarvis = CheckBox(context).apply { text = "Jarvis"; isChecked = dashboard.showJarvis }
        val organization = CheckBox(context).apply { text = "Organizzazione"; isChecked = dashboard.showOrganization }
        context.geBottomSheet("Personalizza Oggi", "Scegli da 1 a 4 azioni. L'ordine segue la selezione.") { form, sheet ->
            DashboardPolicy.Shortcut.values().forEach { shortcut ->
                val choice = CheckBox(context).apply {
                    text = shortcut.label + " · " + shortcut.hint
                    isChecked = shortcut in selected
                    minimumHeight = context.dp(GeTouch.MINIMUM)
                }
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
            form.addView(context.geSectionLabel("Pannelli facoltativi"))
            listOf(team, jarvis, organization).forEach {
                it.minimumHeight = context.dp(GeTouch.MINIMUM)
                form.addView(it)
            }
            form.addView(context.geSignatureText("Timer e cose da fare restano sempre visibili.", GeType.BODY_SM))
            form.addView(context.geActionBar(
                context.geSecondaryButton("Ripristina") {
                    dashboard = DashboardPolicy.Layout()
                    preferences.save(dashboard)
                    applyDashboard()
                    sheet.dismiss()
                    loadDay()
                },
                context.gePrimaryButton("Salva") {
                    if (selected.isEmpty()) {
                        Toast.makeText(context, "Scegli almeno un'azione", Toast.LENGTH_SHORT).show()
                    } else {
                        dashboard = DashboardPolicy.Layout(selected, team.isChecked, jarvis.isChecked, organization.isChecked)
                        preferences.save(dashboard)
                        applyDashboard()
                        sheet.dismiss()
                        loadDay()
                    }
                }
            ))
        }.show()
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
        addView(context.ge360Eyebrow("Lavorazioni"))
        addView(context.geSignatureText("Cantieri di oggi", GeType.H2, true))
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
        fun choice(options:List<Pair<String?,String>>,value:String?)=android.widget.Spinner(context).apply {
            adapter=android.widget.ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,options.map { it.second })
            setSelection(options.indexOfFirst { it.first==value }.coerceAtLeast(0))
        }
        val site=choice(sites,boardSite);val person=choice(people,boardPerson)
        context.geBottomSheet("Filtra lavorazioni") { form, sheet ->
            form.geLabeledField("Cantiere", site)
            form.geLabeledField("Dipendente", person)
            form.addView(context.geActionBar(
                context.geSecondaryButton("Azzera") { boardSite=null;boardPerson=null;sheet.dismiss();selectBoard(boardFilter) },
                context.gePrimaryButton("Applica") {
                    boardSite=sites[site.selectedItemPosition].first;boardPerson=people[person.selectedItemPosition].first
                    sheet.dismiss();selectBoard(boardFilter)
                }))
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
            operationsBody.addView(context.geSecondaryButton("$label · $total") {
                boardSite = null
                boardPerson = null
                selectBoard(filter)
            }.apply {
                contentDescription = "$label, $total" + if (boardFilter == filter && boardSite == null && boardPerson == null) ", selezionato" else ""
            })
        }
        operationsBody.addView(context.geSignatureText("Una lavorazione può comparire in più categorie.", GeType.BODY_SM))
        operationsBody.addView(context.geSecondaryButton("Presenze di oggi") {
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
        })
        operationsBody.addView(context.gePrimaryButton("+ Registra") { openRegister(read,boardSite) }.apply { isEnabled=!operationsBusy })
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
            addView(choice, LinearLayout.LayoutParams(context.dp(GeTouch.MINIMUM), context.dp(GeTouch.MINIMUM)))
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

    private fun buildDayCard(context: Context): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(context.geSectionLabel("Da fare oggi"))
        dayTitle = context.geSignatureText("Piano del giorno", GeType.H3, true).apply {
            setPadding(context.dp(GeSpace.XS), 0, context.dp(GeSpace.XS), 0)
        }
        addView(dayTitle)
        dayWarning = context.geSignatureText("", GeType.BODY_SM).apply {
            setTextColor(Ge360Brand.Warning)
            visibility = View.GONE
        }
        addView(dayWarning)
        dayBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        dayBody.addView(context.geSignatureText("Lettura in corso…", GeType.BODY_SM))
        addView(dayBody)
        addView(context.geSecondaryButton("Apri giornata completa") {
            startActivity(Intent(context, OperationalDayActivity::class.java))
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
        if(dashboardDate!=day) { dashboardDate=day;dayHeader.text=formattedDate(day).uppercase() }
        val loadTeam = dashboard.showTeam
        operationsRead = null
        operationsBody.removeAllViews()
        operationsBody.addView(requireContext().geSignatureText("Aggiornamento lavorazioni…", GeType.BODY_SM))
        dayTitle.text = "Piano del giorno in verifica"
        dayTitle.setTextColor(Ge360Brand.Text)
        dayWarning.visibility = View.GONE
        dayBody.removeAllViews()
        dayBody.addView(requireContext().geSignatureText("Lettura in corso…", GeType.BODY_SM))
        // Keep the last timer on screen while re-reading: it is still the best information.
        if (heroStartedAt == null) hero.show("Adesso", "Lettura timer…")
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
            val pays = runCatching { PayReminders.due(app, day, includeLastWeek = true) }
                .onFailure { warnings += "Paghe collaboratori non verificate" }.getOrNull()
            val inbox = runCatching { ExpenseInbox.read(app) }.getOrNull()
            val greetings = runCatching { GreetingsReader.summary(app) }
                .onFailure { warnings += "Auguri non verificati" }.getOrNull()
            // Si leggono solo se oggi c'e' qualcuno da risentire.
            val deals = if ((plan.overdue + plan.today).none { followUp(it) != null }) emptyMap()
                else runCatching { DealReader.deals(app).associateBy { it.number.trim() } }.getOrDefault(emptyMap())
            HomeSnapshot(plan, operations, warnings.distinct(), jobs, timers, assignments, pays, inbox, greetings, deals)
        }) { outcome ->
            if (!isAdded || view == null) return@submit
            outcome.onSuccess { snapshot ->
                operationsRead = snapshot.operations
                renderOperations()
                renderDay(snapshot.plan, snapshot.warnings, snapshot.pays, snapshot.inbox, snapshot.greetings, snapshot.deals)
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

    /** Il ricontatto di un cliente, null per tutto il resto dell'agenda. */
    private fun followUp(item: AgendaDayItem): AgendaEntry? = item.entry?.takeIf {
        it.clientGe360Id.isNotBlank() && it.title.startsWith(ClientFlowWiring.FOLLOW_UP_PREFIX) }

    private fun renderDay(snapshot: AgendaDaySnapshot, warnings: List<String>,
                          pays: List<PayReminders.Due>?, inbox: ExpenseInbox.Summary?,
                          greetings: GreetingsReader.Summary?, deals: Map<String, DealBoard.Deal>) {
        val context = requireContext()
        fun dealOf(item: AgendaDayItem) = followUp(item)?.let { entry ->
            deals[DealReader.numberOf(entry)]?.takeIf { it.clientGe360Id == entry.clientGe360Id } }
        val priority = HomeIntelligence.priority(snapshot, warnings.isNotEmpty(),
            arrange = { items -> DealBoard.hottestFirst(items) { dealOf(it)?.heat } },
            always = { ClientOutlookReader.isPromise(it.entry) })
        val money = TodayList.moneyRows(pays.orEmpty(), inbox)
        dayTitle.text = TodayList.title(priority.title, money.size)
        dayTitle.setTextColor(if (snapshot.overdue.isNotEmpty() || money.any { it.urgent }) Ge360Brand.Danger else Ge360Brand.Text)
        dayWarning.text = if (warnings.isEmpty()) "" else "Dati parziali · " + warnings.joinToString(" · ")
        dayWarning.visibility = if (warnings.isEmpty()) View.GONE else View.VISIBLE
        dayBody.removeAllViews()
        // Money first: a forgotten payment costs more than a forgotten note.
        money.forEach { row ->
            dayBody.addView(context.geStatusRow(row.title, row.detail, row.value,
                if (row.urgent) GeTone.DANGER else GeTone.ACCENT) { openMoneyRow(row.kind) })
        }
        // Passo 6: "Auguri: 9 da inviare" e, il lunedi', l'anteprima della settimana.
        val greetingRows = TodayList.greetingRows(greetings?.pending ?: 0, greetings?.labels.orEmpty(), greetings?.weekPreview.orEmpty())
        greetingRows.forEach { row ->
            dayBody.addView(context.geStatusRow(row.title, row.detail, row.value,
                if (row.title.startsWith("Auguri")) GeTone.ACCENT else GeTone.INFO) { openMoneyRow(row.kind) })
        }
        priority.items.forEach { item ->
            val overdue = item in snapshot.overdue
            val label = when {
                overdue -> "In arretrato"
                item in snapshot.today -> "Oggi"
                else -> "Promemoria senza data"
            }
            dayBody.addView(context.geStatusRow(
                HomeAuditPolicy.priorityTitle(item.title, item.entry?.scope),
                label + (dealOf(item)?.let { " · " + it.heat.label } ?: "") + if (item.description.isBlank()) "" else " · " + item.description,
                tone = when {
                    overdue -> GeTone.DANGER
                    item in snapshot.today -> GeTone.INFO
                    else -> GeTone.NEUTRAL
                }
            ) {
                // Passo 2: un ricontatto apre la strategia del cliente, con il messaggio pronto.
                val entry = followUp(item)
                if (entry != null) startActivity(Intent(context, FollowUpStrategyActivity::class.java)
                    .putExtra(FollowUpStrategyActivity.EXTRA_CLIENT_ID, entry.clientGe360Id)
                    .putExtra(FollowUpStrategyActivity.EXTRA_ESTIMATE_ID, dealOf(item)?.estimateGe360Id.orEmpty()))
                else if (ClientOutlookReader.isPromise(item.entry)) ClientStoryActivity.open(context, item.entry?.clientGe360Id.orEmpty())
                else startActivity(Intent(context, OperationalDayActivity::class.java))
            })
        }
        if (money.isEmpty() && greetingRows.isEmpty() && priority.items.isEmpty()) {
            dayBody.addView(context.geSignatureText(priority.detail, GeType.BODY_SM).apply {
                setPadding(context.dp(GeSpace.XS), context.dp(GeSpace.SM), context.dp(GeSpace.XS), 0)
            })
        } else if (priority.detail.isNotBlank() && priority.items.isNotEmpty()) {
            dayBody.addView(context.geSignatureText(priority.detail, GeType.BODY_SM).apply {
                setPadding(context.dp(GeSpace.XS), context.dp(GeSpace.SM), context.dp(GeSpace.XS), 0)
            })
        }
        if (warnings.isNotEmpty()) dayBody.addView(context.geSecondaryButton("Riprova lettura") { loadDay() })
    }

    private fun openMoneyRow(kind: TodayList.Kind) {
        val context = requireContext()
        when (kind) {
            TodayList.Kind.PAY -> startActivity(SmartNavigation.intent(context, SmartNavigation.Route.COLLABORATORS))
            TodayList.Kind.DOCUMENTS -> runCatching {
                startActivity(Intent(Ge360Contracts.ACTION_DOCUMENT_EXPENSES).setPackage(context.packageName))
            }.onFailure { startActivity(SmartNavigation.intent(context, SmartNavigation.Route.EXPENSES)) }
            TodayList.Kind.GREETINGS -> startActivity(Intent(context, GreetingsTodayActivity::class.java))
        }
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

    /** Fills the hero card: the running timer, or what to start. */
    private fun renderWork(jobs: List<JobsiteRecord>?, timers: List<WorkSession>?) {
        val context = requireContext()
        val summary = HomeIntelligence.work(jobs, timers)
        val goToHours = { startActivity(SmartNavigation.intent(context, SmartNavigation.Route.HOURS)) }
        hero.extra.removeAllViews()
        view?.removeCallbacks(heroTicker)
        val running = timers.orEmpty().sortedBy { it.startedAt }
        when {
            timers == null -> {
                heroStartedAt = null
                hero.show("Adesso", "Timer non verificati", detailText = "Nessun dato cancellato.")
                hero.setAction("Riprova") { loadDay() }
            }
            running.isNotEmpty() -> {
                val first = running.first()
                heroStartedAt = first.startedAt
                val site = first.jobsiteTitle.ifBlank { first.jobsiteCode.ifBlank { "Cantiere non indicato" } }
                val people = running.filter { it.jobsiteId == first.jobsiteId }
                    .map { it.collaborator.ifBlank { "Collaboratore" } }.distinct()
                val others = running.count { it.jobsiteId != first.jobsiteId }
                hero.show(
                    "In corso" + if (first.jobsiteCode.isBlank()) "" else " · " + first.jobsiteCode,
                    site,
                    elapsed(first.startedAt),
                    people.joinToString(" + ") + if (others > 0) " · altri $others timer su altri cantieri" else ""
                )
                hero.setAction("Vai al timer · fine lavoro", goToHours)
                startTicker()
            }
            else -> {
                heroStartedAt = null
                hero.show("Adesso", "Nessun timer attivo", detailText = summary.detail.lineSequence().firstOrNull().orEmpty())
                hero.setAction("Inizia lavoro", goToHours)
                summary.jobs.forEach { job ->
                    hero.extra.addView(context.geSecondaryButton(job.displayTitle().ifBlank { "Apri cantiere" }) {
                        openJobsite(job)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.SM) })
                }
                if ((jobs?.size ?: 0) > summary.jobs.size) {
                    hero.extra.addView(context.geSecondaryButton("Tutti i cantieri attivi") {
                        startActivity(Intent(context, JobsitesActivity::class.java))
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.SM) })
                }
            }
        }
        if (jobs == null && timers != null) hero.extra.addView(context.geSignatureText("Cantieri non disponibili", GeType.BODY_SM).apply {
            setTextColor(Ge360Brand.OnInverse)
        })
    }

    private fun startTicker() {
        view?.removeCallbacks(heroTicker)
        if (heroStartedAt != null) view?.postDelayed(heroTicker, TICK_MS)
    }

    /** "2:14" — hours and minutes since [startedAt]; seconds would only add noise. */
    private fun elapsed(startedAt: Long): String {
        val minutes = ((System.currentTimeMillis() - startedAt).coerceAtLeast(0L) / 60_000L)
        return "%d:%02d".format(minutes / 60, minutes % 60)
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

    /** Secondary destinations, one readable row each. */
    private fun buildMoreLinks(context: Context): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(context.geSectionLabel("Altro"))
        fun add(title: String, hint: String, onClick: () -> Unit) {
            addView(shortcutRow(context, title, hint, onClick), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { if (childCount > 1) topMargin = context.dp(GeSpace.SM) })
        }
        add("Carico di domani", "Fase per fase: cosa caricare, cosa manca, cosa comprare") {
            startActivity(Intent(context, SiteLoadActivity::class.java))
        }
        add("Domani: porto e compro", "Furgone, materiali da prendere") {
            startActivity(Intent(context, TomorrowActivity::class.java))
        }
        add("Conti e previsioni", "Entrate, uscite, fine mese") { (activity as? MainActivity)?.openConti() }
        add("Auguri ai clienti", "Natale, Pasqua, compleanni: messaggi pronti") {
            startActivity(Intent(context, GreetingsTodayActivity::class.java))
        }
        add("Riepilogo completo", "Numeri, cantieri da controllare, economia") {
            (activity as? MainActivity)?.openFullDashboard()
        }
        add("Tutti gli strumenti", "Cerca una funzione o un modulo") {
            (activity as? MainActivity)?.showUniversalSearch()
        }
    }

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

    private companion object {
        /** The hero clock shows minutes: refreshing twice a minute is enough. */
        const val TICK_MS = 30_000L
        const val MAX_TO_LOG = 2
    }
}
