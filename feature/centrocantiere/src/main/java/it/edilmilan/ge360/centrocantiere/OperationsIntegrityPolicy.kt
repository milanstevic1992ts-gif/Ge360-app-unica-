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
        OperationsSchedulePolicy.endDate(task)
        QuickTaskDetails.decode(task.operationsDetails).validate(OperationsSchedulePolicy.currentDate(task))
    }
    fun mergeTask(existing:WorkflowTask,incoming:WorkflowTask):WorkflowTask {
        validateImported(incoming)
        require(existing.ge360Id==incoming.ge360Id && existing.jobsiteId==incoming.jobsiteId) {
            "Conflitto identità attività/cantiere"
        }
        require(existing.operationsOriginalDate==null || incoming.operationsOriginalDate==null ||
            existing.operationsOriginalDate==incoming.operationsOriginalDate) {"Conflitto data originaria"}
        // A legacy payload may omit the new field. Preserve it for ordinary edits,
        // but reject ambiguous old-client rescheduling rather than silently lose the range.
        if(existing.operationsEndDate?.isNotEmpty()==true && incoming.operationsEndDate==null) {
            require(incoming.operationsDate==null || incoming.operationsDate==existing.operationsDate) {
                "Client precedente: modifica intervallo non verificabile"
            }
        }
        if(existing.operationsDetails!=null && incoming.operationsDetails==null) {
            require(incoming.operationsDate==null || incoming.operationsDate==existing.operationsDate) { "Client precedente: orario non verificabile" }
        }
        val result=incoming.copy(id=existing.id,operationsDate=incoming.operationsDate ?: existing.operationsDate,
            operationsOriginalDate=incoming.operationsOriginalDate ?: existing.operationsOriginalDate,
            operationsEndDate=incoming.operationsEndDate ?: existing.operationsEndDate,
            operationsDetails=incoming.operationsDetails ?: existing.operationsDetails)
        val before=QuickTaskDetails.decode(existing.operationsDetails)
        val after=QuickTaskDetails.decode(result.operationsDetails)
        if(before.materialAmounts.isNotEmpty() && !incoming.operationsDetails.isNullOrEmpty() && !org.json.JSONObject(incoming.operationsDetails).has("materialAmounts")) {
            require(before.materialIds==after.materialIds) { "Client precedente: quantità materiali non verificabili" }
            result.operationsDetails=after.copy(materialAmounts=before.materialAmounts).encode()
        }
        val oldSeries=before.series
        val newSeries=QuickTaskDetails.decode(result.operationsDetails).series
        require(oldSeries==null || newSeries==null || oldSeries==newSeries) { "Conflitto identità serie" }
        if(oldSeries!=null && newSeries==null) result.operationsDetails=QuickTaskDetails.decode(result.operationsDetails).copy(series=oldSeries).encode()
        validateImported(result)
        // Do not confuse explicit empty date with omitted legacy field.
        if(result.copy(updatedAt=existing.updatedAt)==existing) return existing
        require(result.updatedAt>existing.updatedAt) {"Conflitto revisione attività: conserva i dati locali e verifica"}
        return result
    }
    fun validateSeriesMembership(tasks:List<WorkflowTask>) {
        val members=tasks.mapNotNull { task ->
            QuickTaskDetails.decode(task.operationsDetails).series?.let { task to it }
        }
        members.groupBy { it.second.id }.values.forEach { group ->
            val first=group.first()
            require(group.all { (task,link) ->
                task.jobsiteId==first.first.jobsiteId && link.count==first.second.count &&
                    task.ge360Id==java.util.UUID.nameUUIDFromBytes(("ge360-repeat:"+link.id+":"+link.index).toByteArray(Charsets.UTF_8)).toString()
            }) { "Identità serie incoerente" }
            require(group.map { it.second.index }.distinct().size==group.size) { "Ricorrenza duplicata" }
        }
    }

    fun requireDelete(task:WorkflowTask,plans:List<WorkflowTaskPlan>) {
        require(plans.none{task.ge360Id in it.predecessorIds}) {
            "Attività utilizzata come predecessore: correggi prima le dipendenze"
        }
    }
}
