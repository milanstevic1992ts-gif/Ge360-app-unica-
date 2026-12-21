package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.SiteDayPlanner.State
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTone
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.buildScreenHeader
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geBottomSheet
import it.edilmilan.ge360.core.common.ui.geEmptyState
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionLabel
import it.edilmilan.ge360.core.common.ui.ge360Eyebrow
import it.edilmilan.ge360.core.common.ui.geSignatureText
import it.edilmilan.ge360.core.common.ui.geStatusRow
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Passo 3 — «Fase di oggi»: sul posto, cosa fare in questa fase e cosa serve.
 *
 * - "Cosa fare": le voci della checklist di questa fase; un tocco le segna fatte.
 * - "Materiali e attrezzi": le righe del carico di questa fase, con il loro stato.
 * - «Manca qualcosa?»: in un tocco diventa da comprare (cantiere + richieste).
 * - «Fase finita»: se la fase chiede una foto e oggi non ce n'e', prima la foto;
 *   poi chiude le voci rimaste e propone la fase successiva.
 * Disegno: Figma, "Passo 3 · Giorno di cantiere", P3·2a–2c e P3·3a–3c.
 */
class SiteDayPhaseActivity : BaseGeActivity() {
    companion object {
        const val EXTRA_SITE = "it.edilmilan.ge360.extra.SITE_DAY_SITE"
        const val EXTRA_DATE = "it.edilmilan.ge360.extra.SITE_DAY_DATE"
        const val EXTRA_PHASE = "it.edilmilan.ge360.extra.SITE_DAY_PHASE"

        fun launch(context: Context, siteId: String, day: LocalDate, phase: String): Intent =
            Intent(context, SiteDayPhaseActivity::class.java)
                .putExtra(EXTRA_SITE, siteId).putExtra(EXTRA_DATE, day.toString()).putExtra(EXTRA_PHASE, phase)
    }

    private data class Screen(
        val record: JobsiteRecord,
        val site: SiteDayPlanner.Site,
        val phases: List<SiteDayPlanner.PhaseDay>,
        val phase: SiteDayPlanner.PhaseDay?,
        val load: SiteDayPlanner.PhaseLoad?,
        val other: List<SiteDayPlanner.Line>,
        val photos: Int,
        val next: SiteDayPlanner.PhaseDay?
    )

    private val dayLabel = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private lateinit var siteId: String
    private lateinit var day: LocalDate
    private var phaseName = ""
    private var shown: Screen? = null
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        siteId = intent.getStringExtra(EXTRA_SITE).orEmpty()
        day = intent.getStringExtra(EXTRA_DATE)?.let { LiveRules.date(it) } ?: SiteDayStore.today()
        phaseName = savedInstanceState?.getString("phase") ?: intent.getStringExtra(EXTRA_PHASE).orEmpty()
        val root = geScreen()
        root.addView(buildScreenHeader(this, if (day == SiteDayStore.today()) "Oggi in cantiere" else "Fase del " +
            day.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ITALIAN)), onBack = { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        if (siteId.isBlank()) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("phase", phaseName)
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun read(): Screen {
        val (sites, records) = SiteDayStore.sites(this)
        val site = sites.firstOrNull { it.id == siteId } ?: error("Cantiere non trovato o chiuso")
        val record = records.getValue(siteId)
        val phases = SiteDayPlanner.phasesOn(site, day)
        val phase = phases.firstOrNull { it.phase == phaseName } ?: phases.firstOrNull { !it.done } ?: phases.firstOrNull()
        val siteLoad = SiteDayStore.read(this, day).load.sites.firstOrNull { it.site.id == siteId }
        return Screen(record, site, phases, phase, siteLoad?.phases?.firstOrNull { it.day.phase == phase?.phase },
            siteLoad?.other.orEmpty(), SiteDayStore.photosToday(this, siteId, day), SiteDayPlanner.nextPhase(site, day))
    }

    private fun load() {
        geLoad({ read() }) { result ->
            if (!geIsAlive()) return@geLoad
            result.onSuccess { v -> shown = v; v.phase?.let { phaseName = it.phase }; render(v) }.onFailure {
                body.removeAllViews()
                body.addView(geEmptyState("Fase non disponibile", it.message ?: "Archivi non leggibili", "Riprova") { load() })
            }
        }
    }

    private fun render(v: Screen) {
        body.removeAllViews()
        val phase = v.phase
        body.addView(ge360Eyebrow(v.site.title.uppercase(Locale.ITALIAN) + (phase?.let { "  /  " + it.dayLabel.uppercase(Locale.ITALIAN) } ?: "")))
        if (phase == null) {
            body.addView(geEmptyState("Nessuna fase in programma", day.format(dayLabel).replaceFirstChar { it.uppercase() } +
                ": questo cantiere non ha fasi con una data per oggi."))
            return
        }
        if (v.phases.size > 1) body.addView(geFilterRow(v.phases.map { it.phase }, phase.phase) { chosen ->
            if (chosen != phaseName) { phaseName = chosen; load() }
        })
        body.addView(geSignatureText(phase.title, GeType.TITLE, true).apply { setPadding(0, dp(GeSpace.SM), 0, 0) })
        val doneCount = phase.tasks.count { it.done }
        body.addView(geSignatureText(listOf(if (phase.done) "Fatta" else if (doneCount > 0) "In corso" else "Da iniziare",
            "${doneCount} di ${phase.tasks.size} voci fatte").joinToString(" · "), GeType.BODY_SM))

        // Cosa fare
        body.addView(geSectionLabel("Cosa fare"))
        phase.tasks.forEach { task ->
            val detail = listOf(task.detail.take(80), if (task.photoRequired) "Foto obbligatoria per chiudere" else "",
                if (task.documentRequired) "Serve un documento (es. FIR)" else "").filter { it.isNotBlank() }.joinToString(" · ")
            body.addView(geStatusRow(task.title, detail, if (task.done) "Fatto" else "Da fare",
                if (task.done) GeTone.SUCCESS else GeTone.ACCENT) { toggle(task) })
        }
        if (phase.tasks.any { it.photoRequired }) {
            body.addView(geStatusRow("Foto di fine fase", if (v.photos > 0) "${v.photos} foto di oggi nella galleria del cantiere"
                else "Obbligatoria per chiudere", if (v.photos > 0) "Allegata" else "Scatta",
                if (v.photos > 0) GeTone.SUCCESS else GeTone.DANGER) { openGallery() })
        }

        // Materiali e attrezzi
        body.addView(geSectionLabel("Materiali e attrezzi"))
        val lines = v.load?.lines.orEmpty()
        when {
            v.load == null && phase.done ->
                body.addView(geSignatureText("Fase già fatta: il carico non serve più.", GeType.BODY_SM))
            v.load?.noPack == true || (v.load != null && lines.isEmpty()) ->
                body.addView(geStatusRow("Nessun pacchetto per questa fase", "Aggiungi a mano quello che ti serve.", "+", GeTone.ACCENT) {
                    SiteDayUi.addSheet(this, listOf(v.record), phase.phase, State.TO_LOAD) { load() }
                })
            else -> lines.forEach { line ->
                body.addView(SiteDayUi.row(this, line) { SiteDayUi.lineSheet(this, v.record, line) { load() } })
            }
        }
        if (v.other.isNotEmpty() && !phase.done) {
            body.addView(geSignatureText("Altro segnato per il cantiere", GeType.H3, true).apply { setPadding(0, dp(GeSpace.MD), 0, 0) })
            v.other.forEach { line -> body.addView(SiteDayUi.row(this, line) { SiteDayUi.lineSheet(this, v.record, line) { load() } }) }
        }

        body.addView(geSecondaryButton("Manca qualcosa?") { missingSheet(v) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.LG) })
        if (!phase.done) body.addView(gePrimaryButton("Fase finita") { finishPhase(v) },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        else v.next?.let { next ->
            body.addView(gePrimaryButton("Apri la prossima: " + next.phase) { openPhase(next) },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        }
    }

    private fun toggle(task: SiteDayPlanner.Task) {
        if (busy) return
        busy = true
        geLoad({ SiteDayStore.setTaskDone(this, siteId, task.id, !task.done) }) { result ->
            busy = false
            if (!geIsAlive()) return@geLoad
            result.onFailure { Toast.makeText(this, it.message ?: "Voce non aggiornata", Toast.LENGTH_LONG).show() }
            load()
        }
    }

    private fun openGallery() {
        startActivity(SmartNavigation.jobsiteIntent(this, SmartNavigation.Route.GALLERY, siteId))
    }

    private fun openPhase(next: SiteDayPlanner.PhaseDay) {
        val target = if (next.first.isAfter(day)) next.first else day
        startActivity(launch(this, siteId, target, next.phase))
        finish()
    }

    /** «Manca qualcosa?»: le cose di questa fase con un tocco, oppure un'altra voce con quantita'. */
    private fun missingSheet(v: Screen) {
        val phase = v.phase ?: return
        geBottomSheet("Manca qualcosa?", v.site.title + " · " + phase.phase) { body, sheet ->
            val lines = v.load?.lines.orEmpty() + v.other
            if (lines.isNotEmpty()) body.addView(ge360Eyebrow("Aggiungi a «Da comprare» con un tocco"))
            lines.forEach { line ->
                val already = line.state == State.TO_BUY
                body.addView(geStatusRow(line.name, line.quantityLabel.ifBlank { line.note },
                    if (already) "Già in lista" else "+ Aggiungi", if (already) GeTone.SUCCESS else GeTone.ACCENT,
                    if (already) null else ({
                        SiteDayUi.write(this, {
                            SiteDayStore.markMissing(this, v.record, phase.phase, line.kind, line.name,
                                line.quantity ?: 1.0, line.unit)
                        }) { sheet.dismiss(); toast("${line.name}: da comprare"); load() }
                    })))
            }
            body.addView(gePrimaryButton("+ Altra voce e quantità") {
                sheet.dismiss()
                SiteDayUi.addSheet(this, listOf(v.record), phase.phase, State.TO_BUY) { load() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
            body.addView(geSignatureText("Finisce tra i materiali da comprare del cantiere e nel carico di domani.", GeType.BODY_SM))
        }.show()
    }

    /** «Fase finita»: prima la foto se serve, poi la conferma con la fase successiva. */
    private fun finishPhase(v: Screen) {
        val phase = v.phase ?: return
        if (phase.tasks.any { it.photoRequired && !it.done } && v.photos == 0) {
            geBottomSheet("Prima di chiudere", v.site.title + " · " + phase.phase) { body, sheet ->
                body.addView(geStatusRow("Foto di fine fase", "Richiesta per questa fase", "Manca", GeTone.DANGER))
                body.addView(gePrimaryButton("Scatta o scegli la foto") { sheet.dismiss(); openGallery() },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
                body.addView(geSecondaryButton("Torna alla fase") { sheet.dismiss() },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
                body.addView(geSignatureText("La foto va nella galleria del cantiere: quando torni qui la fase la trova da sola.", GeType.BODY_SM))
            }.show()
            return
        }
        val open = phase.tasks.filter { !it.done }
        geBottomSheet("Confermi la fine di ${phase.phase.lowercase(Locale.ITALIAN)}?", v.site.title + " · " + phase.dayLabel) { body, sheet ->
            body.addView(geStatusRow("Voci della fase", if (open.isEmpty()) "Tutte fatte"
                else "${open.size} ancora da fare: le segno fatte", "${phase.tasks.size - open.size} su ${phase.tasks.size}",
                if (open.isEmpty()) GeTone.SUCCESS else GeTone.ACCENT))
            if (phase.tasks.any { it.photoRequired }) body.addView(geStatusRow("Foto obbligatoria", "Allegata oggi", "${v.photos}", GeTone.SUCCESS))
            if (phase.tasks.any { it.documentRequired && !it.done }) body.addView(geStatusRow("Documento richiesto",
                "Ricordati di registrarlo (es. FIR) dalla scheda cantiere", "!", GeTone.ACCENT))
            v.next?.let { next ->
                body.addView(ge360Eyebrow("Prossima fase"))
                body.addView(geStatusRow(next.phase, next.first.format(dayLabel).replaceFirstChar { it.uppercase() } +
                    " · " + next.dayCount + (if (next.dayCount == 1) " giorno" else " giorni"), "", GeTone.INFO))
            }
            body.addView(gePrimaryButton(if (v.next != null) "Conferma e apri fase successiva" else "Conferma") {
                sheet.dismiss()
                close(v, open)
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) })
            body.addView(geSecondaryButton("Torna alla fase") { sheet.dismiss() },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        }.show()
    }

    private fun close(v: Screen, open: List<SiteDayPlanner.Task>) {
        if (busy) return
        busy = true
        geLoad({
            val failed = mutableListOf<String>()
            open.forEach { task ->
                runCatching { SiteDayStore.setTaskDone(this, siteId, task.id, true) }
                    .onFailure { failed += task.title + ": " + (it.message ?: "non aggiornata") }
            }
            failed
        }) { result ->
            busy = false
            if (!geIsAlive()) return@geLoad
            val failed = result.getOrElse { listOf(it.message ?: "Errore") }
            if (failed.isNotEmpty()) {
                Toast.makeText(this, "Non chiuse: " + failed.joinToString("; "), Toast.LENGTH_LONG).show()
                load()
                return@geLoad
            }
            val next = v.next
            if (next != null) { toast("Fase chiusa · ora ${next.phase}"); openPhase(next) }
            else { toast("Fase chiusa. Era l'ultima con una data: quando hai finito, chiudi il cantiere dalla scheda."); load() }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
