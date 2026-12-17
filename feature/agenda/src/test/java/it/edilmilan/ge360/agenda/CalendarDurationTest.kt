package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarDurationTest {
    private val day=LocalDate.of(2026,12,11)
    @Test fun spanAppearsAcrossDaysButSelectionRetainsOneIdentity() {
        val task=OperationsWorkflowItem("task","site","Work",OperationsExecutionState.TODO,day,"",1L,plannedEndDate=day.plusDays(2))
        val row=PlanningRow("Site",task)
        val middle=day.plusDays(1)
        assertEquals(OperationsPlanningState.TODAY,task.planning(middle))
        assertEquals(OperationsPlanningState.OVERDUE,task.planning(day.plusDays(3)))
        assertEquals(listOf(row),OperationsPlanningPolicy.select(listOf(row),OperationsPeriod.DAY,middle,null,middle,null,null).dated)
        assertEquals(listOf(day,day.plusDays(1),day.plusDays(2)),CalendarUxPolicy.workDays(row,day,day.plusDays(5)))
        assertEquals(day.plusDays(5),OperationsSchedulePolicy.shiftedEnd(task,day.plusDays(3)))
    }
    @Test fun exclusiveMidnightAndCrossDayDuration() {
        val zone=ZoneId.systemDefault()
        val at=day.atTime(23,0).atZone(zone).toInstant().toEpochMilli()
        val entry=AgendaEntry(kind=AgendaEntry.EVENT,title="Work",dueAt=at,durationMinutes=60)
        assertEquals(1,CalendarUxPolicy.timed(listOf(entry),day,day.plusDays(2),null,null).size)
        val rows=CalendarUxPolicy.timed(listOf(entry.copy(durationMinutes=120)),day.plusDays(1),day.plusDays(2),null,null)
        assertEquals(1,rows.size)
        assertEquals(day.plusDays(1),rows.single().day)
        assertEquals(0,rows.single().time.hour)
        assertEquals(at,rows.single().occurrenceAt)
    }
    @Test fun durationJsonRoundTripAndLegacyDefault() {
        val entry=AgendaEntry(kind=AgendaEntry.EVENT,title="Work",dueAt=day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),durationMinutes=90)
        assertEquals(entry,AgendaEntry.fromJson(entry.asJson()))
        val legacy=entry.asJson().apply { remove("durationMinutes") }
        assertEquals(0,AgendaEntry.fromJson(legacy).durationMinutes)
    }
}
