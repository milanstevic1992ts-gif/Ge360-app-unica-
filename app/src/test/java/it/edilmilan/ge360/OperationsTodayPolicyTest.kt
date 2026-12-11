package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OperationsTodayPolicyTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val site = OperationsBoardSite("site-a", "Via Giulia")
    private fun row(id: String, day: LocalDate? = null,
                    state: OperationsExecutionState = OperationsExecutionState.TODO,
                    scope: OperationsBoardSite = site) = OperationsBoardRow(scope,
        OperationsWorkflowItem(id, scope.id, "Stesso titolo", state, day, "", 1L))

    @Test fun distinguishesPlanningAndPreservesUuid() {
        val snapshot = OperationsTodayPolicy.build(today, listOf(
            row("a", today), row("b", today.minusDays(1)), row("c"),
            row("d", today.plusDays(1))), emptySet())
        assertEquals(listOf("b", "a", "c"), snapshot.groups.single().rows.map { it.task.taskUuid })
        assertEquals(1, snapshot.todayCount)
        assertEquals(1, snapshot.overdueCount)
        assertEquals(1, snapshot.unplannedCount)
        assertEquals(1, snapshot.futureCount)
        assertEquals(setOf("job-task:a", "job-task:b", "job-task:c"), snapshot.visibleKeys)
    }

    @Test fun completedTodayRequiresRecordedHistoryNotUpdatedAt() {
        val done = OperationsExecutionState.COMPLETED
        val snapshot = OperationsTodayPolicy.build(today, listOf(row("a", today, done),
            row("b", today, done), row("c", today),
            row("d", today, OperationsExecutionState.NOT_NEEDED)), setOf("a", "c"))
        assertEquals(listOf("a"), snapshot.completedToday.map { it.task.taskUuid })
        assertEquals(listOf("c"), snapshot.groups.single().rows.map { it.task.taskUuid })
        assertEquals(2, snapshot.plannedTodayDone)
        assertEquals(3, snapshot.plannedTodayTotal)
    }

    @Test fun blockedIsVisibleButNotToggleableAndWarningsSurvive() {
        val blocked = row("a", today, OperationsExecutionState.BLOCKED)
        val snapshot = OperationsTodayPolicy.build(today, listOf(blocked), emptySet(), listOf("errore"))
        assertFalse(OperationsTodayPolicy.canToggle(blocked.task))
        assertEquals(1, snapshot.todayCount)
        assertEquals(listOf("errore"), snapshot.warnings)
    }

    @Test fun groupsByScopeNotByTitleAndRejectsDuplicateIdentity() {
        val other = OperationsBoardSite("site-b", site.label)
        val a = row("a", today)
        val b = row("b", today, scope = other)
        assertEquals(2, OperationsTodayPolicy.build(today, listOf(a,b), emptySet()).groups.size)
        assertTrue(runCatching { OperationsTodayPolicy.build(today, listOf(a,a), emptySet()) }.isFailure)
        assertTrue(runCatching { OperationsTodayPolicy.build(today, listOf(a.copy(site=other)), emptySet()) }.isFailure)
    }
}
