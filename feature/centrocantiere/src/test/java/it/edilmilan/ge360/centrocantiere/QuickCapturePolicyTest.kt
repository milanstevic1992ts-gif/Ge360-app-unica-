package it.edilmilan.ge360.centrocantiere

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class QuickCapturePolicyTest {
    private val id = "c3029691-961e-4e8e-9ac9-f027201c7e15"
    private val today = LocalDate.of(2026, 12, 11)
    private fun request() = QuickCaptureRequest(id, "site-a", "  Portare   ruderi  ", today,
        OperationsCategory.WASTE, "  FIR  ")

    @Test fun compatibleWithBoardAndLegacyDateContract() {
        val task = QuickCapturePolicy.candidate(request(), "site-a", "Bagno")
        assertEquals("Portare ruderi", task.title)
        assertEquals("FIR", task.detail)
        assertEquals(today, OperationsWorkflowPolicy.project(task).plannedDate)
        assertEquals(OperationsCategory.WASTE, QuickCapturePolicy.category(task))
        assertEquals(WorkflowStatuses.TODO, task.status)
        assertEquals("", task.workPackId)
        assertEquals("", task.owner)
    }

    @Test fun generalAndUndatedAreExplicit() {
        val scope = QuickCapturePolicy.GENERAL_SCOPE
        val task = QuickCapturePolicy.candidate(request().copy(siteUuid = scope, date = null), scope, "Generale")
        assertEquals(scope, task.jobsiteId)
        assertEquals("dashboard-reminder:persistent", task.templateId)
        assertNull(OperationsWorkflowPolicy.project(task).plannedDate)
    }

    @Test fun badScopeBlankTitleAndInvalidIdRejected() {
        assertTrue(runCatching { QuickCapturePolicy.candidate(request(), "other", "") }.isFailure)
        assertTrue(runCatching { QuickCapturePolicy.candidate(request().copy(title = " "), "site-a", "") }.isFailure)
        assertTrue(runCatching { QuickCapturePolicy.candidate(request().copy(requestUuid = "x"), "site-a", "") }.isFailure)
        assertTrue(runCatching { QuickCapturePolicy.candidate(request().copy(title = "a".repeat(181)), "site-a", "") }.isFailure)
    }

    @Test fun retryCannotOverwriteDifferentPayload() {
        val task = QuickCapturePolicy.candidate(request(), "site-a", "")
        assertTrue(QuickCapturePolicy.sameRequest(task.copy(status = WorkflowStatuses.DONE), task))
        assertFalse(QuickCapturePolicy.sameRequest(task.copy(title = "Other"), task))
        assertFalse(QuickCapturePolicy.sameRequest(task.copy(phase = "Other"), task))
        assertFalse(QuickCapturePolicy.sameRequest(task.copy(jobsiteId = "other"), task))
    }

    @Test fun suggestionsStayInScopeAndPreferFrequency() {
        val items = listOf(WorkflowTask(jobsiteId="site-a", title="Colla", updatedAt=1),
            WorkflowTask(jobsiteId="site-a", title="colla", updatedAt=2),
            WorkflowTask(jobsiteId="site-a", title="Laser", updatedAt=3),
            WorkflowTask(jobsiteId="other", title="Privato"),
            WorkflowTask(jobsiteId="site-a", title="Escluso", status=WorkflowStatuses.NOT_NEEDED))
        assertEquals(listOf("colla", "Laser"), QuickCapturePolicy.suggestions(items, "site-a"))
    }
}
