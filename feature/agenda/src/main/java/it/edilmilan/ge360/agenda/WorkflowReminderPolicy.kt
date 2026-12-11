package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import java.time.ZoneId

internal data class WorkflowAlert(val id:String,val title:String,val at:Long)
internal object WorkflowReminderPolicy {
    const val WINDOW=7L*24*60*60*1000
    fun candidates(items:List<OperationsWorkflowItem>,now:Long,claimed:Map<String,Long>,zone:ZoneId=ZoneId.systemDefault()):List<WorkflowAlert> =
        items.filter { it.isOpen }.mapNotNull { item ->
            item.details.reminderAt(item.plannedDate,zone)?.let { WorkflowAlert(item.taskUuid,item.title,it) }
        }.filter { it.at>=now-WINDOW && claimed[it.id]!=it.at }.distinctBy { it.id }.sortedBy { it.at }
}
