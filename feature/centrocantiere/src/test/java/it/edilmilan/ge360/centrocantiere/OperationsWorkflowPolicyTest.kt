package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class OperationsWorkflowPolicyTest {
    private val today = LocalDate.of(2026, 12, 11)
    private fun task(status: String = WorkflowStatuses.TODO, template: String = "") =
        WorkflowTask(ge360Id = "task-1", jobsiteId = "site-1", title = "Portare via i ruderi",
            status = status, templateId = template, updatedAt = 123L)

    @Test fun planningAndExecutionAreIndependent() {
        val row = OperationsWorkflowPolicy.project(task(WorkflowStatuses.IN_PROGRESS,
            "dashboard-reminder:2026-12-10"))
        assertEquals(OperationsExecutionState.IN_PROGRESS, row.state)
        assertEquals(OperationsPlanningState.OVERDUE, row.planning(today))
        assertTrue(row.isOpen)
        assertEquals(OperationsPlanningState.UNPLANNED,
            OperationsWorkflowPolicy.project(task(template = "bathroom")).planning(today))
        assertEquals(OperationsPlanningState.TODAY, row.copy(plannedDate = today).planning(today))
        assertEquals(OperationsPlanningState.FUTURE, row.copy(plannedDate = today.plusDays(1)).planning(today))
    }

    @Test fun completionAndExplicitReopeningRetainIdentity() {
        val initial = task()
        val row = OperationsWorkflowPolicy.project(initial)
        assertEquals(WorkflowStatuses.DONE, OperationsWorkflowPolicy.completionTarget(initial, row, true))
        val closed = initial.copy(status = WorkflowStatuses.DONE)
        val completed = OperationsWorkflowPolicy.project(closed)
        assertFalse(completed.isOpen)
        assertEquals(row.taskUuid, completed.taskUuid)
        assertEquals(WorkflowStatuses.TODO, OperationsWorkflowPolicy.completionTarget(closed, completed, false))
        assertEquals(WorkflowStatuses.DONE, OperationsWorkflowPolicy.completionTarget(closed, completed, true))
    }

    @Test fun staleOrWrongScopeCommandsFailClosed() {
        val initial = task()
        val row = OperationsWorkflowPolicy.project(initial)
        listOf(initial.copy(updatedAt = 124L), initial.copy(jobsiteId = "other"),
            initial.copy(ge360Id = "other"), initial.copy(status = WorkflowStatuses.DONE),
            initial.copy(title = "Other")).forEach {
            assertTrue(runCatching { OperationsWorkflowPolicy.completionTarget(it, row, true) }.isFailure)
        }
    }

    @Test fun blockedAndExcludedAreNotSilentlyCompleted() {
        listOf(WorkflowStatuses.BLOCKED, WorkflowStatuses.NOT_NEEDED).forEach { state ->
            val t = task(state)
            val row = OperationsWorkflowPolicy.project(t)
            assertTrue(runCatching { OperationsWorkflowPolicy.completionTarget(t, row, true) }.isFailure)
        }
    }

    @Test fun persistentLegacyReminderRemainsVisibleAndCompletable() {
        val legacy = task(template = "dashboard-reminder:persistent")
        val item = OperationsWorkflowPolicy.project(legacy)
        assertNull(item.plannedDate)
        assertEquals(OperationsPlanningState.UNPLANNED, item.planning(today))
        assertTrue(item.isOpen)
        assertEquals(WorkflowStatuses.DONE, OperationsWorkflowPolicy.completionTarget(legacy, item, true))
    }

    @Test fun invalidLegacyDateOrUnknownStatusFailsClosed() {
        assertTrue(runCatching { OperationsWorkflowPolicy.project(task(template = "dashboard-reminder:bad")) }.isFailure)
        assertTrue(runCatching { OperationsWorkflowPolicy.project(task(status = "UNKNOWN")) }.isFailure)
    }
}
