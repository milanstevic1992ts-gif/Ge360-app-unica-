package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsPlanningState
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import java.time.LocalDate

/** No new task owner. Only the canonical workflow UUID is used for commands. */
internal data class OperationsBoardSite(val id: String, val label: String)
internal data class OperationsBoardRow(val site: OperationsBoardSite, val task: OperationsWorkflowItem,
    val impediment: String? = null, val technicalCheck: Boolean = false)
internal data class OperationsBoardGroup(val site: OperationsBoardSite, val rows: List<OperationsBoardRow>)
internal data class OperationsBoardSnapshot(
    val day: LocalDate,
    val groups: List<OperationsBoardGroup>,
    val completedToday: List<OperationsBoardRow>,
    val todayCount: Int,
    val overdueCount: Int,
    val unplannedCount: Int,
    val futureCount: Int,
    val plannedTodayDone: Int,
    val plannedTodayTotal: Int,
    val warnings: List<String>,
    val futureRows:List<OperationsBoardRow> = emptyList()
) {
    val visibleKeys: Set<String> get() = groups.flatMap { it.rows }
        .map { "job-task:" + it.task.taskUuid }.toSet()
}

internal object OperationsTodayPolicy {
    fun build(day: LocalDate, rows: List<OperationsBoardRow>,
              completedTodayIds: Set<String>, warnings: List<String> = emptyList()): OperationsBoardSnapshot {
        require(rows.all { it.site.id == it.task.jobsiteUuid })
        require(rows.map { it.task.taskUuid }.distinct().size == rows.size)
        val open = rows.filter { it.task.isOpen }
        val visible = open.filter { it.task.planning(day) != OperationsPlanningState.FUTURE }
        val rank = compareBy<OperationsBoardRow> {
            when (it.task.planning(day)) {
                OperationsPlanningState.OVERDUE -> 0
                OperationsPlanningState.TODAY -> 1
                OperationsPlanningState.UNPLANNED -> 2
                OperationsPlanningState.FUTURE -> 3
            }
        }.thenByDescending { listOf("LOW","NORMAL","HIGH","URGENT").indexOf(it.task.details.priority) }.thenBy { it.impediment != null }.thenByDescending { it.task.state == OperationsExecutionState.BLOCKED }
            .thenBy { it.task.plannedDate }.thenBy { it.task.details.startMinute ?: Int.MAX_VALUE }.thenBy { it.task.taskUuid }
        val groups = visible.groupBy { it.site }.map { (site, items) ->
            OperationsBoardGroup(site, items.sortedWith(rank))
        }.sortedWith(compareBy<OperationsBoardGroup> { rankKey(it.rows.first().task, day) }
            .thenBy { it.site.label }.thenBy { it.site.id })
        val planned = rows.filter { it.task.occursOn(day) &&
            it.task.state != OperationsExecutionState.NOT_NEEDED }
        return OperationsBoardSnapshot(day, groups,
            rows.filter { it.task.state == OperationsExecutionState.COMPLETED &&
                it.task.taskUuid in completedTodayIds }.sortedByDescending { it.task.revision },
            open.count { it.task.planning(day) == OperationsPlanningState.TODAY },
            open.count { it.task.planning(day) == OperationsPlanningState.OVERDUE },
            open.count { it.task.planning(day) == OperationsPlanningState.UNPLANNED },
            open.count { it.task.planning(day) == OperationsPlanningState.FUTURE },
            planned.count { it.task.state == OperationsExecutionState.COMPLETED },
            planned.size, warnings,open.filter { it.task.planning(day)==OperationsPlanningState.FUTURE }.sortedWith(rank))
    }

    private fun rankKey(task: OperationsWorkflowItem, day: LocalDate) = when (task.planning(day)) {
        OperationsPlanningState.OVERDUE -> 0
        OperationsPlanningState.TODAY -> 1
        OperationsPlanningState.UNPLANNED -> 2
        OperationsPlanningState.FUTURE -> 3
    }

    fun canToggle(task: OperationsWorkflowItem) = task.state in setOf(
        OperationsExecutionState.TODO, OperationsExecutionState.IN_PROGRESS, OperationsExecutionState.COMPLETED)
}
