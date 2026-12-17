package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DashboardOperationsPolicyTest {
    private val today=LocalDate.of(2026,12,11)
    private val person="a3029691-961e-4e8e-9ac9-f027201c7e15"
    private val site=OperationsBoardSite("a","Via Giulia")
    private fun row(id:String,date:LocalDate?,state:OperationsExecutionState=OperationsExecutionState.TODO,priority:String="NORMAL",scope:OperationsBoardSite=site)=
        OperationsBoardRow(scope,OperationsWorkflowItem(id,scope.id,id,state,date,"",1L,details=QuickTaskDetails(personnelIds=listOf(person),priority=priority)))
    @Test fun filtersDoNotAlterGlobalCountsOrAgendaIdentity() {
        val board=OperationsTodayPolicy.build(today,listOf(row("today",today),row("late",today.minusDays(1)),row("future",today.plusDays(1)),row("done",today,OperationsExecutionState.COMPLETED)),setOf("done"))
        assertEquals(listOf("today"),DashboardOperationsPolicy.rows(board,BoardFilter.TODAY).map { it.task.taskUuid })
        assertEquals(listOf("future"),DashboardOperationsPolicy.rows(board,BoardFilter.FUTURE).map { it.task.taskUuid })
        assertEquals(listOf("done"),DashboardOperationsPolicy.rows(board,BoardFilter.DONE).map { it.task.taskUuid })
        assertEquals(setOf("job-task:today","job-task:late"),board.visibleKeys)
        assertEquals(2,board.plannedTodayTotal);assertEquals(1,board.plannedTodayDone)
    }
    @Test fun attentionAndUuidFilters() {
        val other=OperationsBoardSite("b",site.label)
        val a=row("a",today,priority="URGENT")
        val b=row("b",today,scope=other).copy(technicalCheck=true)
        val board=OperationsTodayPolicy.build(today,listOf(a,b),emptySet())
        assertEquals(2,DashboardOperationsPolicy.count(board,BoardFilter.ATTENTION))
        assertEquals(listOf(a),DashboardOperationsPolicy.rows(board,BoardFilter.ATTENTION,"a",person))
        assertTrue(DashboardOperationsPolicy.rows(board,BoardFilter.ATTENTION,null,"wrong").isEmpty())
        assertFalse(DashboardOperationsPolicy.canPostpone(b))
        assertEquals(listOf("Dipendente non verificato"),DashboardOperationsPolicy.labels(a,emptyMap()))
    }
    @Test fun chronologicalWithinSamePriorityAndDate() {
        val a=row("a",today).let { it.copy(task=it.task.copy(details=it.task.details.copy(startMinute=600))) }
        val b=row("b",today).let { it.copy(task=it.task.copy(details=it.task.details.copy(startMinute=480))) }
        assertEquals(listOf("b","a"),OperationsTodayPolicy.build(today,listOf(a,b),emptySet()).groups.single().rows.map { it.task.taskUuid })
    }
    @Test fun pagesRemainBoundedAndReachAllRows() {
        val rows=(0 until 103).toList()
        val pages=(0..25).flatMap { DashboardOperationsPolicy.page(rows,it,4).items }
        assertEquals(rows,pages)
        assertEquals(3,DashboardOperationsPolicy.page(rows,999,4).items.size)
        assertEquals(0,DashboardOperationsPolicy.page(emptyList<Int>(),99,4).index)
    }
    @Test fun tomorrowNeverMovesFutureTasksEarlier() {
        assertTrue(DashboardOperationsPolicy.canPostponeTomorrow(row("a",today),today))
        assertTrue(DashboardOperationsPolicy.canPostponeTomorrow(row("b",null),today))
        assertFalse(DashboardOperationsPolicy.canPostponeTomorrow(row("c",today.plusDays(3)),today))
        assertFalse(DashboardOperationsPolicy.canPostponeTomorrow(row("d",today,OperationsExecutionState.BLOCKED),today))
    }
    @Test fun indexMatchesCountsAndFiltersWithLargeSnapshot() {
        val rows=(0 until 2000).map { row("id"+it,if(it%2==0) today else today.plusDays(1)) }
        val board=OperationsTodayPolicy.build(today,rows,emptySet())
        val index=DashboardOperationsPolicy.Index(board)
        assertEquals(1000,index.count(BoardFilter.TODAY))
        assertEquals(1000,index.count(BoardFilter.FUTURE))
        assertEquals(1000,index.rows(BoardFilter.TODAY,"a",person).size)
        assertEquals(4,DashboardOperationsPolicy.page(index.rows(BoardFilter.TODAY),0,4).items.size)
    }
    @Test fun overviewIncludesFutureBlocksAndRunningWorkWithoutDuplicatingLateBlocks() {
        val lateBlocked = row("late-blocked", today.minusDays(1), OperationsExecutionState.BLOCKED)
        val futureBlocked = row("future-blocked", today.plusDays(2), OperationsExecutionState.BLOCKED)
        val dependency = row("dependency", today.plusDays(2)).copy(impediment="Materiale mancante")
        val running = row("running", today.plusDays(1), OperationsExecutionState.IN_PROGRESS)
        val complete = row("complete", today.minusDays(1), OperationsExecutionState.COMPLETED)
        val urgent = row("urgent", today, priority="URGENT")
        val board = OperationsTodayPolicy.build(today, listOf(lateBlocked, futureBlocked, dependency, running, complete, urgent), setOf("complete"), listOf("Dati parziali"))
        val index = DashboardOperationsPolicy.Index(board)
        assertEquals(setOf("late-blocked", "future-blocked", "dependency"), index.rows(BoardFilter.ISSUES).map { it.task.taskUuid }.toSet())
        assertEquals(3, index.count(BoardFilter.ISSUES))
        assertEquals(listOf(running), index.rows(BoardFilter.IN_PROGRESS))
        assertEquals(listOf(urgent), index.rows(BoardFilter.TODAY))
        assertTrue(index.rows(BoardFilter.ISSUES, "missing").isEmpty())
        assertEquals(3, index.count(BoardFilter.ISSUES))
        assertEquals(listOf("Dati parziali"), board.warnings)
    }
}
