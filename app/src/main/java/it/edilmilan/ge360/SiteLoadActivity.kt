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
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geDarkProgressCard
import it.edilmilan.ge360.core.common.ui.geGroupTitle
import it.edilmilan.ge360.core.common.ui.gePageTitle
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geEmptyState
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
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
    }

    private val dayLabel = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private lateinit var day: LocalDate
    private var read: SiteDayStore.Read? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        day = savedInstanceState?.getString("day")?.let { LiveRules.date(it) }
            ?: intent.getStringExtra(EXTRA_DATE)?.let { LiveRules.date(it) }
            ?: SiteDayStore.today().plusDays(1)
        // Come in Figma (P3·1b): niente barra in alto, il titolo scorre con la pagina.
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("day", day.toString())
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        if (read == null) {
            body.removeAllViews()
            header()
            body.addView(geSignatureText("Preparo il carico…", GeType.BODY_SM))
        }
        val wanted = day
        geLoad({ SiteDayStore.read(this, wanted) }) { result ->
            if (!geIsAlive() || wanted != day) return@geLoad
            result.onSuccess { r -> read = r; render(r) }.onFailure {
                body.removeAllViews()
                header()
                body.addView(geEmptyState("Carico non disponibile", it.message ?: "Archivi non leggibili", "Riprova") { load() })
            }
        }
    }

    private fun relative(d: LocalDate): String = when (d) {
        SiteDayStore.today() -> "Oggi"
        SiteDayStore.today().plusDays(1) -> "Domani"
        else -> d.format(dayLabel).replaceFirstChar { it.uppercase() }
    }

    private fun header() {
        val eyebrow = day.format(dayLabel).uppercase(Locale.ITALIAN) +
            if (day == SiteDayStore.today().plusDays(1)) "   /   CARICO DELLA SERA" else ""
        body.addView(gePageTitle(eyebrow, if (day == SiteDayStore.today()) "Carico di oggi" else "Carico di domani") { finish() })
        val today = SiteDayStore.today()
        body.addView(geFilterRow(listOf("Oggi", "Domani"), relative(day)) { label ->
            val next = if (label == "Oggi") today else today.plusDays(1)
            if (next != day) { day = next; read = null; load() }
        })
    }

    private fun render(r: SiteDayStore.Read) {
        body.removeAllViews()
        val data = r.load
        header()

        if (data.empty) {
            body.addView(geEmptyState(relative(day) + " nessuna fase in programma",
                "Le fasi con una data (Piano lavorazioni o Calendario) compaiono qui la sera prima, con attrezzi e materiali."))
            addUndated(data)
            return
        }

        // Card scura con l'avanzamento del furgone (P3·1b).
        body.addView(geDarkProgressCard("${data.loaded} su ${data.total} caricati", listOfNotNull(
            data.missing.takeIf { it > 0 }?.let { if (it == 1) "Manca 1 cosa" else "Mancano $it cose" },
            data.toBuy.size.takeIf { it > 0 }?.let { if (it == 1) "1 acquisto" else "$it acquisti" }
        ).joinToString("  ·  ").ifBlank { "Niente che manca, niente da comprare" }, data.loaded, data.total))

        data.sites.forEach { s ->
            val record = r.records[s.site.id] ?: return@forEach
            body.addView(geGroupTitle(s.site.title, s.phases.joinToString("  ·  ") { it.day.phase + " " + it.day.dayLabel }))
            s.phases.forEach { p ->
                if (p.noPack) body.addView(geStatusRow("Nessun pacchetto per " + p.day.phase.lowercase(Locale.ITALIAN),
                    "Aggiungi a mano quello che ti serve", "+ Aggiungi", GeTone.INFO) {
                    SiteDayUi.addSheet(this, listOf(record), p.day.phase, State.TO_LOAD) { load() }
                })
                p.lines.forEach { line ->
                    body.addView(SiteDayUi.row(this, line) { SiteDayUi.lineSheet(this, record, line) { load() } })
                }
            }
            s.other.forEach { line ->
                body.addView(SiteDayUi.row(this, line) { SiteDayUi.lineSheet(this, record, line) { load() } })
            }
        }

        // Da comprare: una lista sola, per tutti i cantieri.
        if (data.toBuy.isNotEmpty()) {
            body.addView(geSectionLabel(if (day == SiteDayStore.today()) "Da comprare stamattina" else "Da comprare domattina"))
            data.toBuy.forEach { line ->
                val record = r.records[line.siteId] ?: return@forEach
                body.addView(geStatusRow(line.name, line.siteTitle, line.quantityLabel, GeTone.ACCENT) {
                    SiteDayUi.lineSheet(this, record, line) { load() }
                })
            }
        }

        val records = data.sites.mapNotNull { r.records[it.site.id] }
        body.addView(geSecondaryButton("+  Aggiungi voce") {
            SiteDayUi.addSheet(this, records, "", State.TO_LOAD) { load() }
        }, geButtonParams(GeSpace.XL))
        body.addView(gePrimaryButton("Condividi lista") { share(data) }, geButtonParams(GeSpace.MD))
        body.addView(geSignatureText("Tocca una riga per cambiare stato o toglierla.", GeType.BODY).apply {
            setTextColor(Ge360Brand.TextSecondary)
            gravity = android.view.Gravity.CENTER
            setPadding(0, dp(GeSpace.MD), 0, 0)
        })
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
