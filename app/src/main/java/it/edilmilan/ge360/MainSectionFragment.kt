package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.ui.geSearchChoice
import it.edilmilan.ge360.jarvis.ProactiveAlertsActivity
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import it.edilmilan.ge360.agenda.AgendaActivity
import it.edilmilan.ge360.agenda.OperationalDayActivity
import it.edilmilan.ge360.agenda.OperationsPlanningActivity
import it.edilmilan.ge360.agenda.WeeklySitePlannerActivity
import it.edilmilan.ge360.attrezzi.ToolsHubActivity
import it.edilmilan.ge360.backup.BackupActivity
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import java.time.LocalDate
import it.edilmilan.ge360.core.common.DealBoard
import it.edilmilan.ge360.core.common.ui.geDealRow
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.cantieri.JobsitesActivity
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.geActionTile
import it.edilmilan.ge360.core.common.ui.geResponsiveTiles
import it.edilmilan.ge360.core.common.ui.geCompactHeader
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.applyGe360Primary
import it.edilmilan.ge360.core.common.ui.applyGe360Secondary
import it.edilmilan.ge360.core.common.ui.ge360AccentLine
import it.edilmilan.ge360.core.common.ui.ge360Badge
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.fisco.FiscalActivity
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.giornata.CollaboratorsActivity
import it.edilmilan.ge360.giornata.DailyWorkActivity
import it.edilmilan.ge360.jarvis.JarvisActivity
import it.edilmilan.ge360.marketing.MarketingActivity
import it.edilmilan.ge360.messaggi.MessagesActivity
import it.edilmilan.ge360.planimetrie.FloorPlanEditorActivity
import it.edilmilan.ge360.planimetrie.FloorPlanStore
import it.edilmilan.ge360.planimetrie.FloorPlansActivity
import it.edilmilan.ge360.preventivi.EstimateDashboard
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.preventivi.SimpleEstimateActivity
import it.edilmilan.ge360.preventivi.SimpleEstimatePricing
import it.edilmilan.ge360.scanner.ScannerActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import it.edilmilan.ge360.sync.DataHubAutoSync
import it.edilmilan.ge360.sync.DataHubFileSync
import it.edilmilan.ge360.sync.DataHubSyncCoordinator

/**
 * Pagine principali della shell GE360.
 * I moduli operativi restano Activity indipendenti: questa schermata li organizza,
 * mostra i dati essenziali e mantiene semplice la navigazione principale.
 */
class MainSectionFragment : Fragment() {
    private lateinit var content: LinearLayout
    private var jobsiteFilter = "In corso"
    private val section: String get() = arguments?.getString(ARG_SECTION).orEmpty()

    override fun onCreateView(
        inflater: android.view.LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        content = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(118))
        }
        return ScrollView(requireContext()).apply {
            setBackgroundColor(Ge360Brand.Background)
            isFillViewport = true
            clipToPadding = false
            addView(content)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render()
    }

    private fun render() {
        content.removeAllViews()
        when (section) {
            SECTION_JOBSITES -> renderJobsites()
            SECTION_ESTIMATES -> renderEstimates()
            SECTION_FLOORPLANS -> renderFloorPlans()
            else -> renderMore()
        }
    }

    private fun renderJobsites() {
        title("Cantieri", "Il lavoro corrente al centro. Foto, documenti, giornate, costi e cronologia nello stesso posto.")
        primaryButton("Apri gestione cantieri") { open(JobsitesActivity::class.java) }

        val store = JobsiteStore(requireContext().applicationContext)
        val rows = try { store.list() } finally { store.close() }
        val active = rows.count { it.status == JobsiteStore.STATUS_ACTIVE }
        val scheduled = rows.count { it.status == JobsiteStore.STATUS_SCHEDULED }
        val inspections = rows.count { it.status == JobsiteStore.STATUS_INSPECTION }

        metricRow(
            Triple("IN CORSO", active.toString(), Ge360Brand.PrimarySoft),
            Triple("PROGRAMMATI", scheduled.toString(), BLUE_SOFT),
            Triple("SOPRALLUOGHI", inspections.toString(), Ge360Brand.ForestSoft)
        )

        // Filtri e avvisi: si vede subito dove serve attenzione, senza aprire ogni cantiere.
        val today = java.time.LocalDate.now()
        val workflow = JobsiteWorkflowStore(requireContext().applicationContext)
        val cards = try {
            rows.filter { it.status in OPERATIVE_STATUSES }.map { job ->
                val tasks = runCatching { workflow.tasks(job.ge360Id) }.getOrDefault(emptyList())
                val summary = runCatching { workflow.summary(job.ge360Id) }.getOrNull()
                val next = tasks.filter { JobsiteTodoPolicy.isOpen(it) && !JobsiteTodoPolicy.isTodo(it) }
                    .minByOrNull { it.sortOrder }?.title.orEmpty()
                JobsiteCard(job, summary?.completionPercent ?: 0, next, JobsiteTodoPolicy.badges(tasks, today))
            }
        } finally {
            workflow.close()
        }
        content.addView(requireContext().geFilterRow(JOB_FILTERS, jobsiteFilter) { jobsiteFilter = it; render() })
        val shown = cards.filter { card ->
            when (jobsiteFilter) {
                "In corso" -> card.job.status == JobsiteStore.STATUS_ACTIVE
                "Programmati" -> card.job.status == JobsiteStore.STATUS_SCHEDULED || card.job.status == JobsiteStore.STATUS_INSPECTION
                "Con avvisi" -> card.badges.urgent > 0
                else -> true
            }
        }
        if (shown.isEmpty()) {
            emptyState("Nessun cantiere qui", "Cambia filtro in alto per vedere gli altri cantieri.")
        } else {
            shown.forEach { content.addView(jobsiteCard(it)) }
        }
    }

    private data class JobsiteCard(val job: JobsiteRecord, val percent: Int, val next: String, val badges: JobsiteTodoPolicy.Badges)

    private fun jobsiteCard(card: JobsiteCard): View {
        val ctx = requireContext()
        return com.google.android.material.card.MaterialCardView(ctx).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            strokeWidth = dp(1)
            strokeColor = Ge360Brand.Border
            setCardBackgroundColor(Ge360Brand.Surface)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) }
            isClickable = true
            isFocusable = true
            setOnClickListener { openJobsite(card.job) }
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(TextView(ctx).apply {
                        text = card.job.displayTitle()
                        textSize = 16f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(Ge360Brand.Text)
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(TextView(ctx).apply {
                        text = card.job.status
                        textSize = 13f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(if (card.job.status == JobsiteStore.STATUS_ACTIVE) Ge360Brand.Success else Ge360Brand.Warning)
                    })
                })
                addView(android.widget.ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    progress = card.percent
                    progressTintList = android.content.res.ColorStateList.valueOf(Ge360Brand.Success)
                    layoutParams = LinearLayout.LayoutParams(-1, dp(10)).apply { topMargin = dp(6) }
                })
                addView(TextView(ctx).apply {
                    text = "${card.percent}%" + if (card.next.isNotBlank()) " · Prossimo: ${card.next}" else ""
                    textSize = 13f
                    setTextColor(Ge360Brand.TextSecondary)
                    setPadding(0, dp(4), 0, 0)
                })
                val badges = buildList {
                    if (card.badges.urgent > 0) add(Triple("${card.badges.urgent} in scadenza", Ge360Brand.DangerSoft, Ge360Brand.Danger))
                    if (card.badges.open > 0) add(Triple("${card.badges.open} da fare", Ge360Brand.SurfaceWarm, Ge360Brand.Text))
                }
                if (badges.isNotEmpty()) addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(6), 0, 0)
                    badges.forEach { (label, fill, ink) ->
                        addView(TextView(ctx).apply {
                            text = label
                            textSize = 12f
                            setTypeface(typeface, android.graphics.Typeface.BOLD)
                            setTextColor(ink)
                            setPadding(dp(8), dp(3), dp(8), dp(3))
                            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(fill) }
                        }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
                    }
                })
            })
        }
    }

    private fun renderEstimates() {
        title("Preventivi", "Cosa c'è da fare oggi")
        primaryButton("+ Nuovo preventivo") { startActivity(SimpleEstimateActivity.newIntent(requireContext())) }

        val rows = runCatching {
            EstimateStore(requireContext().applicationContext).use { it.dashboardRows() }
        }.getOrElse {
            emptyState("Preventivi non disponibili", "Riapri la schermata; se il problema resta, controlla il Centro diagnostico.")
            secondaryButton("Tutti i preventivi") { open(EstimatesActivity::class.java) }
            return
        }
        // Le trattative hanno la loro lista: qui servono solo i preventivi ancora da finire.
        val summary = EstimateDashboard.summarize(rows, System.currentTimeMillis(), limit = Int.MAX_VALUE)
        val unfinished = summary.followUps.filter { it.badge != EstimateDashboard.Badge.CALL && it.badge != EstimateDashboard.Badge.SENT }

        tileRow(
            estimateTile("In attesa", summary.waiting.toString(), "valgono ${SimpleEstimatePricing.money(summary.waitingValue)}",
                Ge360Brand.Surface, Ge360Brand.TextSecondary),
            estimateTile("Da finire", summary.toFinish.toString(),
                if (summary.toFinishWithPrices > 0) "${summary.toFinishWithPrices} con voci incomplete" else "bozze da completare",
                Ge360Brand.Surface, Ge360Brand.TextSecondary)
        )
        val today = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        fun todayTile(count: Int?) {
            today.removeAllViews()
            tileRow(
                estimateTile("Accettati", summary.accepted.toString(), SimpleEstimatePricing.money(summary.acceptedValue),
                    Ge360Brand.SuccessSoft, Ge360Brand.Success),
                estimateTile("Da sentire oggi", count?.toString() ?: "–", "tra quelli in attesa",
                    if ((count ?: 0) > 0) Ge360Brand.WarningSoft else Ge360Brand.Surface,
                    if ((count ?: 0) > 0) Ge360Brand.Warning else Ge360Brand.TextSecondary),
                into = today)
        }
        todayTile(if (summary.waiting == 0) 0 else null)
        content.addView(today)

        if (rows.isEmpty()) emptyState("Nessun preventivo", "Tocca «Nuovo preventivo» per prepararne uno.")
        if (summary.waiting > 0) {
            sectionTitle("Da chiudere")
            val box = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            box.addView(requireContext().geSignatureText("Lettura delle trattative…", GeType.BODY_SM))
            content.addView(box)
            loadDeals(box, ::todayTile)
        }
        if (unfinished.isNotEmpty()) {
            sectionTitle("Da finire")
            unfinished.take(MAX_UNFINISHED).forEach { follow ->
                val row = follow.row
                val (fill, ink) = when (follow.badge) {
                    EstimateDashboard.Badge.PRICES -> Ge360Brand.WarningSoft to Ge360Brand.Warning
                    EstimateDashboard.Badge.READY -> Ge360Brand.SuccessSoft to Ge360Brand.Success
                    else -> Ge360Brand.SurfaceWarm to Ge360Brand.TextSecondary
                }
                listCard(row.displayClient(), row.displayWork() + " · " + SimpleEstimatePricing.money(row.finalTotal),
                    follow.badge.label, fill, ink) {
                    startActivity(SimpleEstimateActivity.newIntent(requireContext(), estimateId = row.ge360Id))
                }
            }
            if (unfinished.size > MAX_UNFINISHED) secondaryButton("Altri ${unfinished.size - MAX_UNFINISHED} da finire") {
                open(EstimatesActivity::class.java)
            }
        }
        secondaryButton("Tutti i preventivi") { open(EstimatesActivity::class.java) }
        secondaryButton("Non acquisiti") { open(LostEstimatesActivity::class.java) }
    }

    /** Trattative dalla piu' calda: tocco sul pallino = temperatura, tocco sulla riga = strategia. */
    private fun loadDeals(box: LinearLayout, onToday: (Int?) -> Unit) {
        val host = activity ?: return
        host.geLoad({ DealReader.deals(host.applicationContext) }) { result ->
            // Intanto si puo' aver cambiato sezione: la lista vecchia non si tocca piu'.
            if (!isAdded || box.parent == null) return@geLoad
            box.removeAllViews()
            result.onSuccess { deals ->
                val now = LocalDate.now(DealReader.zone)
                onToday(deals.count { it.dueToday(now) })
                fun add(list: List<DealBoard.Deal>) = list.forEach { deal ->
                    box.addView(host.geDealRow(deal.title(), DealBoard.detail(deal, now), SimpleEstimatePricing.money(deal.total), deal.heat,
                        onDot = { DealSheet.show(host, deal) { if (isAdded) render() } },
                        onClick = { DealSheet.openStrategy(host, deal) }))
                }
                add(deals.take(MAX_DEALS))
                val rest = deals.drop(MAX_DEALS)
                if (rest.isNotEmpty()) {
                    lateinit var more: View
                    more = host.geSecondaryButton("Altre ${rest.size} trattative") { box.removeView(more); add(rest) }
                    box.addView(more)
                }
            }.onFailure {
                box.addView(host.geSignatureText("Trattative non disponibili: le trovi in «Tutti i preventivi».", GeType.BODY))
            }
        }
    }

    private fun tileRow(left: View, right: View, into: LinearLayout = content) {
        val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(5) })
        row.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(5) })
        into.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) })
    }

    private fun estimateTile(label: String, value: String, detail: String, fill: Int, ink: Int): View =
        MaterialCardView(requireContext()).apply {
            applyGe360Card(fill = fill, stroke = if (fill == Ge360Brand.Surface) Ge360Brand.Border else fill, radiusDp = 16)
            contentDescription = "$label: $value, $detail"
            addView(LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                minimumHeight = dp(96)
                setPadding(dp(14), dp(12), dp(12), dp(12))
                addView(TextView(requireContext()).apply {
                    text = label
                    textSize = GeType.BODY_SM
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(ink)
                })
                addView(TextView(requireContext()).apply {
                    text = value
                    textSize = 28f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Ge360Brand.ForestDark)
                })
                addView(TextView(requireContext()).apply {
                    text = detail
                    textSize = GeType.BODY_SM
                    setTextColor(ink)
                    maxLines = 2
                })
            })
        }

    private fun renderFloorPlans() {
        title("Rilievi", "Misura prima, decidi dopo: un rilievo può restare indipendente oppure diventare preventivo e cantiere.")
        primaryButton("+ Nuovo rilievo") {
            startActivity(Intent(requireContext(), FloorPlansActivity::class.java).putExtra(FloorPlansActivity.EXTRA_CREATE_NEW, true))
        }

        val store = FloorPlanStore(requireContext().applicationContext)
        val rows = try { store.list() } finally { store.close() }
        val unlinked = rows.count { it.jobsiteId.isBlank() && it.estimateId.isBlank() }
        val linkedJob = rows.count { it.jobsiteId.isNotBlank() }
        val linkedEstimate = rows.count { it.estimateId.isNotBlank() }

        metricRow(
            Triple("NON COLLEGATI", unlinked.toString(), Ge360Brand.PrimarySoft),
            Triple("CANTIERI", linkedJob.toString(), Ge360Brand.SuccessSoft),
            Triple("PREVENTIVI", linkedEstimate.toString(), BLUE_SOFT)
        )

        sectionTitle("Ultimi rilievi")
        if (rows.isEmpty()) {
            emptyState("Nessun rilievo", "Puoi crearne uno anche prima di avere cliente, preventivo o cantiere.")
        } else {
            rows.take(7).forEach { plan ->
                val state = when {
                    plan.jobsiteId.isNotBlank() && plan.estimateId.isNotBlank() -> "Cantiere + preventivo"
                    plan.jobsiteId.isNotBlank() -> "Cantiere"
                    plan.estimateId.isNotBlank() -> "Preventivo"
                    else -> "Indipendente"
                }
                listCard(
                    title = plan.title,
                    subtitle = listOf(plan.kind, plan.clientName).filter { it.isNotBlank() }.joinToString(" · "),
                    badge = state
                ) {
                    startActivity(Intent(requireContext(), FloorPlanEditorActivity::class.java).putExtra(FloorPlanEditorActivity.EXTRA_PLAN_ID, plan.ge360Id))
                }
            }
        }

        secondaryButton("Vedi archivio rilievi") { open(FloorPlansActivity::class.java) }
    }

    private fun renderMore() {
        title("Altro", "Tutti gli strumenti operativi, ordinati senza affollare la Home.")
        secondaryButton("Cerca in GE360") { (activity as? MainActivity)?.showUniversalSearch() }
        primaryButton("Personale e paghe") { open(it.edilmilan.ge360.giornata.CompensationActivity::class.java) }
        sectionTitle("Lavoro e organizzazione")
        toolGrid(
            Tool("Calendario", "Appuntamenti, lavori, scadenze e squadra", OperationsPlanningActivity::class.java),
            Tool("La mia giornata", "Priorità, appuntamenti e cose da fare", OperationalDayActivity::class.java),
            Tool("Settimana cantieri", "Squadra, lavori e preparazione materiali", WeeklySitePlannerActivity::class.java),
            Tool("Note e attività", "Taccuino, promemoria e cose da fare", AgendaActivity::class.java),
            Tool("Clienti", "Contatti e follow-up", ClientsActivity::class.java),
            Tool("Giornata", "Ore e rapportino", DailyWorkActivity::class.java),
            Tool("Collaboratori", "Interni, artigiani e pagamenti", CollaboratorsActivity::class.java),
            Tool("Giornate e resa", "Chi ha lavorato, su cosa e quanto rende", CrewStatsActivity::class.java),
            Tool("Spese", "Entrate, costi e saldo", ExpensesActivity::class.java),
            Tool("Scanner", "PDF, OCR e documenti", ScannerActivity::class.java)
        )
        sectionTitle("Cantiere")
        toolGrid(
            Tool("Attrezzi e materiali", "Pacchetti e furgone", ToolsHubActivity::class.java),
            Tool("Galleria", "Foto dei cantieri", GalleryActivity::class.java),
            Tool("Messaggi", "Template e prompt", MessagesActivity::class.java),
            Tool("Fisco", "Regimi e simulazioni", FiscalActivity::class.java),
            Tool("Scadenze e DURC", "Tasse, contributi e documenti", ObligationsActivity::class.java)
        )
        sectionTitle("Riepiloghi")
        secondaryButton("Riepilogo cantieri") {
            (activity as? MainActivity)?.openSectionOverview(SECTION_JOBSITES)
        }
        secondaryButton("Riepilogo preventivi") {
            (activity as? MainActivity)?.openSectionOverview(SECTION_ESTIMATES)
        }
        secondaryButton("Riepilogo rilievi") {
            (activity as? MainActivity)?.openSectionOverview(SECTION_FLOORPLANS)
        }
        sectionTitle("Sistema")
        toolGrid(
            Tool("Marketing", "Lead, KPI e SEO", MarketingActivity::class.java),
            Tool("Jarvis", "Parla, checklist e promemoria", TalkActivity::class.java),
            Tool("Backup", "Backup e ripristino", BackupActivity::class.java),
            Tool("Centro diagnostico", "Integrità dati, documenti e backup", DiagnosticsActivity::class.java)
        )
        // Un solo Jarvis per tutti i giorni; il resto serve a chi mette a punto il sistema.
        secondaryButton("Jarvis · strumenti avanzati") {
            val host = requireActivity()
            val screens = listOf("Collegamento al server e addestramento" to JarvisActivity::class.java, "Avvisi dal server" to ProactiveAlertsActivity::class.java,
                "Proposte degli agenti" to AgentInboxActivity::class.java, "Dots Bridge" to UltronConnectActivity::class.java, "Briefing operativo" to JarvisOperationsActivity::class.java)
            host.geSearchChoice("Strumenti avanzati", screens.map { it.first }) { startActivity(Intent(host, screens[it].second)) }
        }
        secondaryButton("Centro conflitti Data Hub") {
            val app = requireContext().applicationContext
            DataHubSyncCoordinator.inspectConflicts(app) { result ->
                val host = activity ?: return@inspectConflicts
                if (host.isFinishing || host.isDestroyed) return@inspectConflicts
                result.onSuccess { rows ->
                    val labels = rows.map { row ->
                        val status = when (row.kind) {
                            "CLEAN" -> "Allineato"
                            "LOCAL_ONLY" -> "Modifiche Android / inizializzazione"
                            "REMOTE_ONLY" -> "Modifiche server"
                            "BOTH_CHANGED" -> "Modifiche concorrenti"
                            "NO_BASELINE" -> "Baseline non verificata"
                            "SERVER_MISSING" -> "Modulo remoto assente"
                            "SERVER_REGRESSED" -> "Revisione server regressiva"
                            "SAME_REVISION_DIFFERENT_CHECKSUM" -> "Checksum divergente"
                            "UNCERTAIN_PUSH" -> "Invio incerto"
                            "INCOMPLETE_PULL" -> "Ricezione incompleta"
                            else -> row.kind
                        }
                        "${row.name} · $status\nRev. locale ${row.knownRevision ?: "—"} / server ${row.remoteRevision}"
                    }
                    androidx.appcompat.app.AlertDialog.Builder(host)
                        .setTitle("Centro conflitti · ${rows.size} moduli")
                        .setItems(labels.toTypedArray()) { _, index ->
                            showConflictComparison(app, rows[index].name)
                        }
                        .setNegativeButton("Chiudi", null).show()
                }.onFailure {
                    Toast.makeText(host, "Confronto non disponibile: verifica server, coda e configurazione.", Toast.LENGTH_LONG).show()
                }
            }
        }
        secondaryButton("Ricevi Messaggi da Data Hub (anteprima)") {
            val app = requireContext().applicationContext
            DataHubSyncCoordinator.previewPull(app) { result ->
                val host = activity ?: return@previewPull
                result.onSuccess { preview ->
                    androidx.appcompat.app.AlertDialog.Builder(host)
                        .setTitle(if (preview.recovering) "Recupera ricezione Messaggi" else "Ricevi Messaggi")
                        .setMessage("Revisione server: ${preview.revision}\nModelli locali: ${preview.localCount}\n" +
                            "Modelli server: ${preview.remoteCount}\n\nLa ricezione sostituisce solo i modelli Messaggi. " +
                            "Le modifiche locali non confermate bloccano l'operazione." +
                            if (preview.otherChanged.isEmpty()) "" else
                                "\n\nAltri moduli con revisioni divergenti (non importati): " + preview.otherChanged.joinToString(", "))
                        .setNegativeButton("Annulla", null)
                        .setPositiveButton("Ricevi e verifica") { _, _ ->
                            DataHubSyncCoordinator.applyPull(app, preview) { outcome ->
                                context?.let {
                                    Toast.makeText(it, outcome.getOrNull() ?: "Ricezione non completata. Verifica di nuovo i dati.", Toast.LENGTH_LONG).show()
                                }
                            }
                        }.show()
                }.onFailure {
                    Toast.makeText(host, "Ricezione non disponibile: verifica baseline, coda e connessione.", Toast.LENGTH_LONG).show()
                }
            }
        }
        secondaryButton("Sincronizzazione automatica") {
            val app = requireContext().applicationContext
            val active = DataHubAutoSync.enabled(app)
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(if (active) "Automatica: attiva" else "Automatica: spenta")
                .setMessage("GE360 invia le modifiche al tuo server quando apri o lasci l'app e circa ogni 15 minuti. Se la linea cade riprova da solo. Foto e documenti partono solo " +
                    "con una rete senza limiti di dati, di solito il Wi-Fi. Gli impegni privati restano sul telefono.\n\n" +
                    DataHubSyncCoordinator.lastStatus(app).ifBlank { "Nessuna sincronizzazione registrata." } + "\n" +
                    DataHubFileSync.lastStatus(app))
                .setNegativeButton("Chiudi", null)
                .setPositiveButton(if (active) "Spegni" else "Attiva") { _, _ -> DataHubAutoSync.setEnabled(app, !active) }
                .show()
        }
        secondaryButton("Carica foto e documenti ora") {
            val app = requireContext().applicationContext
            Toast.makeText(app, "Caricamento avviato…", Toast.LENGTH_SHORT).show()
            DataHubFileSync.runAsync(app, 100) { result ->
                context?.let { Toast.makeText(it, result.message, Toast.LENGTH_LONG).show() }
            }
        }
        secondaryButton("Sincronizza Data Hub ora") {
            DataHubSyncCoordinator.syncAsync(requireContext().applicationContext, force = true) { result ->
                // Callback is delivered on the main thread. The fragment may
                // have been detached while the server was processing the request.
                context?.let { Toast.makeText(it, result.message, Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun showConflictComparison(app: android.content.Context, name: String) {
        DataHubSyncCoordinator.compareConflict(app, name) { result ->
            val host = activity ?: return@compareConflict
            if (host.isFinishing || host.isDestroyed) return@compareConflict
            result.onSuccess { preview ->
                val description = buildString {
                    append("Revisione Android: ${preview.row.knownRevision ?: "—"}\n")
                    append("Revisione server: ${preview.row.remoteRevision}\n")
                    append("Checksum contenuto: " + if (preview.checksumVerified) "verificato" else "non verificabile con il formato corrente")
                    append("\nCampi differenti: ${preview.totalDifferences}\n\n")
                    append(if (preview.differences.isEmpty()) "Nessuna differenza rilevata nei campi" else preview.differences.joinToString("\n"))
                    if (preview.totalDifferences > preview.differences.size) append("\n… altre differenze")
                    append("\n\n")
                    append(when {
                        preview.converged -> "Android e server hanno lo stesso contenuto verificato. Puoi riallineare la revisione senza sostituire dati."
                        preview.canReconcile -> "Il contenuto server corrisponde alla versione tentata. Puoi riconciliare la revisione senza modificare i dati Android. Eventuali modifiche successive restano in coda."
                        else -> "Confronto in sola lettura. Nessuna versione viene sovrascritta."
                    })
                }
                val dialog = androidx.appcompat.app.AlertDialog.Builder(host)
                    .setTitle("Confronto · ${preview.row.name}").setMessage(description)
                    .setNegativeButton("Chiudi", null)
                if (preview.canReconcile) dialog.setPositiveButton("Riconcilia revisione") { _, _ ->
                    DataHubSyncCoordinator.reconcileConflict(app, preview) { outcome ->
                        context?.let {
                            Toast.makeText(it, outcome.getOrNull() ?: "Riconciliazione non completata: ripeti il confronto.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                dialog.show()
            }.onFailure {
                Toast.makeText(host, "Snapshot non disponibile, incompatibile o non verificabile. Nessun dato sostituito.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private data class Tool(val title: String, val subtitle: String, val target: Class<out Activity>)

    private fun toolGrid(vararg tools: Tool) {
        val context = requireContext()
        content.addView(context.geResponsiveTiles(tools.map { tool ->
            context.geActionTile(tool.title, tool.subtitle) { open(tool.target) }
        }))
    }

    private fun title(main: String, subtitle: String) {
        content.addView(requireContext().geCompactHeader(main, subtitle))
    }

    private fun primaryButton(label: String, action: () -> Unit) {
        content.addView(MaterialButton(requireContext()).apply {
            text = label
            applyGe360Primary()
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { bottomMargin = dp(17) })
    }

    private fun secondaryButton(label: String, action: () -> Unit) {
        content.addView(MaterialButton(requireContext()).apply {
            text = label
            applyGe360Secondary()
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply { topMargin = dp(5) })
    }

    private fun metricRow(vararg cells: Triple<String, String, Int>) {
        val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        cells.forEachIndexed { index, cell ->
            row.addView(metricCard(cell.first, cell.second, cell.third), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (index > 0) marginStart = dp(6)
                if (index < cells.lastIndex) marginEnd = dp(6)
            })
        }
        content.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(19) })
    }

    private fun metricCard(label: String, value: String, background: Int): View = MaterialCardView(requireContext()).apply {
        applyGe360Card(fill = background, stroke = background, radiusDp = 16)
        strokeWidth = 0
        addView(LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(80)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            addView(TextView(requireContext()).apply {
                text = value
                textSize = 23f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Ge360Brand.ForestDark)
                gravity = Gravity.CENTER
            })
            addView(TextView(requireContext()).apply {
                text = label
                textSize = GeType.BODY_SM
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Ge360Brand.TextSecondary)
                gravity = Gravity.CENTER
            })
        })
    }

    private fun sectionTitle(text: String) {
        content.addView(TextView(requireContext()).apply {
            this.text = text.uppercase()
            textSize = 12f
            letterSpacing = 0.07f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Ge360Brand.Accent)
            setPadding(dp(2), dp(12), 0, dp(10))
        })
    }

    private fun listCard(title: String, subtitle: String, badge: String,
                         badgeFill: Int = Ge360Brand.PrimarySoft, badgeInk: Int = Ge360Brand.Accent,
                         action: () -> Unit) {
        content.addView(MaterialCardView(requireContext()).apply {
            applyGe360Card(fill = Ge360Brand.Surface, stroke = Ge360Brand.Border, radiusDp = 17)
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(9) }
            addView(LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(15), dp(14), dp(13), dp(14))
                addView(LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(requireContext()).apply {
                        text = title
                        textSize = 15f
                        setTypeface(typeface, Typeface.BOLD)
                        setTextColor(Ge360Brand.ForestDark)
                        maxLines = 1
                    })
                    if (subtitle.isNotBlank()) addView(TextView(requireContext()).apply {
                        text = subtitle
                        textSize = 12f
                        setTextColor(Ge360Brand.TextSecondary)
                        setPadding(0, dp(3), 0, 0)
                        maxLines = 2
                    })
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(requireContext().ge360Badge(badge, badgeFill, badgeInk))
            })
        })
    }

    private fun infoStrip(title: String, subtitle: String, action: () -> Unit) {
        content.addView(MaterialCardView(requireContext()).apply {
            applyGe360Card(fill = Ge360Brand.PrimarySoft, stroke = Ge360Brand.PrimarySoft, radiusDp = 16)
            strokeWidth = 0
            isClickable = true
            setOnClickListener { action() }
            addView(LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                addView(TextView(requireContext()).apply {
                    text = title
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Ge360Brand.PrimaryDark)
                })
                addView(TextView(requireContext()).apply {
                    text = subtitle
                    textSize = 12f
                    setTextColor(Ge360Brand.TextSecondary)
                    setPadding(0, dp(3), 0, 0)
                })
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
    }

    private fun emptyState(title: String, subtitle: String) {
        content.addView(MaterialCardView(requireContext()).apply {
            applyGe360Card(fill = Ge360Brand.SurfaceWarm, stroke = Ge360Brand.Border, radiusDp = 16)
            addView(LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(13), dp(14), dp(13))
                addView(TextView(requireContext()).apply {
                    text = title
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Ge360Brand.ForestDark)
                })
                addView(TextView(requireContext()).apply {
                    text = subtitle
                    textSize = 12f
                    setTextColor(Ge360Brand.TextSecondary)
                    setPadding(0, dp(4), 0, 0)
                })
            })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })
    }

    private fun open(target: Class<out Activity>) {
        startActivity(Intent(requireContext(), target))
    }

    private fun openJobsite(job: JobsiteRecord) {
        val intent = Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).apply {
            setPackage(requireContext().packageName)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, job.id)
            putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, job.code)
        }
        if (intent.resolveActivity(requireContext().packageManager) != null) startActivity(intent)
        else open(JobsitesActivity::class.java)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val SECTION_JOBSITES = "cantieri"
        private val JOB_FILTERS = listOf("In corso", "Programmati", "Con avvisi", "Tutti")
        private val OPERATIVE_STATUSES = setOf(JobsiteStore.STATUS_ACTIVE, JobsiteStore.STATUS_SCHEDULED,
            JobsiteStore.STATUS_INSPECTION, JobsiteStore.STATUS_ESTIMATE)
        const val SECTION_ESTIMATES = "preventivi"
        const val SECTION_FLOORPLANS = "rilievi"
        const val SECTION_MORE = "altro"
        private const val ARG_SECTION = "section"
        private const val MAX_DEALS = 8
        private const val MAX_UNFINISHED = 5
        private val BLUE_SOFT = 0xFFEEF5FF.toInt()

        fun newInstance(section: String) = MainSectionFragment().apply {
            arguments = Bundle().apply { putString(ARG_SECTION, section) }
        }
    }
}
