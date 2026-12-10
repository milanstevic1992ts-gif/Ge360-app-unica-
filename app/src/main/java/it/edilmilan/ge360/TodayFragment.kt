package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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

    private lateinit var dayTitle: TextView
    private lateinit var dayBody: LinearLayout
    private lateinit var dayWarning: TextView
    private lateinit var workBody: LinearLayout
    private lateinit var workTitle: TextView
    private lateinit var workDetail: TextView
    private val loader = GeReadLoader<HomeSnapshot>()

    private data class HomeSnapshot(
        val plan: AgendaDaySnapshot,
        val warnings: List<String>,
        val jobs: List<JobsiteRecord>?,
        val timers: List<WorkSession>?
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

        body.addView(buildHeader(context))
        body.addView(context.geSecondaryButton("Cerca in GE360") { (activity as? MainActivity)?.showUniversalSearch() })
        body.addView(buildDayCard(context))
        body.addView(buildWorkCard(context))
        body.addView(context.ge360Eyebrow("Azioni rapide").apply {
            setPadding(
                context.dp(GeSpace.XS),
                context.dp(GeSpace.XL),
                context.dp(GeSpace.XS),
                context.dp(GeSpace.SM)
            )
        })
        body.addView(buildActions(context))
        body.addView(buildJarvisCard(context))
        body.addView(context.ge360Eyebrow("Organizzazione").apply {
            setPadding(
                context.dp(GeSpace.XS),
                context.dp(GeSpace.XL),
                context.dp(GeSpace.XS),
                context.dp(GeSpace.SM)
            )
        })
        body.addView(buildShortcuts(context))

        return ScrollView(context).apply {
            setBackgroundColor(Ge360Brand.Background)
            isFillViewport = true
            clipToPadding = false
            addView(body)
        }
    }

    override fun onResume() {
        super.onResume()
        loadDay()
    }

    override fun onStop() {
        loader.cancel()
        super.onStop()
    }

    override fun onDestroyView() {
        loader.cancel()
        super.onDestroyView()
    }

    // -----------------------------------------------------------------------
    // Testata
    // -----------------------------------------------------------------------

    private fun buildHeader(context: Context): View {
        val today = LocalDate.now()
        val formatted = runCatching {
            today.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN))
                .replaceFirstChar { it.uppercase() }
        }.getOrDefault(today.toString())

        return context.geCompactHeader("Oggi", formatted, "Riepilogo") {
            (activity as? MainActivity)?.openFullDashboard()
        }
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

    private fun buildDayCard(context: Context): View = card(context) {
        addView(context.ge360Eyebrow("Priorità"))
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
            startActivity(Intent(context, DailyWorkActivity::class.java))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(GeSpace.SM) })
    }

    /**
     * Independent read-only sources. The bounded loader prevents overlapping work,
     * discards stale callbacks and runs only after a short startup delay.
     * A failed source is not equivalent to an empty source.
     */
    private fun loadDay() {
        val app = activity?.applicationContext ?: return
        loader.submit(delayMs = 180, work = {
            val warnings = mutableListOf<String>()
            val entries = runCatching { AgendaStore(app).list() }
                .onFailure { warnings += "Agenda non disponibile" }.getOrDefault(emptyList())
            val external = runCatching { AgendaSourceProjection.read(app) }
                .onFailure { warnings += "Scadenze collegate non disponibili" }.getOrNull()
            warnings += external?.warnings.orEmpty()
            val plan = AgendaDayPlan.build(entries, external?.deadlines.orEmpty())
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
            HomeSnapshot(plan, warnings.distinct(), jobs, timers)
        }) { outcome ->
            if (!isAdded || view == null) return@submit
            outcome.onSuccess { snapshot ->
                renderDay(snapshot.plan, snapshot.warnings)
                renderWork(snapshot.jobs, snapshot.timers)
            }.onFailure {
                renderDayUnavailable()
                renderWork(null, null)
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
                    addView(context.geSignatureText(item.title, GeType.H3, true))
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
        addView(context.geSecondaryButton("Apri Jarvis") {
            startActivity(Intent(context, JarvisActivity::class.java))
        })
    }

    // -----------------------------------------------------------------------
    // Azioni quotidiane, creazione diretta
    // -----------------------------------------------------------------------

    private fun buildActions(context: Context): View = context.geResponsiveTiles(listOf(
        context.geActionTile("Preventivo", "Crea una bozza", R.drawable.ic_nav_estimates) {
            startActivity(SmartNavigation.intent(context, SmartNavigation.Route.NEW_ESTIMATE))
        },
        context.geActionTile("Rilievo", "Inizia a misurare", R.drawable.ic_nav_floorplans) {
            startActivity(SmartNavigation.intent(context, SmartNavigation.Route.NEW_FLOOR_PLAN))
        },
        context.geActionTile("Foto", "Galleria cantieri", R.drawable.ic_today_photo) {
            startActivity(Intent(context, GalleryActivity::class.java))
        },
        context.geActionTile("Spesa", "Segna un movimento", R.drawable.ic_today_expense) {
            startActivity(Intent(context, ExpensesActivity::class.java).putExtra(ExpensesActivity.EXTRA_NEW_EXPENSE, true))
        },
        context.geActionTile("Scansiona", "Fattura o bolla", R.drawable.ic_today_scan) {
            startActivity(Intent(context, ScannerActivity::class.java).putExtra(ScannerActivity.EXTRA_SCAN_NOW, true))
        }
    ))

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
