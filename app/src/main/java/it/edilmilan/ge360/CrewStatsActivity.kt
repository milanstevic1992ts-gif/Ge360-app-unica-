package it.edilmilan.ge360

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import it.edilmilan.ge360.core.common.ui.*
import java.time.Instant

/** «Giornate e resa» della squadra, o di una persona sola. Disegno: Figma, «Collaboratori · Resa» e «Scheda persona». */
class CrewStatsActivity : BaseGeActivity() {
    private lateinit var body: LinearLayout
    private var person = ""
    private var months = 6
    private var generation = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        person = intent.getStringExtra(EXTRA_PERSON).orEmpty()
        months = savedInstanceState?.getInt("months") ?: intent.getIntExtra(EXTRA_MONTHS, 6)
        val root = geScreen()
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(GeSpace.XXL)) }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        head("Giornate e resa")
        body.addView(geSignatureText("Un attimo…", GeType.BODY))
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("months", months)
        super.onSaveInstanceState(outState)
    }

    private fun load() {
        val token = ++generation
        val path = "/api/v1/productivity?months=$months"
        geLoad({ ServerReports.read(applicationContext, path).let { it to CrewStats.parse(it.json) } }) { result ->
            if (token != generation) return@geLoad
            body.removeAllViews()
            result.onSuccess { (loaded, data) ->
                val one = data.people.firstOrNull { it.id == person }
                head(if (person.isBlank()) "Giornate e resa" else one?.name ?: "Collaboratore")
                if (loaded.offline) body.addView(serverCopyNote(loaded.at))
                if (person.isBlank()) team(data) else if (one != null) single(data, one)
                else body.addView(geEmptyState("Nessuna giornata", "In questo periodo non ci sono presenze."))
            }.onFailure {
                head("Giornate e resa")
                body.addView(geEmptyState("Dati non disponibili", it.message ?: "Riprova", "Riprova") { load() })
            }
        }
    }

    private fun head(title: String) = body.addView(gePageTitle("COLLABORATORI", title) { finish() })

    private fun tile(label: String, value: String, note: String = "") = geStatTile(label) { number, detail ->
        number.text = value
        detail.text = note
    }

    private fun team(data: CrewStats) {
        body.addView(geFilterRow(PERIODS.keys.toList(), PERIODS.entries.first { it.value == months }.key) { months = PERIODS.getValue(it); load() })
        val usual = data.usualPerDay
        body.addView(geStatRow(tile("Giornate", CrewStats.days(data.totalDays)),
            tile("Resa di una giornata", usual?.let { wholeEuro(it) } ?: "—", if (usual == null) "servono ${data.neededSites} cantieri finiti" else "")),
            geButtonParams(GeSpace.MD))
        if (data.people.isEmpty()) {
            body.addView(geEmptyState("Ancora nessuna giornata", "Segna chi ha lavorato in «Chiudi la giornata»: da lì arrivano questi numeri."))
            return
        }
        body.addView(geSectionLabel("Persone"))
        data.people.forEach { row ->
            val main = row.works.firstOrNull { it.first != CrewStats.UNKNOWN }?.first
            body.addView(geStatusRow(row.name, CrewStats.daysLabel(row.days) + (main?.let { " · più spesso $it" } ?: ""),
                row.index?.toString() ?: "›", indexTone(row.index)) {
                startActivity(Intent(this, CrewStatsActivity::class.java).putExtra(EXTRA_PERSON, row.id).putExtra(EXTRA_MONTHS, months))
            })
        }
        body.addView(geSignatureText(if (data.people.any { it.index != null })
            "100 è la media dei tuoi cantieri finiti. È la resa del cantiere, non della singola persona."
        else "Il confronto parte da ${data.neededSites} cantieri finiti e ${data.neededDays} giornate a testa.", GeType.BODY_SM), geButtonParams(GeSpace.MD))
        if (data.slow.isNotEmpty()) {
            body.addView(geSectionLabel("Fasi più lente del solito"))
            data.slow.forEach { body.addView(geStatusRow("${it.phase} · ${it.title}", "Di solito ${CrewStats.daysLabel(it.usual)}", CrewStats.days(it.days) + " gg", GeTone.ACCENT)) }
        }
        if (data.sites.isNotEmpty()) {
            body.addView(geSectionLabel("Resa dei cantieri, per giornata"))
            data.sites.forEach { site ->
                body.addView(geStatusRow(site.title, CrewStats.daysLabel(site.days) + if (site.finished) "" else " · in corso", wholeEuro(site.perDay),
                    if (usual == null || !site.finished) GeTone.NEUTRAL else if (site.perDay >= usual * 1.1) GeTone.SUCCESS
                    else if (site.perDay <= usual * 0.85) GeTone.DANGER else GeTone.NEUTRAL))
                CrewStats.budgetLabel(site).takeIf { it.isNotEmpty() }?.let { label ->
                    body.addView(geSignatureText(label, GeType.BODY_SM).apply { if (site.over) setTextColor(Ge360Brand.Danger) })
                }
            }
            body.addView(geSignatureText("Preventivo accettato meno materiali, smaltimenti e altre spese, diviso le giornate.", GeType.BODY_SM), geButtonParams(GeSpace.MD))
        }
        if (data.lost.isNotEmpty()) {
            body.addView(geSectionLabel("Giornate perse"))
            data.lost.forEach { (reason, count) -> body.addView(geStatusRow(reason, "", count.toString())) }
        }
    }

    private fun single(data: CrewStats, row: CrewStats.Person) {
        body.addView(geStatRow(tile("Intere", row.full.toString()), tile("Mezze", row.part.toString())), geButtonParams(GeSpace.MD))
        body.addView(geSectionLabel("Giornate al mese"))
        row.months.forEach { (month, days) -> body.addView(geStatusRow(month, "", CrewStats.days(days))) }
        body.addView(geSectionLabel("Che lavori ha fatto"))
        row.works.forEach { (work, days) -> body.addView(geStatusRow(work, "", CrewStats.days(days) + " gg")) }
        body.addView(geSectionLabel("Resa dei suoi cantieri"))
        val index = row.index
        if (index == null) body.addView(geStatusRow("Ancora pochi dati", "Servono ${data.neededSites} cantieri finiti e ${data.neededDays} giornate"))
        else body.addView(geStatusRow(if (index >= 105) "Sopra la media" else if (index <= 95) "Sotto la media" else "Nella media",
            "${row.yieldSites} cantieri finiti, ${CrewStats.daysLabel(row.yieldDays)}", index.toString(), indexTone(index)))
    }

    /** Nessun rosso sulle persone: il numero dipende dal cantiere, non solo da chi ci lavora. */
    private fun indexTone(index: Int?) = if (index != null && index >= 105) GeTone.SUCCESS else GeTone.NEUTRAL

    companion object {
        private const val EXTRA_PERSON = "it.edilmilan.ge360.extra.CREW_PERSON"
        private const val EXTRA_MONTHS = "it.edilmilan.ge360.extra.CREW_MONTHS"
        private val PERIODS = linkedMapOf("6 mesi" to 6, "3 mesi" to 3, "1 anno" to 12)
    }
}

/** Quando manca la rete si dice di quando sono i numeri. */
internal fun android.content.Context.serverCopyNote(at: Long) = geSignatureText(
    "Server non raggiungibile: dati del " + Instant.ofEpochMilli(at).atZone(SiteDayStore.ZONE).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM, HH:mm")),
    GeType.BODY_SM)

/** Le stime si leggono in euro interi: i centesimi darebbero una precisione che non c'e'. */
internal fun wholeEuro(cents: Long): String = LiveRules.euro(Math.round(cents / 100.0) * 100)
