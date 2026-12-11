package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class OperationsPlanningPolicyTest {
    private val today = LocalDate.of(2026,12,11)
    private fun row(id: String, date: LocalDate?, site: String = "a", owner: String = "Milan",
                    state: OperationsExecutionState = OperationsExecutionState.TODO) =
        PlanningRow(site, OperationsWorkflowItem(id,site,id,state,date,owner,1L))

    @Test fun calendarPeriodsUseMondayAndMonthBoundaries() {
        assertEquals(today to today.plusDays(1), OperationsPlanningPolicy.bounds(OperationsPeriod.DAY,today))
        assertEquals(LocalDate.of(2026,12,7) to LocalDate.of(2026,12,14),
            OperationsPlanningPolicy.bounds(OperationsPeriod.WEEK,today))
        assertEquals(LocalDate.of(2026,12,1) to LocalDate.of(2027,1,1),
            OperationsPlanningPolicy.bounds(OperationsPeriod.MONTH,today))
    }

    @Test fun backlogAndOverdueAreSeparateWithoutDuplicateRows() {
        val rows=listOf(row("today",today),row("week",today.minusDays(1)),row("old",today.minusWeeks(2)),
            row("undated",null),row("future",today.plusWeeks(1)),row("done",today.minusWeeks(2),state=OperationsExecutionState.COMPLETED))
        val result=OperationsPlanningPolicy.select(rows,OperationsPeriod.WEEK,today,null,today,null,null)
        assertEquals(listOf("week","today"),result.dated.map{it.item.taskUuid})
        assertEquals(listOf("old"),result.overdue.map{it.item.taskUuid})
        assertEquals(listOf("undated"),result.undated.map{it.item.taskUuid})
    }

    @Test fun siteOwnerAndSelectedDayFiltersDoNotLeakOtherRows() {
        val rows=listOf(row("a",today),row("b",today,site="b"),row("c",today,owner="Emi"),
            row("d",today.plusDays(1)),row("e",today,state=OperationsExecutionState.NOT_NEEDED),
            row("done",today,state=OperationsExecutionState.COMPLETED))
        val result=OperationsPlanningPolicy.select(rows,OperationsPeriod.MONTH,today,today,today,"a","Milan")
        assertEquals(listOf("a","done"),result.dated.map{it.item.taskUuid})
        assertTrue(result.overdue.isEmpty())
        assertTrue(result.undated.isEmpty())
    }
}
