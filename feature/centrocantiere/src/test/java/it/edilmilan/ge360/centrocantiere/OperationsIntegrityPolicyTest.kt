package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.*
import org.junit.Test

class OperationsIntegrityPolicyTest {
    private val task=WorkflowTask(id=3,ge360Id="task",jobsiteId="site",title="Rasare",createdAt=1,updatedAt=10,
        operationsDate="2026-12-11",operationsOriginalDate="2026-12-10")
    @Test fun legacyOmissionDoesNotEraseDatesOrBumpRevision(){
        val legacy=task.copy(id=0,operationsDate=null,operationsOriginalDate=null)
        assertSame(task,OperationsIntegrityPolicy.mergeTask(task,legacy))
    }
    @Test fun explicitUnscheduledSurvivesNewerImport(){
        val next=OperationsIntegrityPolicy.mergeTask(task,task.copy(id=0,operationsDate="",updatedAt=11))
        assertEquals("",next.operationsDate);assertEquals("2026-12-10",next.operationsOriginalDate);assertEquals(11L,next.updatedAt)
        assertNull(OperationsSchedulePolicy.currentDate(next))
    }
    @Test fun staleOrEqualDivergenceAndScopeConflictRejected(){
        assertTrue(runCatching{OperationsIntegrityPolicy.mergeTask(task,task.copy(title="altro",updatedAt=9))}.isFailure)
        assertTrue(runCatching{OperationsIntegrityPolicy.mergeTask(task,task.copy(title="altro"))}.isFailure)
        assertTrue(runCatching{OperationsIntegrityPolicy.mergeTask(task,task.copy(jobsiteId="other",updatedAt=11))}.isFailure)
        assertTrue(runCatching{OperationsIntegrityPolicy.mergeTask(task,task.copy(operationsOriginalDate="",updatedAt=11))}.isFailure)
    }
    @Test fun invalidDatesRejected(){
        assertTrue(runCatching{OperationsIntegrityPolicy.validateImported(task.copy(operationsDate="bad"))}.isFailure)
    }
    @Test fun predecessorCannotBeDeleted(){
        val plan=WorkflowTaskPlan("next","site",1,listOf("task"))
        assertTrue(runCatching{OperationsIntegrityPolicy.requireDelete(task,listOf(plan))}.isFailure)
        OperationsIntegrityPolicy.requireDelete(task,emptyList())
    }

    @Test fun legacyOmissionPreservesSpanAndRejectsAmbiguousMove(){
        val range=task.copy(operationsEndDate="2026-12-14")
        val merged=OperationsIntegrityPolicy.mergeTask(range,range.copy(id=0,operationsEndDate=null,title="Rasare bagno",updatedAt=11))
        assertEquals("2026-12-14",merged.operationsEndDate)
        assertTrue(runCatching{OperationsIntegrityPolicy.mergeTask(range,range.copy(id=0,operationsEndDate=null,operationsDate="2026-12-12",updatedAt=11))}.isFailure)
        val cleared=OperationsIntegrityPolicy.mergeTask(range,range.copy(id=0,operationsEndDate="",updatedAt=11))
        assertEquals("",cleared.operationsEndDate)
    }

    @Test fun invalidEndBeforeStartIsRejected(){
        assertTrue(runCatching{OperationsIntegrityPolicy.validateImported(task.copy(operationsEndDate="2026-12-09"))}.isFailure)
        assertTrue(runCatching{OperationsIntegrityPolicy.validateImported(task.copy(operationsDate="",operationsEndDate="2026-12-14"))}.isFailure)
    }
}
