package it.edilmilan.ge360

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import it.edilmilan.ge360.core.common.WorkCalendar
import it.edilmilan.ge360.core.common.WorkCalendar.Closure
import it.edilmilan.ge360.core.common.WorkCalendarStore
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * «Programma ferie», aperto dal Calendario. Natale e Pasqua sono sempre liberi;
 * il resto solo se si segna qui. Prima di salvare si vede quali lavori si
 * spostano, cantiere per cantiere.
 */
class ClosuresActivity : BaseGeActivity() {
    private data class Read(val own: List<Closure>, val sites: List<SiteDayPlanner.Site>)

    private val full = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ITALIAN)
    private lateinit var body: LinearLayout
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        geLoad({ Read(WorkCalendarStore.load(this), SiteDayStore.sites(this).first) }) { result ->
            body.removeAllViews()
            body.addView(gePageTitle("CALENDARIO", "Programma ferie") { finish() })
            result.onSuccess(::render).onFailure { body.addView(geEmptyState("Ferie non disponibili", it.message ?: "Archivi non leggibili", "Riprova") { load() }) }
        }
    }

    private fun period(row: Closure) = row.start.format(full) + if (row.end == row.start) "" else " – " + row.end.format(full)
    private fun workdays(row: Closure): Int = generateSequence(row.start) { it.plusDays(1) }.takeWhile { !it.isAfter(row.end) }.count { !WorkCalendar.weekend(it) }

    private fun render(data: Read) {
        val today = SiteDayStore.today()
        body.addView(geSignatureText("In questi giorni l'app non mette lavori in programma. Vale per tutti i cantieri.", GeType.BODY))
        conflicts(data, today)

        body.addView(geSectionLabel("Le nostre ferie"))
        val upcoming = data.own.filter { !it.end.isBefore(today) }
        if (upcoming.isEmpty()) body.addView(geSignatureText("Nessuna ferie segnata.", GeType.BODY))
        upcoming.forEach { row ->
            val days = workdays(row)
            body.addView(geStatusRow(row.label, period(row), if (days == 1) "1 giorno" else "$days giorni", GeTone.SUCCESS) { edit(data, row, row) })
        }
        body.addView(gePrimaryButton("+ Aggiungi ferie") {
            val start = WorkCalendar.nextWorkday(today.plusDays(1))
            edit(data, null, Closure(start, start, "Ferie"))
        }, geButtonParams(GeSpace.MD))

        body.addView(geSectionLabel("Sempre liberi"))
        (today.year..today.year + 1).flatMap { listOf(WorkCalendar.easter(it), WorkCalendar.christmas(it)) }
            .filter { !it.end.isBefore(today) }.take(2).forEach { body.addView(geStatusRow(it.label, period(it), "Libero", GeTone.SUCCESS)) }

        val others = WorkCalendar.suggestions(today).filter { WorkCalendar.closureAt(it.start, data.own) == null }
        if (others.isNotEmpty()) {
            body.addView(geSectionLabel("Altre feste: tocca se state a casa"))
            others.forEach { row -> body.addView(geStatusRow(row.label, period(row), "Si lavora") { edit(data, null, row) }) }
        }
        body.addView(geSignatureText("Se manca una sola persona, segnalo in Calendario nella pianificazione della squadra: i cantieri non si fermano.", GeType.BODY_SM),
            geButtonParams(GeSpace.LG))
    }

    /** Lavori messi prima di segnare le ferie, o il giorno di Natale: si sistemano con un tocco. */
    private fun conflicts(data: Read, today: LocalDate) {
        val rows = data.sites.mapNotNull { site -> JobsiteToday.onClosedDay(site, today)?.let { site to it } }
        if (rows.isEmpty()) return
        body.addView(geSectionLabel("Lavori in giorni liberi"))
        rows.forEach { (site, day) ->
            val block = WorkCalendar.closureAt(day) ?: return@forEach
            body.addView(geStatusRow(site.title, "Lavori previsti ${day.format(pageDay)}: ${block.label}", "Sposta", GeTone.DANGER) {
                val from = maxOf(block.start, today)
                val map = { d: LocalDate -> WorkCalendar.remap(d, from, { WorkCalendar.weekend(it) || (it !in block && WorkCalendar.isOff(it)) }, { WorkCalendar.isOff(it) }) }
                geBottomSheet("Sposta i lavori", site.title + " · " + block.label) { content, sheet ->
                    content.addView(preview(listOf(site), from, map))
                    content.addView(gePrimaryButton("Sposta") {
                        write({ if (JobsiteDayStore.moveForClosure(applicationContext, site.id, from, block.label, map)) emptyList() else listOf(site.title) }) { sheet.dismiss() }
                    }, geButtonParams(GeSpace.MD))
                }.show()
            })
        }
    }

    /** [old] null = ferie nuove. Cambiare o togliere le ferie ricalcola i lavori dallo stesso punto. */
    private fun edit(data: Read, old: Closure?, initial: Closure) {
        val today = SiteDayStore.today()
        geBottomSheet(if (old == null) "Quando non si lavora?" else "Modifica ferie", null) { content, sheet ->
            var start = initial.start
            var end = initial.end
            val label = geInput("Ferie, ponte, festa…", initial = initial.label)
            content.geLabeledField("Nome", label)
            val result = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            fun next() = data.own.filter { it != old } + Closure(start, end, label.text.toString().trim().ifBlank { "Ferie" })
            fun show() {
                result.removeAllViews()
                if (end.isBefore(start)) {
                    result.addView(geSignatureText("La fine viene prima dell'inizio.", GeType.BODY).apply { setTextColor(Ge360Brand.Danger) })
                    return
                }
                val rows = next()
                actions(result, data, rows, maxOf(minOf(start, old?.start ?: start), today), label.text.toString().trim().ifBlank { "Ferie" }, "Salva") { sheet.dismiss() }
            }
            content.addView(geDateButton("Primo giorno · ", start) { start = it; if (end.isBefore(it)) end = it; show() }, geButtonParams(GeSpace.MD))
            content.addView(geDateButton("Ultimo giorno · ", end) { end = it; show() }, geButtonParams(GeSpace.SM))
            content.addView(result)
            show()
            if (old != null) content.addView(geLinkButton("Togli queste ferie") { sheet.dismiss(); remove(data, old) }, geButtonParams(GeSpace.SM))
        }.show()
    }

    private fun remove(data: Read, old: Closure) = geBottomSheet("Togliere ${old.label}?", period(old)) { content, sheet ->
        actions(content, data, data.own - old, maxOf(old.start, SiteDayStore.today()), old.label + " tolte", "Togli") { sheet.dismiss() }
    }.show()

    /** Anteprima dei lavori e bottoni: con spostamento, oppure solo le ferie. */
    private fun actions(target: LinearLayout, data: Read, rows: List<Closure>, from: LocalDate, reason: String, verb: String, done: () -> Unit) {
        val before = data.own
        val map = { d: LocalDate -> WorkCalendar.remap(d, from, { WorkCalendar.isOff(it, before) }, { WorkCalendar.isOff(it, rows) }) }
        val touched = data.sites.filter { JobsiteToday.remap(it, from, map).isNotEmpty() }
        if (touched.isEmpty()) {
            target.addView(geSignatureText("Nessun lavoro da spostare.", GeType.BODY), geButtonParams(GeSpace.MD))
            target.addView(gePrimaryButton(verb) { write({ WorkCalendarStore.save(applicationContext, rows); emptyList() }, done) }, geButtonParams(GeSpace.MD))
            return
        }
        target.addView(preview(touched, from, map))
        target.addView(gePrimaryButton("$verb e sposta i lavori") {
            write({
                WorkCalendarStore.save(applicationContext, rows)
                touched.filter { site -> !runCatching { JobsiteDayStore.moveForClosure(applicationContext, site.id, from, reason, map) }.getOrDefault(false) }.map { it.title }
            }, done)
        }, geButtonParams(GeSpace.MD))
        target.addView(geSecondaryButton("$verb senza spostare") { write({ WorkCalendarStore.save(applicationContext, rows); emptyList() }, done) }, geButtonParams(GeSpace.SM))
    }

    private fun preview(sites: List<SiteDayPlanner.Site>, from: LocalDate, map: (LocalDate) -> LocalDate): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(geSectionLabel("Lavori che si spostano"))
        sites.forEach { site ->
            val moves = JobsiteToday.remap(site, from, map)
            moves.groupBy { it.task.phase }.forEach { (phase, rows) ->
                val old = rows.minOf { requireNotNull(it.task.start) } to rows.maxOf { it.task.end ?: requireNotNull(it.task.start) }
                val new = rows.minOf { it.start } to rows.maxOf { it.end ?: it.start }
                addView(geStatusRow("${site.title} · $phase", span(old) + ", ora " + span(new), "", GeTone.ACCENT))
            }
        }
    }

    private fun span(days: Pair<LocalDate, LocalDate>) =
        days.first.format(pageDay) + if (days.first == days.second) "" else " – " + days.second.format(pageDay)

    /** Scrive in background; [work] restituisce i cantieri da controllare a mano. */
    private fun write(work: () -> List<String>, done: () -> Unit) {
        if (busy) return
        busy = true
        geLoad(work) { result ->
            busy = false
            result.onSuccess { failed ->
                done()
                Toast.makeText(this, if (failed.isEmpty()) "Salvato" else "Salvato. Controlla le date di: " + failed.joinToString(", "), Toast.LENGTH_LONG).show()
            }.onFailure { Toast.makeText(this, it.message ?: "Non salvato", Toast.LENGTH_LONG).show() }
            load()
        }
    }
}
