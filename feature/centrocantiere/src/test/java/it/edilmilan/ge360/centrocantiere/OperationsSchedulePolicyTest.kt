package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class OperationsSchedulePolicyTest {
    private val today = LocalDate.of(2026, 12, 11)
    private fun task(template: String = "bathroom") = WorkflowTask(ge360Id = "task", jobsiteId = "site",
        title = "Rasare parete", templateId = template, updatedAt = 1L)

    @Test fun rescheduleKeepsTemplateAndInitialDate() {
        val old = task("dashboard-reminder:2026-12-10")
        val first = OperationsSchedulePolicy.rescheduled(old, OperationsWorkflowPolicy.project(old), today)
        assertEquals(old.templateId, first.templateId)
        assertEquals(today, OperationsSchedulePolicy.currentDate(first))
        assertEquals(today.minusDays(1), OperationsSchedulePolicy.originalDate(first))
        val next = OperationsSchedulePolicy.rescheduled(first, OperationsWorkflowPolicy.project(first), today.plusDays(2))
        assertEquals(today.plusDays(2), OperationsSchedulePolicy.currentDate(next))
        assertEquals(today.minusDays(1), OperationsSchedulePolicy.originalDate(next))
    }

    @Test fun clearDateNeverFallsBackToLegacyToken() {
        val old = task("dashboard-reminder:2026-12-10")
        val changed = OperationsSchedulePolicy.rescheduled(old, OperationsWorkflowPolicy.project(old), null)
        assertEquals("", changed.operationsDate)
        assertNull(OperationsWorkflowPolicy.project(changed).plannedDate)
        assertEquals(today.minusDays(1), OperationsSchedulePolicy.originalDate(changed))
    }

    @Test fun templateTaskCanBeScheduledWithoutChangingIdentity() {
        val old = task()
        val changed = OperationsSchedulePolicy.rescheduled(old, OperationsWorkflowPolicy.project(old), today)
        assertEquals("bathroom", changed.templateId)
        assertEquals(old.ge360Id, changed.ge360Id)
        assertEquals(old.status, changed.status)
        assertEquals("", changed.operationsOriginalDate)
        assertNull(OperationsSchedulePolicy.originalDate(changed))
    }

    @Test fun staleAndClosedCommandsRejected() {
        val old = task()
        val expected = OperationsWorkflowPolicy.project(old)
        assertTrue(runCatching { OperationsSchedulePolicy.rescheduled(old.copy(updatedAt=2L), expected, today) }.isFailure)
        val closed = old.copy(status=WorkflowStatuses.DONE)
        assertTrue(runCatching { OperationsSchedulePolicy.rescheduled(closed, OperationsWorkflowPolicy.project(closed), today) }.isFailure)
        val blocked = old.copy(status=WorkflowStatuses.BLOCKED)
        assertEquals(WorkflowStatuses.BLOCKED, OperationsSchedulePolicy.rescheduled(blocked,
            OperationsWorkflowPolicy.project(blocked), today).status)
    }

    @Test fun noOpDoesNotCreateScheduleChange() {
        val old = task("dashboard-reminder:persistent")
        assertSame(old, OperationsSchedulePolicy.rescheduled(old, OperationsWorkflowPolicy.project(old), null))
    }

    @Test fun multiDayMoveAndClearPreserveIdentityAndOriginalDate() {
        val old=task().copy(operationsDate="2026-12-11",operationsOriginalDate="2026-12-11",operationsEndDate="2026-12-13")
        val moved=OperationsSchedulePolicy.rescheduled(old,OperationsWorkflowPolicy.project(old),today.plusDays(2))
        assertEquals("2026-12-15",moved.operationsEndDate)
        assertEquals(old.ge360Id,moved.ge360Id)
        assertEquals(old.operationsOriginalDate,moved.operationsOriginalDate)
        val cleared=OperationsSchedulePolicy.rescheduled(moved,OperationsWorkflowPolicy.project(moved),null)
        assertEquals("",cleared.operationsDate)
        assertEquals("",cleared.operationsEndDate)
        assertNull(OperationsSchedulePolicy.endDate(cleared))
    }
}
