package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import java.util.UUID

/** Pure scheduling rules; no agenda, payroll, stock or external writes. */
object SmartSchedulingPolicy {
    fun proposed(item:OperationsWorkflowItem,date:LocalDate?,startMinute:Int?=item.details.startMinute,
                 end:LocalDate?=OperationsSchedulePolicy.shiftedEnd(item,date)):OperationsWorkflowItem {
        require(item.isOpen)
        OperationsSchedulePolicy.validateSpan(date,end)
        val details=if(date==null || startMinute==null) item.details.withoutTime() else item.details.copy(startMinute=startMinute)
        details.validate(date)
        return item.copy(plannedDate=date,plannedEndDate=end,details=details)
    }

    /** Only explicit shared personnel UUIDs; unknown hours are potential conflicts. */
    data class Conflict(val otherId:String,val title:String,val sharedPeople:Int,val exact:Boolean,val confirmationKey:String)
    fun conflicts(item:OperationsWorkflowItem,others:List<OperationsWorkflowItem>):List<Conflict> {
        val start=item.plannedDate ?: return emptyList()
        if(!item.isOpen || item.details.personnelIds.isEmpty()) return emptyList()
        val end=item.plannedEndDate ?: start
        return others.asSequence().filter { it.isOpen && it.taskUuid!=item.taskUuid && it.plannedDate!=null }
            .mapNotNull { other ->
                val os=other.plannedDate!!
                val oe=other.plannedEndDate ?: os
                val sharedIds=item.details.personnelIds.intersect(other.details.personnelIds.toSet()).sorted()
                val shared=sharedIds.size
                if(shared==0 || start>oe || os>end) return@mapNotNull null
                val a=item.details.startMinute; val b=other.details.startMinute
                val exact=a!=null && b!=null && item.details.durationMinutes>0 && other.details.durationMinutes>0
                if(exact && a!=null && b!=null && !(a<b+other.details.durationMinutes && b<a+item.details.durationMinutes)) return@mapNotNull null
                val pair=listOf(item.taskUuid,other.taskUuid).sorted().joinToString(":")
                val slots=listOf(item,other).sortedBy { it.taskUuid }.joinToString("|") { "${it.plannedDate}/${it.plannedEndDate}/${it.details.startMinute}/${it.details.durationMinutes}" }
                Conflict(other.taskUuid,other.title,shared,exact,pair+"|"+slots+"|"+sharedIds.joinToString(","))
            }.distinctBy { it.confirmationKey }.sortedBy { it.title }.toList()
    }

    fun reassigned(item:OperationsWorkflowItem,people:List<String>):OperationsWorkflowItem {
        require(item.isOpen)
        val details=item.details.copy(personnelIds=people.distinct().sorted())
        require(people.size==people.distinct().size)
        details.validate(item.plannedDate)
        return item.copy(details=details)
    }

    /** Advisory dates only. No shift is applied, and absence of recorded conflicts is not availability. */
    fun suggestedDays(item:OperationsWorkflowItem,others:List<OperationsWorkflowItem>,from:LocalDate):List<LocalDate> {
        if(item.state!=OperationsExecutionState.TODO && item.state!=OperationsExecutionState.IN_PROGRESS) return emptyList()
        if(item.details.personnelIds.isEmpty()) return emptyList()
        return (0..6).map { from.plusDays(it.toLong()) }.filter { day ->
            runCatching { conflicts(proposed(item,day),others).isEmpty() }.getOrDefault(false)
        }.take(3)
    }

    /** Explicit finite repetition, one independent UUID for each real planned occurrence.
     * Copy only manual quick tasks, no evidence/photos/documents, progress or work-pack links. */
    fun copies(source:WorkflowTask,expected:OperationsWorkflowItem,commandUuid:String,first:LocalDate,
               count:Int,intervalDays:Int):List<QuickCaptureRequest> {
        check(OperationsWorkflowPolicy.project(source)==expected)
        require(source.source==WorkflowSources.MANUAL && source.workPackId.isBlank())
        val category=requireNotNull(QuickCapturePolicy.category(source)) { "Duplica soltanto attività operative manuali" }
        require(UUID.fromString(commandUuid).toString()==commandUuid && count in 1..12 && intervalDays in listOf(1,7,14,30))
        val span=if(expected.plannedDate!=null && expected.plannedEndDate!=null)
            java.time.temporal.ChronoUnit.DAYS.between(expected.plannedDate,expected.plannedEndDate) else 0L
        require(count==1 || span<intervalDays) { "Le ripetizioni si sovrappongono" }
        val details=expected.details.copy(documentIds=emptyList(),photoIds=emptyList(),series=null)
        return (0 until count).map { index ->
            val date=first.plusDays(index.toLong()*intervalDays)
            val id=UUID.nameUUIDFromBytes(("ge360-repeat:"+commandUuid+":"+index).toByteArray(Charsets.UTF_8)).toString()
            QuickCaptureRequest(id,source.jobsiteId,source.title,date,category,source.detail,
                if(span>0) date.plusDays(span) else null,source.owner,details.copy(series=if(count>1) TaskSeriesLink(commandUuid,index,count) else null))
        }
    }

    data class Move(val before:OperationsWorkflowItem,val after:OperationsWorkflowItem)
    /** Shift this and later open occurrences, leaving completed, past and undated siblings alone.
     * Selected occurrence may itself be overdue; the target must not be in the past. */
    fun seriesMoves(selected:OperationsWorkflowItem,all:List<OperationsWorkflowItem>,target:LocalDate,today:LocalDate):List<Move> {
        val link=requireNotNull(selected.details.series)
        val start=requireNotNull(selected.plannedDate)
        require(selected.isOpen && target>=today)
        check(all.count { it==selected }==1) { "Attività cambiata" }
        val siblings=all.filter { it.details.series?.id==link.id }
        require(siblings.all { it.jobsiteUuid==selected.jobsiteUuid && it.details.series?.count==link.count })
        require(siblings.map { it.details.series!!.index }.distinct().size==siblings.size)
        val shift=java.time.temporal.ChronoUnit.DAYS.between(start,target)
        val chosen=siblings.filter { it.isOpen && it.details.series!!.index>=link.index &&
            (it.taskUuid==selected.taskUuid || it.plannedDate?.let { d -> d>=today }==true) }
        return chosen.sortedBy { it.details.series!!.index }.map {
            val day=it.plannedDate!!.plusDays(shift)
            require(day>=today) { "Una ricorrenza finirebbe nel passato" }
            Move(it,proposed(it,day))
        }
    }

    /** Compare against final batch state, not the dates which are about to be vacated. */
    fun batchConflicts(proposals:List<OperationsWorkflowItem>,others:List<OperationsWorkflowItem>):List<Conflict> {
        val ids=proposals.map { it.taskUuid }.toSet()
        require(ids.size==proposals.size)
        val final=others.filter { it.taskUuid !in ids }+proposals
        return proposals.flatMap { conflicts(it,final) }.distinctBy { it.confirmationKey }.sortedBy { it.title }
    }

    /** Restore the exact previous open state, only against the completed revision. */
    fun undoTarget(current:WorkflowTask,completed:OperationsWorkflowItem,previous:OperationsWorkflowItem):String {
        check(OperationsWorkflowPolicy.project(current)==completed)
        require(completed.state==OperationsExecutionState.COMPLETED &&
            completed.taskUuid==previous.taskUuid && completed.jobsiteUuid==previous.jobsiteUuid &&
            completed.revision>previous.revision)
        return when(previous.state) {
            OperationsExecutionState.TODO -> WorkflowStatuses.TODO
            OperationsExecutionState.IN_PROGRESS -> WorkflowStatuses.IN_PROGRESS
            else -> error("Stato precedente non annullabile")
        }
    }
}
