package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import it.edilmilan.ge360.PhaseSupplies.Moment
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geButtonParams
import it.edilmilan.ge360.core.common.ui.geEmptyState
import it.edilmilan.ge360.core.common.ui.geGroupTitle
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePageTitle
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * «Materiali e attrezzi per fase»: la fase in corso e la prossima aperte, con
 * cosa comprare, controllare, portare e riportare via. Le altre restano una riga,
 * per non avere tutto insieme.
 */
class PhaseSuppliesActivity : BaseGeActivity() {
    companion object {
        private const val EXTRA_JOBSITE = "it.edilmilan.ge360.extra.PHASE_SUPPLIES_JOBSITE"
        fun launch(context: Context, jobsiteId: String): Intent =
            Intent(context, PhaseSuppliesActivity::class.java).putExtra(EXTRA_JOBSITE, jobsiteId)
    }

    private val dayLabel = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private val opened = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        val id = intent.getStringExtra(EXTRA_JOBSITE).orEmpty()
        // Aprire la schermata prepara anche gli acquisti delle fasi vicine: vale come il controllo delle 18.
        geLoad({ PhaseSuppliesStore.prepare(this, id); PhaseSuppliesStore.read(this, id) }) { result ->
            if (!geIsAlive()) return@geLoad
            body.removeAllViews()
            result.onSuccess(::render).onFailure {
                body.addView(gePageTitle("CANTIERE", "Materiali e attrezzi") { finish() })
                body.addView(geEmptyState("Preparazione non disponibile", it.message ?: "Archivi non leggibili", "Riprova") { load() })
            }
        }
    }

    private fun render(read: PhaseSuppliesStore.Read) {
        body.addView(gePageTitle(read.job.displayTitle().uppercase(Locale.ITALIAN), "Materiali e attrezzi") { finish() })
        others(read)
        if (read.steps.isEmpty()) {
            body.addView(geEmptyState("Nessuna fase", "Le fasi arrivano dal preventivo accettato o dalla checklist del cantiere."))
            return
        }
        hint("Gli acquisti entrano in lista ${PhaseSupplies.LEAD_DAYS} giorni lavorativi prima di ogni fase. Se sposti la fase, si spostano anche loro.")
        read.steps.forEachIndexed { index, step ->
            val dates = when {
                step.start == null -> "senza data"
                step.end == null || step.end == step.start -> step.start.format(dayLabel)
                else -> step.start.format(dayLabel) + " – " + step.end.format(dayLabel)
            }
            val open = step.moment == Moment.NOW || step.moment == Moment.NEXT || step.phase in opened
            val title = "${index + 1} · ${step.phase}"
            if (!open) {
                body.addView(geStatusRow(title, dates + summary(step), step.moment.label,
                    if (step.moment == Moment.DONE) GeTone.SUCCESS else GeTone.NEUTRAL) { opened += step.phase; load() })
            } else {
                body.addView(geGroupTitle(title, step.moment.label + "  ·  " + dates))
                details(read, step)
            }
        }
    }

    /** Quello segnato con «Manca qualcosa?» o a mano, fuori dal calcolo delle fasi. */
    private fun others(read: PhaseSuppliesStore.Read) {
        val counted = read.steps.flatMap { step -> step.buy.mapNotNull { PhaseSuppliesStore.requestFor(read, step.phase, it)?.ge360Id } }.toSet()
        val open = read.requests.filter { it.ge360Id !in counted && it.status in setOf("Richiesto", "Approvato") }
        if (open.isEmpty()) return
        body.addView(geSectionLabel("Segnati a mano, da comprare"))
        open.forEach { request ->
            body.addView(geStatusRow(request.name, SiteDayPlanner.number(request.quantity) + " " + request.unit + " · tocca quando l'hai comprato",
                "Da comprare", GeTone.ACCENT) { SiteDayUi.write(this, { PhaseSuppliesStore.setBought(this, request, true) }) { load() } })
        }
    }

    private fun summary(step: PhaseSupplies.Step): String = if (step.moment == Moment.DONE) "" else listOfNotNull(
        step.buy.count { !it.client }.takeIf { it > 0 }?.let { "$it da comprare" },
        step.bring.size.takeIf { it > 0 }?.let { "$it attrezzi" }).joinToString("") { " · $it" }

    private fun details(read: PhaseSuppliesStore.Read, step: PhaseSupplies.Step) {
        if (step.buy.isEmpty() && step.check.isEmpty() && step.bring.isEmpty() && step.stay.isEmpty())
            hint("Niente da preparare per questa fase.")
        if (step.buy.isNotEmpty()) body.addView(geSectionLabel("Da comprare"))
        step.buy.forEach { need ->
            val request = if (need.client) null else PhaseSuppliesStore.requestFor(read, step.phase, need)
            val bought = request != null && request.status in setOf("Comprato", "Consegnato", "Disponibile")
            val label = when {
                need.client -> "Del cliente"
                bought -> "Comprato"
                request != null -> "In lista"
                else -> "Più avanti"
            }
            val tone = if (bought) GeTone.SUCCESS else if (need.client) GeTone.INFO else if (request != null) GeTone.ACCENT else GeTone.NEUTRAL
            val detail = PhaseSupplies.quantity(need) + " · " + (if (need.client) "controlla che siano arrivate" else need.from)
            body.addView(geStatusRow(need.name, detail, label, tone, if (request == null) null else ({
                SiteDayUi.write(this, { PhaseSuppliesStore.setBought(this, request, !bought) }) { load() }
            })))
        }
        if (step.buy.any { !it.client && PhaseSuppliesStore.requestFor(read, step.phase, it) == null })
            body.addView(geSecondaryButton("Metti in lista adesso") {
                SiteDayUi.write(this, { PhaseSuppliesStore.prepareStep(this, read, step, LocalDate.now(SiteDayStore.ZONE), force = true) }) { load() }
            }, geButtonParams(GeSpace.SM))
        if (step.check.isNotEmpty()) {
            body.addView(geSectionLabel("Controlla di averli"))
            step.check.forEach { name ->
                val listed = read.requests.any { PhaseSupplies.key(it.name) == PhaseSupplies.key(name) && it.status in setOf("Richiesto", "Approvato") }
                body.addView(geStatusRow(name, if (listed) "Già in lista acquisti" else "Tocca se manca", if (listed) "In lista" else "",
                    if (listed) GeTone.ACCENT else GeTone.NEUTRAL, if (listed) null else ({
                        SiteDayUi.addSheet(this, listOf(read.job), step.phase, SiteDayPlanner.State.TO_BUY, name) { load() }
                    })))
            }
        }
        fun tools(label: String, names: List<String>) {
            if (names.isEmpty()) return
            body.addView(geSectionLabel(label))
            body.addView(geSignatureText(names.joinToString(" · "), GeType.BODY))
        }
        tools("Attrezzi da portare", step.bring)
        tools("Già portati, servono ancora", step.stay)
        tools("Finita la fase, riporta via", step.takeBack)
    }

    private fun hint(text: String) = body.addView(geSignatureText(text, GeType.BODY_SM).apply { setTextColor(Ge360Brand.TextSecondary) })
}
