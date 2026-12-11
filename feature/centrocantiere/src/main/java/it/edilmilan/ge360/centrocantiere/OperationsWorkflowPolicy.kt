package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate

/** Read model only: workflow UUID remains the identity, not a copied task. */
data class OperationsWorkflowItem(
    val taskUuid: String,
    val jobsiteUuid: String,
    val title: String,
    val state: OperationsExecutionState,
    val plannedDate: LocalDate?,
    val ownerLabel: String,
    val revision: Long,
    val categoryLabel: String? = null,
    val originalPlannedDate: LocalDate? = plannedDate,
    val plannedEndDate: LocalDate? = null,
    val details: QuickTaskDetails = QuickTaskDetails()
) {
    fun planning(today: LocalDate): OperationsPlanningState = when {
        plannedDate == null -> OperationsPlanningState.UNPLANNED
        (plannedEndDate ?: plannedDate) < today -> OperationsPlanningState.OVERDUE
        plannedDate <= today -> OperationsPlanningState.TODAY
        else -> OperationsPlanningState.FUTURE
    }

    fun occursOn(day: LocalDate): Boolean = plannedDate?.let { day >= it && day <= (plannedEndDate ?: it) } == true

    val isOpen: Boolean get() = state != OperationsExecutionState.COMPLETED &&
        state != OperationsExecutionState.NOT_NEEDED
}

enum class OperationsExecutionState { TODO, IN_PROGRESS, BLOCKED, COMPLETED, NOT_NEEDED }
enum class OperationsPlanningState { UNPLANNED, OVERDUE, TODAY, FUTURE }

object OperationsWorkflowPolicy {

    fun project(task: WorkflowTask): OperationsWorkflowItem {
        require(task.ge360Id.isNotBlank() && task.jobsiteId.isNotBlank())
        val state = when (task.status) {
            WorkflowStatuses.TODO -> OperationsExecutionState.TODO
            WorkflowStatuses.IN_PROGRESS -> OperationsExecutionState.IN_PROGRESS
            WorkflowStatuses.BLOCKED -> OperationsExecutionState.BLOCKED
            WorkflowStatuses.DONE -> OperationsExecutionState.COMPLETED
            WorkflowStatuses.NOT_NEEDED -> OperationsExecutionState.NOT_NEEDED
            else -> error("Stato lavorazione non riconosciuto: verificare la fonte")
        }
        val plannedDate = OperationsSchedulePolicy.currentDate(task)
        return OperationsWorkflowItem(task.ge360Id, task.jobsiteId, task.title,
            state, plannedDate, task.owner, task.updatedAt, QuickCapturePolicy.category(task)?.label,
            OperationsSchedulePolicy.originalDate(task), OperationsSchedulePolicy.endDate(task),
            QuickTaskDetails.decode(task.operationsDetails).also { it.validate(plannedDate) })
    }

    /** Reject stale, cross-site, or ambiguous commands. A checkbox never resolves
     * blocked work or overrides a not-needed decision. Reopening is explicit. */
    fun completionTarget(current: WorkflowTask, expected: OperationsWorkflowItem, done: Boolean): String {
        check(project(current) == expected) { "Attività cambiata: aggiorna la schermata" }
        return when (expected.state) {
            OperationsExecutionState.TODO, OperationsExecutionState.IN_PROGRESS ->
                if (done) WorkflowStatuses.DONE else current.status
            OperationsExecutionState.COMPLETED ->
                if (done) WorkflowStatuses.DONE else WorkflowStatuses.TODO
            OperationsExecutionState.BLOCKED, OperationsExecutionState.NOT_NEEDED ->
                error("Modifica lo stato originale prima di usare la spunta")
        }
    }
}
