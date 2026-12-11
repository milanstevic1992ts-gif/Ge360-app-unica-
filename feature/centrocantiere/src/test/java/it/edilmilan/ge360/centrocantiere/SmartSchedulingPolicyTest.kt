package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SmartSchedulingPolicyTest {
    private val date=LocalDate.of(2026,12,11)
    private val id="c3029691-961e-4e8e-9ac9-f027201c7e15"
    private val person="a3029691-961e-4e8e-9ac9-f027201c7e15"
    private fun task()=QuickCapturePolicy.candidate(QuickCaptureRequest(id,"site","Rasare",date,OperationsCategory.WORK,
        details=QuickTaskDetails(personnelIds=listOf(person),startMinute=480,durationMinutes=120,reminderLead=15)),"site","Bagno")
    @Test fun rescheduleTimeKeepsIdentityAndDuration() {
        val t=task();val item=OperationsWorkflowPolicy.project(t)
        val next=OperationsSchedulePolicy.rescheduled(t,item,date.plusDays(1),startMinute=600)
        assertEquals(id,next.ge360Id);assertEquals(date,OperationsSchedulePolicy.originalDate(next))
        assertEquals(600,OperationsWorkflowPolicy.project(next).details.startMinute)
        assertEquals(120,OperationsWorkflowPolicy.project(next).details.durationMinutes)
        assertTrue(runCatching { SmartSchedulingPolicy.proposed(item,date,1400) }.isFailure)
    }
    @Test fun overlapsUseUuidAndExclusiveEnd() {
        val item=OperationsWorkflowPolicy.project(task())
        val other=item.copy(taskUuid="other",jobsiteUuid="other-site",details=item.details.copy(startMinute=540))
        assertTrue(SmartSchedulingPolicy.conflicts(item,listOf(other)).single().exact)
        assertTrue(SmartSchedulingPolicy.conflicts(item,listOf(other.copy(details=other.details.copy(startMinute=600)))).isEmpty())
        assertFalse(SmartSchedulingPolicy.conflicts(item,listOf(other.copy(details=other.details.withoutTime()))).single().exact)
        assertTrue(SmartSchedulingPolicy.conflicts(item,listOf(other.copy(details=other.details.copy(personnelIds=emptyList())))).isEmpty())
    }
    @Test fun repetitionStableAndEvidenceNotCopied() {
        val t=task().apply { operationsDetails=QuickTaskDetails.decode(operationsDetails).copy(photoIds=listOf(id),documentIds=listOf(id)).encode() }
        val item=OperationsWorkflowPolicy.project(t)
        val copies=SmartSchedulingPolicy.copies(t,item,person,date.plusDays(1),4,7)
        assertEquals(4,copies.map { it.requestUuid }.distinct().size)
        assertEquals(copies,SmartSchedulingPolicy.copies(t,item,person,date.plusDays(1),4,7))
        assertEquals(date.plusDays(22),copies.last().date)
        assertTrue(copies.all { it.details.photoIds.isEmpty() && it.details.documentIds.isEmpty() && it.requestUuid!=id })
    }
    @Test fun undoRestoresExactPriorStateRejectsStale() {
        val t=task().apply { status=WorkflowStatuses.IN_PROGRESS }
        val prior=OperationsWorkflowPolicy.project(t)
        val completed=t.copy(status=WorkflowStatuses.DONE,updatedAt=t.updatedAt+1)
        assertEquals(WorkflowStatuses.IN_PROGRESS,SmartSchedulingPolicy.undoTarget(completed,OperationsWorkflowPolicy.project(completed),prior))
        assertTrue(runCatching { SmartSchedulingPolicy.undoTarget(completed.copy(updatedAt=completed.updatedAt+1),OperationsWorkflowPolicy.project(completed),prior) }.isFailure)
    }
    @Test fun reassignmentAndAdvisoryDates() {
        val item=OperationsWorkflowPolicy.project(task())
        val other=item.copy(taskUuid="other",jobsiteUuid="other-site")
        assertFalse(SmartSchedulingPolicy.suggestedDays(item,listOf(other),date).contains(date))
        assertEquals(date.plusDays(1),SmartSchedulingPolicy.suggestedDays(item,listOf(other),date).first())
        assertTrue(SmartSchedulingPolicy.reassigned(item,emptyList()).details.personnelIds.isEmpty())
        assertEquals(item.details.durationMinutes,SmartSchedulingPolicy.reassigned(item,emptyList()).details.durationMinutes)
        assertTrue(runCatching { SmartSchedulingPolicy.reassigned(item,listOf(person,person)) }.isFailure)
    }
}
