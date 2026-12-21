package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate

/**
 * «Chiudi la giornata»: cinque passi brevi, sempre nello stesso ordine. Ogni
 * tocco salva subito, quindi si puo' saltare un passo o uscire a meta' senza
 * perdere niente. Alla fine si chiude il rapportino del giorno.
 */
class CloseDayActivity : BaseGeActivity() {
    companion object {
        private const val EXTRA_DAY = "it.edilmilan.ge360.extra.CLOSE_DAY"
        private val TITLES = listOf("Cosa hai finito?", "Chi ha lavorato?", "Spese di oggi", "Foto e cliente", "Cosa serve dopo")
        fun launch(context: Context, siteId: String, day: LocalDate = SiteDayStore.today()): Intent = Intent(context, CloseDayActivity::class.java)
            .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, siteId)
            // Il giorno si fissa qui: se finisci dopo mezzanotte resta la giornata giusta.
            .putExtra(EXTRA_DAY, day.toString())
    }

    private lateinit var body: LinearLayout
    private lateinit var bar: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var live: LiveJobsite
    private lateinit var day: LocalDate
    private var id = ""
    private var step = 0
    private var shown: JobsiteDayStore.Read? = null
    private var generation = 0
    private var closing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        id = intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty()
        day = LiveRules.date(intent.getStringExtra(EXTRA_DAY)) ?: SiteDayStore.today()
        step = (savedInstanceState?.getInt("step") ?: 0).coerceIn(TITLES.indices)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XL)) }
        bar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { addView(body) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(bar)
        setContentView(root)
        live = LiveJobsite(this, body, id, onChanged = ::load)
        if (id.isBlank()) finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("step", step)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() { super.onResume(); if (id.isNotBlank()) load() }

    private fun load() {
        val token = ++generation
        geLoad({ JobsiteDayStore.read(applicationContext, id, day) }) { result ->
            if (token != generation) return@geLoad
            result.onSuccess { shown = it; render(it) }.onFailure {
                body.removeAllViews()
                bar.removeAllViews()
                body.addView(gePageTitle("CHIUDI LA GIORNATA", "Non disponibile") { finish() })
                body.addView(geEmptyState("Giornata non leggibile", it.message ?: "Riprova", "Riprova") { load() })
            }
        }
    }

    private fun go(next: Int) {
        step = next
        shown?.let(::render)
        scroll.scrollTo(0, 0)
    }

    private fun render(data: JobsiteDayStore.Read) {
        body.removeAllViews()
        bar.removeAllViews()
        body.addView(gePageTitle("${data.live.site.displayTitle()} · ${step + 1} di ${TITLES.size}".uppercase(), TITLES[step]) { finish() })
        body.addView(geProgressLine(step + 1, TITLES.size, Ge360Brand.Primary))
        when (step) {
            0 -> works(data)
            1 -> live.presenceRows(body, data.live.site, data.people, day)
            2 -> costs(data)
            3 -> photosAndClient(data)
            else -> next(data)
        }
        val last = step == TITLES.lastIndex
        val forward = gePrimaryButton(if (last) "Chiudi la giornata" else "Avanti") { if (last) close(data) else go(step + 1) }
        bar.addView(if (step == 0) geActionBar(forward) else geActionBar(geSecondaryButton("Indietro") { go(step - 1) }, forward))
    }

    private fun hint(text: String) = body.addView(geSignatureText(text, GeType.BODY).apply { setPadding(0, dp(GeSpace.MD), 0, 0) })

    private fun works(data: JobsiteDayStore.Read) = with(live) {
        val focus = data.focus
        focus.current.forEach { body.addView(taskCard(it.phase, it.dayLabel.replaceFirstChar { c -> c.uppercase() }, it.tasks)) }
        if (focus.undated.isNotEmpty()) body.addView(taskCard(focus.undated.first().phase, "", focus.undated))
        if (focus.late.isNotEmpty()) body.addView(taskCard("Rimasti indietro", "", focus.late, showPhase = true))
        if (focus.current.isEmpty() && focus.undated.isEmpty() && focus.late.isEmpty()) hint("Oggi nessun lavoro in programma. Se hai anticipato qualcosa, spuntalo in Fasi.")
        val elsewhere = data.doneToday - focus.current.flatMap { it.tasks }.map { it.title }.toSet()
        if (elsewhere.isNotEmpty()) hint("Fatti oggi anche: " + elsewhere.joinToString(", "))
        data.idle?.let { hint("Giornata non lavorata: $it. Per cambiare le date usa Piano lavorazioni, nella scheda Fasi.") }
        if (data.canBeIdle) body.addView(geLinkButton("Oggi non si è lavorato") { idleSheet(data) }, geButtonParams(GeSpace.MD))
    }

    private fun idleSheet(data: JobsiteDayStore.Read) {
        geBottomSheet("Oggi non si è lavorato", data.live.site.displayTitle() + " · " + day.format(pageDay)) { content, sheet ->
            content.addView(geSectionLabel("Perché"))
            var reason = JobsiteToday.IDLE_REASONS.first()
            val note = geInput("Nota (facoltativa)")
            content.addView(geFilterRow(JobsiteToday.IDLE_REASONS, reason) {
                reason = it
                note.hint = if (it == JobsiteToday.IDLE_REASONS.last()) "Scrivi il motivo" else "Nota (facoltativa)"
            })
            content.addView(note, geButtonParams(GeSpace.SM))
            val preview = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val confirm = gePrimaryButton("") {}
            val choices = linkedMapOf("1 giorno" to 1, "2 giorni" to 2, "3 giorni" to 3, "5 giorni" to 5, "Non spostare" to 0)
            var days = if (JobsiteToday.shift(data.site, day, 1).isEmpty()) 0 else 1
            fun span(start: LocalDate, end: LocalDate) = start.format(pageDay) + if (end == start) "" else " – " + end.format(pageDay)
            fun fill() {
                preview.removeAllViews()
                val moves = JobsiteToday.shift(data.site, day, days)
                moves.groupBy { it.task.phase }.forEach { (phase, rows) ->
                    val before = span(rows.minOf { requireNotNull(it.task.start) }, rows.maxOf { it.task.end ?: requireNotNull(it.task.start) })
                    preview.addView(geStatusRow(phase, before + ", ora " + span(rows.minOf { it.start }, rows.maxOf { it.end ?: it.start }), "", GeTone.ACCENT))
                }
                if (moves.isNotEmpty()) preview.addView(geSignatureText(
                    "Si spostano anche gli acquisti non ancora in lista, le date previste delle rate e la fine del cantiere.", GeType.BODY_SM))
                confirm.text = if (moves.isEmpty()) "Chiudi la giornata" else "Chiudi la giornata e sposta"
            }
            if (days > 0) {
                content.addView(geSectionLabel("Sposta i lavori rimasti di"))
                content.addView(geFilterRow(choices.keys.toList(), "1 giorno") { days = choices.getValue(it); fill() })
            }
            content.addView(preview)
            fill()
            confirm.setOnClickListener {
                val text = note.text.toString().trim()
                if (reason == JobsiteToday.IDLE_REASONS.last() && text.isBlank()) note.error = "Scrivi il motivo"
                else if (!closing) {
                    closing = true
                    val line = JobsiteToday.idleLine(reason, text)
                    val shift = days
                    geLoad({ JobsiteDayStore.closeIdle(applicationContext, data, day, line, shift) }) { result ->
                        closing = false
                        result.onSuccess { complete ->
                            sheet.dismiss()
                            closed(data, when {
                                !complete -> "Lavori spostati. Controlla a mano fine cantiere e rate"
                                shift > 0 -> "Giornata chiusa, lavori spostati"
                                else -> "Giornata chiusa"
                            })
                        }.onFailure { Toast.makeText(this, it.message ?: "Giornata non chiusa", Toast.LENGTH_LONG).show(); load() }
                    }
                }
            }
            content.addView(confirm, geButtonParams(GeSpace.MD))
        }.show()
    }

    private fun closed(data: JobsiteDayStore.Read, message: String) {
        runCatching { CloseDayReminders.dismiss(applicationContext, data.live.site.id) }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun costs(data: JobsiteDayStore.Read) {
        if (data.costs.isEmpty()) hint("Nessuna spesa registrata oggi.")
        data.costs.forEach { cost ->
            body.addView(geStatusRow(cost.title, cost.detail, cost.cents?.let { LiveRules.euro(it) }.orEmpty(), if (cost.paid) GeTone.SUCCESS else GeTone.ACCENT))
        }
        body.addView(geCompactRow(
            geSecondaryButton("Scansiona scontrino") {
                startActivity(SmartNavigation.intent(this, SmartNavigation.Route.SCAN_RECEIPT).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, id))
            },
            geSecondaryButton("+ Spesa a mano") { openNewExpense(data.live.site) }))
    }

    private fun photosAndClient(data: JobsiteDayStore.Read) {
        val needed = data.focus.current.any { it.photosRequired > 0 }
        body.addView(geStatusRow(if (data.photos == 0) "Nessuna foto oggi" else "${data.photos} foto oggi",
            if (needed && data.photos == 0) "La fase di oggi ne chiede almeno una" else "", if (data.photos == 0) "" else "✓",
            if (data.photos > 0) GeTone.SUCCESS else if (needed) GeTone.DANGER else GeTone.NEUTRAL))
        body.addView(geSecondaryButton("Scatta una foto") { openCamera(data.live.site) }, geButtonParams(GeSpace.SM))
        val client = data.live.client ?: return
        body.addView(geSectionLabel("Com’è ${client.firstName.ifBlank { "il cliente" }} oggi?"))
        body.addView(live.impressionChoices(data.live))
        data.live.last?.takeIf { stampText(it.createdAt) == day.format(liveDate) }?.let { hint("Segnato oggi: ${it.reason}") }
    }

    private fun next(data: JobsiteDayStore.Read) {
        val date = data.nextDay
        if (date == null) hint("Nei prossimi sette giorni non c'è nessuna fase con una data.")
        else body.addView(geStatusRow(data.nextPhases.joinToString(", ") { it.phase }, "Si riparte ${date.format(pageDay)}", "", GeTone.INFO))
        val load = data.load
        if (date != null && load != null) body.addView(geStatusRow("Carico del furgone",
            "${load.lines.count { it.state == SiteDayPlanner.State.TO_LOAD }} cose da caricare", "Apri", GeTone.ACCENT) {
            startActivity(Intent(this, SiteLoadActivity::class.java).putExtra(SiteLoadActivity.EXTRA_DATE, date.toString()))
        })
        if (data.buy.isNotEmpty()) body.addView(geStatusRow("Da comprare", JobsiteToday.shortList(data.buy), data.buy.size.toString(), GeTone.ACCENT) {
            startActivity(PhaseSuppliesActivity.launch(this, id))
        })
        body.addView(geSoftButton("Manca qualcosa?") {
            SiteDayUi.addSheet(this, listOf(data.live.site), data.nextPhases.firstOrNull()?.phase.orEmpty(), SiteDayPlanner.State.TO_BUY) { load() }
        }, geButtonParams(GeSpace.MD))
    }

    private fun close(data: JobsiteDayStore.Read) {
        if (closing) return
        closing = true
        geLoad({ JobsiteDayStore.close(applicationContext, data, day) }) { result ->
            closing = false
            result.onSuccess { closed(data, "Giornata chiusa") }.onFailure { Toast.makeText(this, it.message ?: "Giornata non chiusa", Toast.LENGTH_LONG).show() }
        }
    }
}
