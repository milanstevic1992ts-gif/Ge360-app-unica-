package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.WorkflowEvent
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.giornata.PersonnelAssignment
import it.edilmilan.ge360.giornata.WorkSession
import java.time.LocalDate

internal data class DailyOperationsEvents(val completed:List<WorkflowEvent>,val rescheduled:List<WorkflowEvent>,
    val otherStatus:List<WorkflowEvent>)
internal data class ReportPerson(val key:String,val name:String,val planned:Long,val closed:Long,val running:Int)
internal object DailyReportPolicy {
    fun events(site:String,from:Long,until:Long,rows:List<WorkflowEvent>):DailyOperationsEvents {
        require(site.isNotBlank() && from<until)
        val day=rows.filter{it.jobsiteId==site && it.createdAt>=from && it.createdAt<until}
            .sortedWith(compareBy<WorkflowEvent>{it.createdAt}.thenBy{it.id})
        val final=day.filter{it.entityId.isNotBlank() && it.eventType in setOf("TASK_STATUS","TASK_DELETE")}
            .groupBy{it.entityId}.values.map{it.last()}
        return DailyOperationsEvents(final.filter{it.eventType=="TASK_STATUS" && it.detail==WorkflowStatuses.DONE},
            day.filter{it.eventType=="OPERATIONS_RESCHEDULE"},
            final.filter{it.eventType!="TASK_STATUS" || it.detail!=WorkflowStatuses.DONE})
    }
    /** Sessions are attributed by the canonical stored work_date, never guessed
     * from the current plan; open sessions are counts, not final minutes. */
    fun people(site:String,date:LocalDate,assignments:List<PersonnelAssignment>,sessions:List<WorkSession>):List<ReportPerson> {
        val plans=assignments.filter{it.jobsiteId==site && it.workDate==date.toString() &&
            it.status!=PersonnelAssignment.STATUS_CANCELLED}
        val actual=sessions.filter{it.jobsiteId==site && it.workDate==date.toString()}
        fun key(id:String,name:String)=if(id.isNotBlank()) "id:"+id else "legacy:"+name.trim()
        val byPlan=plans.groupBy{key(it.personnelId,it.personnelName)}
        val byActual=actual.groupBy{key(it.personnelId,it.collaborator)}
        return (byPlan.keys+byActual.keys).map{ id ->
            val p=byPlan[id].orEmpty();val s=byActual[id].orEmpty()
            ReportPerson(id,s.firstOrNull()?.collaborator ?: p.first().personnelName,
                p.sumOf{it.plannedMinutes.toLong()},s.filter{!it.isRunning()}.sumOf{it.durationMinutes()},
                s.count{it.isRunning()})
        }.sortedWith(compareBy<ReportPerson>{it.name}.thenBy{it.key})
    }
    fun hours(minutes:Long)= (minutes/60).toString()+" h "+(minutes%60).toString().padStart(2,'0')+" min"
    fun rescheduleLabel(event:WorkflowEvent):String =
        event.title+" · "+event.detail+if(!event.detail.contains(" · ")) " · motivo non registrato" else ""
}
