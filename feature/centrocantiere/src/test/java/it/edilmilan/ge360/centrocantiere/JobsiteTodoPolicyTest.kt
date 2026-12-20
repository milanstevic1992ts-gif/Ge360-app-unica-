package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class JobsiteTodoPolicyTest {
    private val today = LocalDate.of(2026, 12, 18)

    private fun task(id: String, phase: String, due: String?, status: String = WorkflowStatuses.TODO) =
        WorkflowTask(ge360Id = id, phase = phase, title = id, operationsDate = due, status = status)

    @Test fun dueLabelsAreReadable() {
        assertEquals("Oggi", JobsiteTodoPolicy.dueLabel(task("a", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-18"), today))
        assertEquals("Domani", JobsiteTodoPolicy.dueLabel(task("a", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-19"), today))
        assertTrue(JobsiteTodoPolicy.dueLabel(task("a", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-10"), today).startsWith("Scaduta"))
        assertEquals("Nessuna scadenza", JobsiteTodoPolicy.dueLabel(task("a", JobsiteTodoPolicy.PHASE_PAPER, null), today))
    }

    @Test fun urgentOnlyWhenOpenAndDueByTomorrow() {
        assertTrue(JobsiteTodoPolicy.urgent(task("a", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-19"), today))
        assertFalse(JobsiteTodoPolicy.urgent(task("b", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-20"), today))
        assertFalse(JobsiteTodoPolicy.urgent(task("c", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-17", WorkflowStatuses.DONE), today))
    }

    @Test fun onlyTodoPhasesAreListedOpenFirstByDate() {
        val rows = listOf(
            task("late", JobsiteTodoPolicy.PHASE_PRACTICAL, "2026-12-30"),
            task("soon", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-19"),
            task("nodate", JobsiteTodoPolicy.PHASE_PAPER, null),
            task("closed", JobsiteTodoPolicy.PHASE_PAPER, "2026-12-18", WorkflowStatuses.DONE),
            task("work", "Lavorazioni", "2026-12-18")
        )
        assertEquals(listOf("soon", "late", "nodate"), JobsiteTodoPolicy.visible(rows, JobsiteTodoPolicy.FILTER_OPEN).map { it.ge360Id })
        assertEquals(listOf("closed"), JobsiteTodoPolicy.visible(rows, JobsiteTodoPolicy.FILTER_DONE).map { it.ge360Id })
        assertEquals(JobsiteTodoPolicy.Badges(urgent = 1, open = 3), JobsiteTodoPolicy.badges(rows, today))
    }
}
