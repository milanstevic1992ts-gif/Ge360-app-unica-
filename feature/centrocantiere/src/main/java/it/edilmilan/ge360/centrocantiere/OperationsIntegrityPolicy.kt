package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate

/** Restore is explicit, but importing an older snapshot must not silently win a conflict. */
object OperationsIntegrityPolicy {
    fun validateImported(task:WorkflowTask) {
        require(task.ge360Id.isNotBlank() && task.jobsiteId.isNotBlank() && task.title.isNotBlank())
        require(task.status in WorkflowStatuses.ALL)
        require(task.createdAt>0 && task.updatedAt>0)
        task.operationsDate?.takeIf{it.isNotEmpty()}?.let{LocalDate.parse(it)}
        task.operationsOriginalDate?.takeIf{it.isNotEmpty()}?.let{LocalDate.parse(it)}
    }
    fun mergeTask(existing:WorkflowTask,incoming:WorkflowTask):WorkflowTask {
        validateImported(incoming)
        require(existing.ge360Id==incoming.ge360Id && existing.jobsiteId==incoming.jobsiteId) {
            "Conflitto identità attività/cantiere"
        }
        require(existing.operationsOriginalDate==null || incoming.operationsOriginalDate==null ||
            existing.operationsOriginalDate==incoming.operationsOriginalDate) {"Conflitto data originaria"}
        val result=incoming.copy(id=existing.id,operationsDate=incoming.operationsDate ?: existing.operationsDate,
            operationsOriginalDate=incoming.operationsOriginalDate ?: existing.operationsOriginalDate)
        // Do not confuse explicit empty date with omitted legacy field.
        if(result.copy(updatedAt=existing.updatedAt)==existing) return existing
        require(result.updatedAt>existing.updatedAt) {"Conflitto revisione attività: conserva i dati locali e verifica"}
        return result
    }
    fun requireDelete(task:WorkflowTask,plans:List<WorkflowTaskPlan>) {
        require(plans.none{task.ge360Id in it.predecessorIds}) {
            "Attività utilizzata come predecessore: correggi prima le dipendenze"
        }
    }
}
