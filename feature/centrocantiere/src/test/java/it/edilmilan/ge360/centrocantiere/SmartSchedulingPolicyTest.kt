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
        val t=task().apply { operationsDetails=QuickTaskDetails.decode(operationsDetails).copy(photoIds=listOf(this@SmartSchedulingPolicyTest.id),documentIds=listOf(this@SmartSchedulingPolicyTest.id)).encode() }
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
    @Test fun seriesMoveLeavesCompletedAndEarlierUntouched() {
        val t=task();val item=OperationsWorkflowPolicy.project(t)
        val members=SmartSchedulingPolicy.copies(t,item,person,date,4,7).map {
            OperationsWorkflowPolicy.project(QuickCapturePolicy.candidate(it,"site","Bagno"))
        }
        val all=listOf(members[0],members[1],members[2].copy(state=OperationsExecutionState.COMPLETED),members[3])
        val moves=SmartSchedulingPolicy.seriesMoves(all[1],all,date.plusDays(8),date)
        assertEquals(listOf(all[1].taskUuid,all[3].taskUuid),moves.map { it.before.taskUuid })
        assertEquals(date.plusDays(22),moves.last().after.plannedDate)
        assertEquals(all[1].details,moves.first().after.details)
    }
    @Test fun batchChecksFinalNotVacatedSlots() {
        val a=OperationsWorkflowPolicy.project(task())
        val b=a.copy(taskUuid="b",plannedDate=date.plusDays(1))
        val moved=listOf(SmartSchedulingPolicy.proposed(a,date.plusDays(1)),SmartSchedulingPolicy.proposed(b,date.plusDays(2)))
        assertTrue(SmartSchedulingPolicy.batchConflicts(moved,listOf(a,b)).isEmpty())
        assertTrue(SmartSchedulingPolicy.batchConflicts(moved,listOf(a,b,b.copy(taskUuid="c"))).isNotEmpty())
    }
    @Test fun legacyMergeRetainsSeries() {
        val t=task();val item=OperationsWorkflowPolicy.project(t)
        val copy=SmartSchedulingPolicy.copies(t,item,person,date,2,7).first()
        val row=QuickCapturePolicy.candidate(copy,"site","Bagno")
        val old=org.json.JSONObject(row.operationsDetails!!).apply { remove("series") }.toString()
        val merged=OperationsIntegrityPolicy.mergeTask(row,row.copy(operationsDetails=old,title="Nuovo",updatedAt=row.updatedAt+1))
        assertEquals(copy.details.series,OperationsWorkflowPolicy.project(merged).details.series)
    }
    @Test fun changedConflictRequiresNewConfirmation() {
        val item=OperationsWorkflowPolicy.project(task())
        val other=item.copy(taskUuid="b")
        val key=SmartSchedulingPolicy.conflicts(item,listOf(other)).single().confirmationKey
        val changed=other.copy(details=other.details.copy(startMinute=510))
        assertNotEquals(key,SmartSchedulingPolicy.conflicts(item,listOf(changed)).single().confirmationKey)
    }
    @Test fun seriesIdentityCannotBeForgedOrDuplicated() {
        val t=task()
        val rows=SmartSchedulingPolicy.copies(t,OperationsWorkflowPolicy.project(t),person,date,2,7)
            .map { QuickCapturePolicy.candidate(it,"site","Bagno") }
        OperationsIntegrityPolicy.validateSeriesMembership(rows)
        assertTrue(runCatching { OperationsIntegrityPolicy.validateSeriesMembership(rows+rows.first()) }.isFailure)
        assertTrue(runCatching { OperationsIntegrityPolicy.validateSeriesMembership(listOf(rows.first().copy(ge360Id=id))) }.isFailure)
    }
}
