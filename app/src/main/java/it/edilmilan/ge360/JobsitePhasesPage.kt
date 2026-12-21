package it.edilmilan.ge360

import android.content.Context
import android.widget.LinearLayout
import it.edilmilan.ge360.PhaseSupplies.Moment
import it.edilmilan.ge360.cantieri.JobsiteProgressActivity
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteCenterActivity
import it.edilmilan.ge360.centrocantiere.JobsiteTaskPlanActivity
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate

internal data class JobsitePhasesRead(val site: JobsiteRecord, val today: LocalDate, val progress: Int?,
                                      val steps: List<PhaseSupplies.Step>, val tasks: Map<String, List<SiteDayPlanner.Task>>) {
    companion object {
        fun read(context: Context, id: String): JobsitePhasesRead {
            val today = SiteDayStore.today()
            val supplies = PhaseSuppliesStore.read(context, id, today)
            val (tasks, progress) = JobsiteWorkflowStore(context).use { store ->
                store.tasks(id).map(SiteDayStore::plannerTask).filter { it.counts } to JobsiteStore(context).use { PaymentRatesSync.progress(it, store, id) }
            }
            return JobsitePhasesRead(supplies.job, today, progress, supplies.steps, tasks.groupBy { it.phase.trim().ifBlank { "Lavorazioni" } })
        }
    }
}

/** «Fasi»: tutto il lavoro in ordine. Aperta solo la fase di adesso, le altre con un tocco. */
internal fun LiveJobsite.renderPhases(body: LinearLayout, data: JobsitePhasesRead) = with(screen) {
    val site = data.site
    if (data.steps.isEmpty()) body.addView(geEmptyState("Nessuna fase", "Le fasi arrivano dal preventivo accettato, oppure le scrivi tu.", "Crea la checklist") {
        openOn(site, JobsiteCenterActivity::class.java)
    }) else {
        val done = data.steps.count { it.moment == Moment.DONE }
        val percent = data.progress ?: (done * 100 / data.steps.size)
        val end = LiveRules.date(site.targetEndDate)?.let { " · fine prevista " + it.format(pageDay) }.orEmpty()
        body.addView(geDarkProgressCard("$percent% dei lavori", "$done di ${data.steps.size} fasi finite$end", percent, 100))
    }
    data.steps.forEachIndexed { index, step ->
        val tasks = data.tasks[step.phase].orEmpty().sortedBy { it.order }
        val dates = when {
            step.start == null -> "senza data"
            step.end == null || step.end == step.start -> step.start.format(pageDay)
            else -> step.start.format(pageDay) + " – " + step.end.format(pageDay)
        }
        val count = "${tasks.count { it.done }} di ${tasks.size}"
        val title = "${index + 1}. ${step.phase}"
        fun flip() { if (!toggled.add(step.phase)) toggled.remove(step.phase); reload() }
        if ((step.moment == Moment.NOW) == (step.phase in toggled)) {
            val tone = when (step.moment) { Moment.DONE -> GeTone.SUCCESS; Moment.NOW, Moment.NEXT -> GeTone.ACCENT; else -> GeTone.NEUTRAL }
            body.addView(geStatusRow(title, "$dates · $count fatti", step.moment.label, tone) { flip() })
        } else body.addView(taskCard(title, "${step.moment.label} · $dates · $count fatti", tasks) { card ->
            val buttons = mutableListOf(geSecondaryButton("Materiali") { startActivity(PhaseSuppliesActivity.launch(this, id)) })
            step.start?.let { start ->
                val last = step.end ?: start
                val day = if (data.today.isBefore(start)) start else if (data.today.isAfter(last)) last else data.today
                buttons += geSecondaryButton("Apri fase") { startActivity(SiteDayPhaseActivity.launch(this, id, day, step.phase)) }
            }
            buttons += geLinkButton("Riduci") { flip() }
            card.addView(geCompactRow(*buttons.toTypedArray()))
        })
    }

    body.addView(geSectionLabel("Organizza"))
    body.addView(linkRow("Materiali e attrezzi", "Cosa comprare, portare e riportare via, fase per fase") { startActivity(PhaseSuppliesActivity.launch(this, id)) })
    body.addView(linkRow("Piano lavorazioni", "Date, durate e ordine dei lavori") { openOn(site, JobsiteTaskPlanActivity::class.java) })
    body.addView(linkRow("Checklist e cronologia", "Aggiungi o togli lavori, vedi chi ha fatto cosa") { openOn(site, JobsiteCenterActivity::class.java) })
    body.addView(linkRow("Piano settimanale", "Squadre e giorni") {
        startActivity(SmartNavigation.intent(this, SmartNavigation.Route.WEEK_PLAN).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, id))
    })
    body.addView(linkRow("Avanzamento e SAL", "Peso dei lavori, percentuali e rate a mano") { openOn(site, JobsiteProgressActivity::class.java) })
}
