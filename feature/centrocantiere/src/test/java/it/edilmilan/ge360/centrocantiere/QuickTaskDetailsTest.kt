package it.edilmilan.ge360.centrocantiere
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
class QuickTaskDetailsTest {
    private val id="c3029691-961e-4e8e-9ac9-f027201c7e15"
    private val day=LocalDate.of(2026,12,11)
    @Test fun codecAndLegacy() {
        val d=QuickTaskDetails(listOf(id),"URGENT",480,90,listOf(id),listOf(id),listOf(id),30)
        d.validate(day)
        assertEquals(d,QuickTaskDetails.decode(d.encode()))
        assertEquals(QuickTaskDetails(),QuickTaskDetails.decode(null))
        assertEquals("08:00 – 09:30",d.timeLabel())
        assertEquals(day.atTime(7,30).atZone(ZoneId.of("Europe/Rome")).toInstant().toEpochMilli(),d.reminderAt(day,ZoneId.of("Europe/Rome")))
    }
    @Test fun badReferencesAndTimingRejected() {
        assertTrue(runCatching { QuickTaskDetails(personnelIds=listOf(id,id)).validate(day) }.isFailure)
        assertTrue(runCatching { QuickTaskDetails(startMinute=1430,durationMinutes=30).validate(day) }.isFailure)
        assertTrue(runCatching { QuickTaskDetails(startMinute=480).validate(null) }.isFailure)
        assertTrue(runCatching { QuickTaskDetails(reminderLead=15).validate(day) }.isFailure)
    }
    @Test fun legacyMergePreservesAdvancedDataAndClearDateClearsTime() {
        val request=QuickCaptureRequest(id,"site","Work",day,details=QuickTaskDetails(priority="HIGH",startMinute=480,reminderLead=15))
        val row=QuickCapturePolicy.candidate(request,"site","Bagno")
        assertEquals(request.details,OperationsWorkflowPolicy.project(row).details)
        val merged=OperationsIntegrityPolicy.mergeTask(row,row.copy(operationsDetails=null,title="New",updatedAt=row.updatedAt+1))
        assertEquals(row.operationsDetails,merged.operationsDetails)
        val cleared=OperationsSchedulePolicy.rescheduled(row,OperationsWorkflowPolicy.project(row),null)
        assertNull(OperationsWorkflowPolicy.project(cleared).details.startMinute)
        assertEquals("HIGH",OperationsWorkflowPolicy.project(cleared).details.priority)
    }
}
