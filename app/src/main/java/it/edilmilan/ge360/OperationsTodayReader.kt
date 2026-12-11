package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowPolicy
import it.edilmilan.ge360.centrocantiere.QuickCapturePolicy
import it.edilmilan.ge360.centrocantiere.OperationalTemplatePolicy
import it.edilmilan.ge360.giornata.DailyStore
import java.time.LocalDate
import java.time.ZoneId

internal data class OperationsBoardRead(val snapshot: OperationsBoardSnapshot, val jobs: List<JobsiteRecord>,
    val suggestions: Map<String, List<String>> = emptyMap(),val personnelNames:Map<String,String> = emptyMap()) {
    val index=DashboardOperationsPolicy.Index(snapshot)
}

/** Called only off the main thread. A broken source is not an empty schedule. */
internal object OperationsTodayReader {
    private const val GENERAL_SCOPE = QuickCapturePolicy.GENERAL_SCOPE

    fun read(context: Context, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): OperationsBoardRead {
        val warnings = mutableListOf<String>()
        val jobs = runCatching { JobsiteStore(context).use { it.list() } }
            .onFailure { warnings += "Cantieri non leggibili" }.getOrDefault(emptyList())
            .filter { it.status != JobsiteStore.STATUS_ARCHIVED && it.status != JobsiteStore.STATUS_COMPLETED }
        val sites = jobs.filter { it.ge360Id.isNotBlank() && it.ge360Id != GENERAL_SCOPE }
            .distinctBy { it.ge360Id }.map { job ->
                OperationsBoardSite(job.ge360Id, job.displayTitle().ifBlank { "Cantiere senza nome" })
            } + OperationsBoardSite(GENERAL_SCOPE, "Attività aziendali")
        val rows = mutableListOf<OperationsBoardRow>()
        val completed = mutableSetOf<String>()
        val suggestions = mutableMapOf<String, List<String>>()
        val from = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val until = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        JobsiteWorkflowStore(context).use { workflow ->
            sites.forEach { site ->
                runCatching {
                    val tasks = workflow.tasks(site.id)
                    val plans = workflow.taskPlans(site.id)
                    suggestions[site.id] = QuickCapturePolicy.suggestions(tasks, site.id)
                    val impediments=OperationalTemplatePolicy.impediments(tasks,plans)
                    tasks.forEach { task ->
                        runCatching { OperationsWorkflowPolicy.project(task) }
                            .onSuccess { rows += OperationsBoardRow(site, it, impediments[task.ge360Id],
                                task.phase==OperationalTemplatePolicy.TECH_PHASE) }
                            .onFailure { warnings += "Una o più attività non leggibili: " + site.label }
                    }
                    completed += workflow.operationsCompletedIds(site.id, from, until)
                }.onFailure { warnings += "Dati parziali: " + site.label }
            }
        }
        val personnel=runCatching { DailyStore(context).use { it.personnel().associate { p -> p.ge360Id to (p.name+if(p.active) "" else " (non attivo)") } } }
            .onFailure { warnings += "Personale non leggibile" }.getOrDefault(emptyMap())
        return OperationsBoardRead(OperationsTodayPolicy.build(day, rows, completed, warnings.distinct()), jobs, suggestions,personnel)
    }
}
