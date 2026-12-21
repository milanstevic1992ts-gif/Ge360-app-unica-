package it.edilmilan.ge360.attrezzi

import android.content.Intent
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSectionCard
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.time.LocalDate

/** Una schermata per il giro del mattino: magazzino, fornitore e furgone, per tutti i cantieri. */
class TomorrowActivity : BaseGeActivity() {
    private lateinit var body: LinearLayout
    private var dayOffset = 1
    private var margin = 10
    private var allActive = false
    private val taken = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dayOffset = savedInstanceState?.getInt("day", 1) ?: 1
        margin = savedInstanceState?.getInt("margin", 10) ?: 10
        allActive = savedInstanceState?.getBoolean("all", false) ?: false
        val root = geScreen()
        root.addView(buildScreenHeaderWithSubtitle(this, "Cosa porto, cosa compro",
            "Tutti i cantieri del giorno insieme", onBack = { finish() }))
        root.addView(geFilterRow(listOf("Oggi", "Domani", "Dopodomani"), DAYS[dayOffset]) {
            dayOffset = DAYS.indexOf(it); taken.clear(); render()
        })
        root.addView(geFilterRow(listOf("Scorta 0%", "Scorta 10%", "Scorta 20%"), "Scorta $margin%") {
            margin = it.removePrefix("Scorta ").removeSuffix("%").toInt(); render()
        })
        // Passo 3: la stessa lista divisa per cantiere e per fase, con gli stati del furgone.
        // La schermata sta nel modulo app (vede checklist e attrezzi): si apre per nome.
        val phased = Intent().setClassName(packageName, "it.edilmilan.ge360.SiteLoadActivity")
        if (phased.resolveActivity(packageManager) != null) root.addView(geSecondaryButton("Carico fase per fase") {
            startActivity(phased.putExtra("it.edilmilan.ge360.extra.SITE_LOAD_DATE",
                LocalDate.now().plusDays(dayOffset.toLong()).toString()))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) })
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("day", dayOffset); outState.putInt("margin", margin); outState.putBoolean("all", allActive)
        super.onSaveInstanceState(outState)
    }

    private fun jobsFor(date: LocalDate): List<TomorrowPlanner.Job> {
        val planned = VanPreparationStore(this).list().filter { it.date == date.toString() && !it.completed }
            .map { TomorrowPlanner.Job(it.jobsiteId, it.jobsiteTitle.ifBlank { it.jobsiteCode }) }
        if (planned.isNotEmpty() && !allActive) return planned.distinctBy { it.id }
        return JobsiteStore(this).use { store ->
            store.list(status = JobsiteStore.STATUS_ACTIVE).map { TomorrowPlanner.Job(it.ge360Id, it.displayTitle()) }
        }
    }

    private fun render() {
        body.removeAllViews()
        val date = LocalDate.now().plusDays(dayOffset.toLong())
        val dayLabel = DAYS[dayOffset].lowercase()
        val plan = runCatching {
            val jobs = jobsFor(date)
            val resources = ToolsStore(this).use { tools -> jobs.associate { it.id to tools.jobResources(it.id) } }
            val result = MaterialInventoryStore(this).use { stock ->
                TomorrowPlanner.plan(jobs, resources, { name, unit -> stock.findByName(name, unit)?.stockQty }, margin)
            }
            jobs to result
        }.getOrElse {
            body.addView(geSignatureText("Dati non disponibili: ${it.message ?: "errore"}", GeType.BODY)); return
        }
        val (jobs, result) = plan

        body.addView(geSignatureText(
            if (jobs.isEmpty()) "Nessun cantiere per $dayLabel. Prepara il furgone da un cantiere oppure mostra tutti quelli in corso."
            else "Cantieri: " + jobs.joinToString(" · ") { it.title }, GeType.BODY_SM).apply {
            setPadding(0, dp(GeSpace.MD), 0, 0)
        })
        body.addView(geSecondaryButton(if (allActive) "Solo i cantieri programmati" else "Mostra tutti i cantieri in corso") {
            allActive = !allActive; taken.clear(); render()
        })

        body.addView(geSectionCard("Attrezzi da caricare", "${result.tools.size} attrezzi · spunta quando li carichi") { card ->
            if (result.tools.isEmpty()) card.addView(geSignatureText("Nessun attrezzo segnato.", GeType.BODY_SM))
            result.tools.forEach { tool ->
                val note = if (tool.conflict) " · serve in ${tool.jobsites.size} cantieri!" else " · ${tool.jobsites.joinToString()}"
                card.addView(check("tool:" + tool.name, tool.name + note, tool.conflict))
            }
        }, sectionParams())

        body.addView(geSectionCard("Da prendere in magazzino", "Ce n'è abbastanza") { card ->
            if (result.fromStock.isEmpty()) card.addView(geSignatureText("Niente da prendere.", GeType.BODY_SM))
            result.fromStock.forEach { m ->
                card.addView(check("stock:" + m.name, "${m.name}: ${TomorrowPlanner.number(m.needed)} ${m.unit}" +
                    detail(m), false))
            }
        }, sectionParams())

        body.addView(geSectionCard("Da comprare", "Già tolto quello che hai, con scorta del $margin%") { card ->
            if (result.toBuy.isEmpty()) card.addView(geSignatureText("Niente: il magazzino basta.", GeType.BODY_SM))
            result.toBuy.forEach { m ->
                val stock = m.inStock?.let { " (ne hai ${TomorrowPlanner.number(it)})" } ?: " (non in magazzino)"
                card.addView(check("buy:" + m.name, "${m.name}: ${TomorrowPlanner.number(m.toBuy)} ${m.unit}$stock" +
                    detail(m), false))
            }
            card.addView(gePrimaryButton("Condividi la lista acquisti") {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, TomorrowPlanner.shoppingText(result, dayLabel))
                }, "Invia lista"))
            })
        }, sectionParams())

        body.addView(geSignatureText("La lista nasce da attrezzi e materiali segnati in ogni cantiere (Preparazione lavori). " +
            "È un aiuto: puoi portare meno e comprare di più, o il contrario.", GeType.BODY_SM).apply {
            setPadding(0, dp(GeSpace.MD), 0, dp(GeSpace.XL))
        })
    }

    private fun detail(m: TomorrowPlanner.MaterialNeed): String =
        if (m.perJobsite.size > 1) "\n" + m.perJobsite.joinToString(" · ") { "${it.first} ${TomorrowPlanner.number(it.second)}" } else ""

    private fun check(key: String, label: String, warn: Boolean) = CheckBox(this).apply {
        text = label
        textSize = GeType.BODY
        minHeight = dp(GeTouch.MINIMUM)
        setTextColor(if (warn) Ge360Brand.Warning else Ge360Brand.Text)
        isChecked = key in taken
        setOnCheckedChangeListener { _, checked -> if (checked) taken += key else taken -= key }
    }

    private fun sectionParams() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) }

    private companion object {
        val DAYS = listOf("Oggi", "Domani", "Dopodomani")
    }
}
