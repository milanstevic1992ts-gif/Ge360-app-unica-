package it.edilmilan.ge360

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import it.edilmilan.ge360.SiteDayPlanner.State
import it.edilmilan.ge360.agenda.OperationsPlanningActivity
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.buildScreenHeader
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geEmptyState
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geProgressLine
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 3 — «Carico di domani»: per ogni cantiere che domani ha una fase in
 * programma, cosa mettere sul furgone fase per fase, cosa manca e cosa comprare
 * la mattina. Si apre dalla notifica delle 18, da "Oggi" e da Attrezzi → Domani.
 *
 * Ogni tocco su una riga cambia lo stato sugli attrezzi del cantiere (gli stessi
 * della modalita' furgone). «Condividi lista» manda il testo su WhatsApp a un
 * collaboratore. Disegno: Figma, "Passo 3 · Giorno di cantiere", P3·1a–1c.
 */
class SiteLoadActivity : BaseGeActivity() {
    companion object {
        /** Data ISO del carico; senza, domani. */
        const val EXTRA_DATE = "it.edilmilan.ge360.extra.SITE_LOAD_DATE"
        private const val FILTER_ALL = "Tutti"
        private const val FILTER_TODO = "Da caricare"
        private const val FILTER_MISSING = "Mancano"
        private const val FILTER_BUY = "Da comprare"
    }

    private val dayLabel = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private lateinit var day: LocalDate
    private var read: SiteDayStore.Read? = null
    private var filter = FILTER_ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        day = savedInstanceState?.getString("day")?.let { LiveRules.date(it) }
            ?: intent.getStringExtra(EXTRA_DATE)?.let { LiveRules.date(it) }
            ?: SiteDayStore.today().plusDays(1)
        filter = savedInstanceState?.getString("filter") ?: FILTER_ALL
        val root = geScreen()
        root.addView(buildScreenHeader(this, "Carico di domani", onBack = { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("day", day.toString())
        outState.putString("filter", filter)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        if (read == null) {
            body.removeAllViews()
            body.addView(geSignatureText("Preparo il carico…", GeType.BODY_SM))
        }
        val wanted = day
        geLoad({ SiteDayStore.read(this, wanted) }) { result ->
            if (!geIsAlive() || wanted != day) return@geLoad
            result.onSuccess { r -> read = r; render(r) }.onFailure {
                body.removeAllViews()
                body.addView(geEmptyState("Carico non disponibile", it.message ?: "Archivi non leggibili", "Riprova") { load() })
            }
        }
    }

    private fun relative(d: LocalDate): String = when (d) {
        SiteDayStore.today() -> "Oggi"
        SiteDayStore.today().plusDays(1) -> "Domani"
        else -> d.format(dayLabel).replaceFirstChar { it.uppercase() }
    }

    private fun render(r: SiteDayStore.Read) {
        body.removeAllViews()
        val data = r.load
        // Oggi / Domani: la mattina serve rivedere il carico di oggi.
        val today = SiteDayStore.today()
        body.addView(geFilterRow(listOf("Oggi", "Domani"), relative(day)) { label ->
            val next = if (label == "Oggi") today else today.plusDays(1)
            if (next != day) { day = next; read = null; load() }
        })
        val count = data.sites.size
        body.addView(geSignatureText(day.format(dayLabel).replaceFirstChar { it.uppercase() } +
            if (count == 0) "" else if (count == 1) " · 1 cantiere" else " · $count cantieri", GeType.BODY_SM).apply {
            setPadding(0, dp(GeSpace.SM), 0, 0)
        })

        if (data.empty) {
            body.addView(geEmptyState(relative(day) + " nessuna fase in programma",
                "Le fasi con una data (Piano lavorazioni o Calendario) compaiono qui la sera prima, con attrezzi e materiali."))
            addUndated(data)
            return
        }

        // Avanzamento del furgone.
        body.addView(geSectionCard { box ->
            box.addView(geSignatureText("${data.loaded} su ${data.total} caricati", GeType.H2, true))
            box.addView(geProgressLine(data.loaded, data.total, Ge360Brand.Success))
            box.addView(geSignatureText(listOfNotNull(
                data.missing.takeIf { it > 0 }?.let { if (it == 1) "Manca 1 cosa" else "Mancano $it cose" },
                data.toBuy.size.takeIf { it > 0 }?.let { if (it == 1) "1 da comprare" else "$it da comprare" }
            ).joinToString(" · ").ifBlank { "Niente da comprare, niente che manca" }, GeType.BODY_SM))
            box.addView(geFilterRow(listOf(FILTER_ALL, FILTER_TODO, FILTER_MISSING, FILTER_BUY), filter) {
                filter = it; render(r)
            })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })

        fun visible(l: SiteDayPlanner.Line) = when (filter) {
            FILTER_TODO -> l.state == State.TO_LOAD || l.state == State.MISSING || l.state == State.TO_BUY
            FILTER_MISSING -> l.state == State.MISSING
            FILTER_BUY -> l.state == State.TO_BUY
            else -> true
        }

        data.sites.forEach { s ->
            val record = r.records[s.site.id] ?: return@forEach
            val done = s.lines.count { it.state == State.LOADED }
            val total = s.lines.count { it.state != State.ON_SITE }
            body.addView(geSectionLabel(s.site.title))
            body.addView(geSignatureText(listOf(s.site.client, "$done di $total caricati").filter { it.isNotBlank() }
                .joinToString(" · "), GeType.BODY_SM))
            s.phases.forEach { p ->
                body.addView(geSignatureText(p.day.phase + " · " + p.day.dayLabel, GeType.H3, true).apply {
                    setPadding(0, dp(GeSpace.MD), 0, 0)
                })
                if (p.noPack) {
                    body.addView(geStatusRow("Nessun pacchetto per questa fase", "Aggiungi a mano quello che ti serve",
                        "+", GeTone.ACCENT) { SiteDayUi.addSheet(this, listOf(record), p.day.phase, State.TO_LOAD) { load() } })
                }
                p.lines.filter(::visible).forEach { line ->
                    body.addView(SiteDayUi.row(this, line) { SiteDayUi.lineSheet(this, record, line) { load() } })
                }
            }
            val other = s.other.filter(::visible)
            if (other.isNotEmpty()) {
                body.addView(geSignatureText("Altro per il cantiere", GeType.H3, true).apply { setPadding(0, dp(GeSpace.MD), 0, 0) })
                other.forEach { line -> body.addView(SiteDayUi.row(this, line) { SiteDayUi.lineSheet(this, record, line) { load() } }) }
            }
        }

        // Da comprare: una lista sola, per tutti i cantieri.
        if (data.toBuy.isNotEmpty()) {
            body.addView(geSectionLabel(if (day == today) "Da comprare stamattina" else "Da comprare domattina"))
            data.toBuy.forEach { line ->
                val record = r.records[line.siteId] ?: return@forEach
                body.addView(geStatusRow(line.name, line.siteTitle, line.quantityLabel, GeTone.ACCENT) {
                    SiteDayUi.lineSheet(this, record, line) { load() }
                })
            }
        }

        val records = data.sites.mapNotNull { r.records[it.site.id] }
        body.addView(geSecondaryButton("+ Aggiungi voce") {
            SiteDayUi.addSheet(this, records, "", State.TO_LOAD) { load() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.LG) })
        body.addView(gePrimaryButton("Condividi lista") { share(data) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        body.addView(geSignatureText("Tocca una riga per cambiare stato o toglierla. Gli stati sono gli stessi della modalità furgone.",
            GeType.BODY_SM).apply { setPadding(0, dp(GeSpace.SM), 0, 0) })
        addUndated(data)
    }

    /** Cantieri aperti senza nessuna data: lo diciamo invece di indovinare. */
    private fun addUndated(data: SiteDayPlanner.Load) {
        if (data.undated.isEmpty()) return
        body.addView(geSectionLabel("Senza date"))
        body.addView(geStatusRow(
            if (data.undated.size == 1) "1 cantiere senza fasi datate" else "${data.undated.size} cantieri senza fasi datate",
            data.undated.take(3).joinToString(", ") { it.title } + " · dai una data alle fasi per vederle qui",
            "Apri", GeTone.NEUTRAL) { startActivity(Intent(this, OperationsPlanningActivity::class.java)) })
    }

    private fun share(load: SiteDayPlanner.Load) {
        val text = SiteDayPlanner.shareText(load, day.format(dayLabel))
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }, "Condividi il carico"))
    }
}
