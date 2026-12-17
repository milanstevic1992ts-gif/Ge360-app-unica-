package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class WorkflowHourReminderTest {
    private val day=LocalDate.of(2026,12,11)
    private val item=OperationsWorkflowItem("task","site","Work",OperationsExecutionState.TODO,day,"",1L,
        plannedEndDate=day.plusDays(2),details=QuickTaskDetails(startMinute=480,durationMinutes=120,reminderLead=30))
    @Test fun oneTaskPerDayAndExclusiveEnd() {
        val blocks=WorkflowHourPolicy.blocks(listOf(item,item),day.plusDays(1))
        assertEquals(1,blocks.size);assertTrue(blocks.single().visibleAt(8));assertTrue(blocks.single().visibleAt(9));assertFalse(blocks.single().visibleAt(10))
        assertTrue(WorkflowHourPolicy.blocks(listOf(item),day.plusDays(3)).isEmpty())
    }
    @Test fun remindersSkipCompletedAndClaimed() {
        val zone=ZoneId.of("Europe/Rome")
        val at=day.atTime(7,30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(at,WorkflowReminderPolicy.candidates(listOf(item),at,emptyMap(),zone).single().at)
        assertTrue(WorkflowReminderPolicy.candidates(listOf(item),at,mapOf("task" to at),zone).isEmpty())
        assertTrue(WorkflowReminderPolicy.candidates(listOf(item.copy(state=OperationsExecutionState.COMPLETED)),at,emptyMap(),zone).isEmpty())
    }
}
