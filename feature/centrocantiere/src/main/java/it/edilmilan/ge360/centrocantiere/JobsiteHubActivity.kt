package it.edilmilan.ge360.centrocantiere

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.attrezzi.MaterialEvidenceActivityV13
import it.edilmilan.ge360.attrezzi.MaterialsActivity
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.ClientFlow
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JarvisContextLink
import it.edilmilan.ge360.core.common.JobsiteContextPolicy
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTabRow
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geCompactRow
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePageTitle
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import it.edilmilan.ge360.core.common.ui.geTabRow
import it.edilmilan.ge360.giornata.CompensationActivity
import it.edilmilan.ge360.giornata.JobsiteLaborActivity
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.scanner.ScannerActivity

/**
 * Scheda del cantiere: quattro pagine, una domanda ciascuna.
 * Oggi = cosa faccio adesso · Fasi = a che punto siamo · Soldi = quanto manca ·
 * Archivio = dove trovo una cosa. Il contenuto lo disegna l'app
 * ([JobsiteFlow.page]); qui stanno testata, schede e il menu «Altro».
 */
class JobsiteHubActivity : BaseGeActivity() {
    private lateinit var jobsite: JobsiteRecord
    private lateinit var header: LinearLayout
    private lateinit var tabs: GeTabRow
    private lateinit var scroll: ScrollView
    private val pages = linkedMapOf<String, LinearLayout>()
    private var page = JobsiteFlow.TODAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = (savedInstanceState?.getString("page") ?: intent.getStringExtra(JobsiteFlow.EXTRA_PAGE))
            ?.takeIf { it in JobsiteFlow.PAGES } ?: JobsiteFlow.TODAY
        jobsite = resolveJobsite() ?: run {
            Toast.makeText(this, "Cantiere non trovato", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        setContentView(buildScreen())
    }

    override fun onResume() {
        super.onResume()
        if (!::scroll.isInitialized) return
        // Tornando da un'altra schermata nome, indirizzo o stato possono essere cambiati.
        resolveJobsite()?.let { jobsite = it }
        fillHeader()
        mountPage()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page)
        super.onSaveInstanceState(outState)
    }

    private fun buildScreen(): View {
        val root = geScreen().apply { setBackgroundColor(Ge360Brand.Background) }
        header = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tabs = geTabRow(JobsiteFlow.PAGES, page) { showPage(it) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(GeSpace.XXL))
        }
        JobsiteFlow.PAGES.forEach { name ->
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = if (name == page) View.VISIBLE else View.GONE
            }
            pages[name] = column
            body.addView(column)
        }
        scroll = ScrollView(this).apply { clipToPadding = false; addView(body) }
        root.addView(header)
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    fun showPage(value: String) {
        if (value !in JobsiteFlow.PAGES) return
        page = value
        tabs.select(value)
        pages.forEach { (name, column) -> column.visibility = if (name == value) View.VISIBLE else View.GONE }
        scroll.scrollTo(0, 0)
        mountPage()
    }

    private fun mountPage() {
        JobsiteFlow.page?.invoke(this, pages.getValue(page), jobsite.ge360Id, page)
    }

    private fun fillHeader() {
        header.removeAllViews()
        val archived = jobsite.status == JobsiteStore.STATUS_ARCHIVED
        header.addView(gePageTitle(if (archived) "CANTIERE CHIUSO" else jobsite.status.uppercase(), jobsite.displayTitle()) { finish() })
        val place = listOf(jobsite.clientName, jobsite.address).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (place.isNotBlank()) header.addView(geSignatureText(place, GeType.BODY))
        header.addView(geCompactRow(
            geSecondaryButton("Chiama") { call() },
            geSecondaryButton("Naviga") { navigate() },
            geSecondaryButton("Altro") { moreSheet() }))
        if (jobsite.clientGe360Id.isNotBlank()) header.addView(geSecondaryButton("Scheda cliente") {
            if (!ClientFlow.openCard(this, jobsite.clientGe360Id, jobsite.ge360Id)) toast("Scheda cliente non disponibile")
        }, geButtonParams())
    }

    private fun call() {
        val app = applicationContext
        val client = jobsite.clientGe360Id
        geLoad({ ClientStore(app).use { it.getByGe360Id(client)?.phone.orEmpty() }.trim() }) { result ->
            val phone = result.getOrDefault("")
            if (phone.isBlank()) toast("Aggiungi il telefono nella scheda del cliente")
            else runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone)))) }
                .onFailure { toast("Nessuna app per telefonare") }
        }
    }

    private fun navigate() {
        val address = jobsite.address.trim()
        if (address.isBlank()) return toast("Aggiungi l'indirizzo del cantiere")
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address)))) }
            .onFailure { toast("Nessuna app di navigazione") }
    }

    /** Le cose che servono di rado: un tocco in piu', ma non affollano la pagina. */
    private fun moreSheet() {
        geBottomSheet("Altro", jobsite.displayTitle()) { body, sheet ->
            fun row(title: String, detail: String, tone: GeTone = GeTone.NEUTRAL, action: () -> Unit) =
                body.addView(geStatusRow(title, detail, "›", tone) { sheet.dismiss(); action() })
            row("Agenda del cantiere", "Appuntamenti e promemoria") { openAgenda() }
            row("Chiedi a Jarvis", "Domande su questo cantiere") { JarvisContextLink.open(this, JarvisContextLink.Kind.JOBSITE, jobsite.ge360Id) }
            row("Controllo completo", "Cosa manca in ogni archivio") { controlSheet() }
            if (jobsite.status == JobsiteStore.STATUS_ARCHIVED)
                row("Riapri cantiere", "Torna tra i lavori in corso", GeTone.SUCCESS) { JobsiteFlow.reopen?.invoke(this, jobsite.ge360Id) }
            else row("Fine cantiere", "Controlla tutto e archivia. Non si cancella niente", GeTone.ACCENT) { JobsiteFlow.closing?.invoke(this, jobsite.ge360Id) }
        }.show()
    }

    private fun controlSheet() {
        val app = applicationContext
        val selected = jobsite.copy()
        geBottomSheet("Controllo completo", jobsite.displayTitle()) { body, sheet ->
            body.addView(geSignatureText("Un attimo…", GeType.BODY))
            geLoad({ JobsiteControlV12.read(app, selected) }) { result ->
                body.removeAllViews()
                result.onSuccess { pulse ->
                    SmartJobsiteOverview.visibleSignals(pulse.signals, expanded = true).forEach { signal ->
                        val tone = when (signal.level) {
                            JobsiteControlV12.Level.CRITICO -> GeTone.DANGER
                            JobsiteControlV12.Level.ATTENZIONE -> GeTone.ACCENT
                            JobsiteControlV12.Level.OK -> GeTone.SUCCESS
                            JobsiteControlV12.Level.INFO -> GeTone.NEUTRAL
                        }
                        val target = target(signal.action)
                        body.addView(geStatusRow("${signal.title}: ${signal.value}", signal.detail, if (target == null) "" else "›", tone,
                            target?.let { { sheet.dismiss(); openContext(it) } }))
                    }
                }.onFailure { body.addView(geSignatureText("Controllo non riuscito. Nessun dato modificato.", GeType.BODY)) }
            }
        }.show()
    }

    private fun target(action: JobsiteControlV12.Action): Class<*>? = when (action) {
        JobsiteControlV12.Action.WORK -> JobsiteCenterActivity::class.java
        JobsiteControlV12.Action.MATERIALS -> MaterialsActivity::class.java
        JobsiteControlV12.Action.EVIDENCE -> MaterialEvidenceActivityV13::class.java
        JobsiteControlV12.Action.DOCUMENTS -> ScannerActivity::class.java
        JobsiteControlV12.Action.LABOR -> JobsiteLaborActivity::class.java
        JobsiteControlV12.Action.COMPENSATIONS -> CompensationActivity::class.java
        JobsiteControlV12.Action.COSTS -> JobsiteCostAnalyticsActivity::class.java
        JobsiteControlV12.Action.ESTIMATES -> EstimatesActivity::class.java
        JobsiteControlV12.Action.NONE -> null
    }

    private fun openAgenda() {
        val target = Intent().setClassName(packageName, "it.edilmilan.ge360.agenda.AgendaActivity")
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsite.ge360Id)
            .putExtra(Ge360Contracts.EXTRA_CLIENT_ID, jobsite.clientGe360Id)
            .putExtra(Ge360Contracts.EXTRA_AGENDA_CONTEXT_LABEL, jobsite.displayTitle())
        runCatching { startActivity(target) }.onFailure { toast("Agenda non disponibile") }
    }

    private fun openContext(target: Class<*>) {
        startActivity(Intent(this, target)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, jobsite.ge360Id)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, jobsite.id)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_CODE, jobsite.code))
    }

    private fun resolveJobsite(): JobsiteRecord? {
        val uuid = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        val localId = intent.getLongExtra(Ge360Contracts.EXTRA_JOBSITE_LOCAL_ID, 0L)
        // A supplied canonical UUID takes precedence; never open a different row via local ID.
        return JobsiteStore(this).use { JobsiteContextPolicy.resolve(uuid, localId, it::getByGe360Id, it::get) }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
