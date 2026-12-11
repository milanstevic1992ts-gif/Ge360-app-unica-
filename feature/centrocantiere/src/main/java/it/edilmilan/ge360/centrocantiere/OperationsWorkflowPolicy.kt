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
    val categoryLabel: String? = null
) {
    fun planning(today: LocalDate): OperationsPlanningState = when {
        plannedDate == null -> OperationsPlanningState.UNPLANNED
        plannedDate < today -> OperationsPlanningState.OVERDUE
        plannedDate == today -> OperationsPlanningState.TODAY
        else -> OperationsPlanningState.FUTURE
    }

    val isOpen: Boolean get() = state != OperationsExecutionState.COMPLETED &&
        state != OperationsExecutionState.NOT_NEEDED
}

enum class OperationsExecutionState { TODO, IN_PROGRESS, BLOCKED, COMPLETED, NOT_NEEDED }
enum class OperationsPlanningState { UNPLANNED, OVERDUE, TODAY, FUTURE }

object OperationsWorkflowPolicy {
    private const val HOME_REMINDER_PREFIX = "dashboard-reminder:"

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
        // Only a date explicitly stored by the existing Home reminder contract
        // is projected. Theoretical dependency forecasts are not appointments.
        val plannedDate = if (task.templateId.startsWith(HOME_REMINDER_PREFIX)) {
            val raw = task.templateId.removePrefix(HOME_REMINDER_PREFIX)
            if (raw == "persistent") null else LocalDate.parse(raw)
        } else null
        return OperationsWorkflowItem(task.ge360Id, task.jobsiteId, task.title,
            state, plannedDate, task.owner, task.updatedAt, QuickCapturePolicy.category(task)?.label)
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
