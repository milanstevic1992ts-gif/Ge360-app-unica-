package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import java.time.LocalDate

/** Civil-time work blocks; a multi-day workflow keeps one canonical task UUID. */
internal data class WorkflowHourBlock(val item:OperationsWorkflowItem,val start:Int,val end:Int) {
    fun visibleAt(hour:Int):Boolean=start/60==hour || (start/60<hour && end>hour*60)
}
internal object WorkflowHourPolicy {
    fun blocks(items:List<OperationsWorkflowItem>,day:LocalDate):List<WorkflowHourBlock> =
        items.filter { it.occursOn(day) && it.details.startMinute!=null }.distinctBy { it.taskUuid }
            .map { val start=it.details.startMinute!!; WorkflowHourBlock(it,start,start+it.details.durationMinutes) }
            .sortedWith(compareBy<WorkflowHourBlock> { it.start }.thenBy { it.item.taskUuid })
}
