package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CalendarUxPolicyTest {
    private val day=LocalDate.of(2026,12,11)
    private fun at(d:LocalDate,h:Int)=d.atTime(h,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    @Test fun monthStartsMondayAndCoversLastDay() {
        val days=CalendarUxPolicy.gridDays(OperationsPeriod.MONTH,day)
        assertEquals(LocalDate.of(2026,11,30),days.first())
        assertTrue(LocalDate.of(2026,12,31) in days)
        assertEquals(0,days.size%7)
        assertTrue(days.size in 28..42)
    }
    @Test fun agendaThirtyDaysAndNavigation() {
        assertEquals(day to day.plusDays(30),OperationsPlanningPolicy.bounds(OperationsPeriod.AGENDA,day))
        assertEquals(day.plusDays(30),CalendarUxPolicy.move(OperationsPeriod.AGENDA,day,1))
        assertEquals(day.minusWeeks(1),CalendarUxPolicy.move(OperationsPeriod.WEEK,day,-1))
    }
    @Test fun timedRowsRespectScopeChronologyAndCompletion() {
        val entries=listOf(
            AgendaEntry(id="later",kind=AgendaEntry.EVENT,jobsiteGe360Id="a",dueAt=at(day,14)),
            AgendaEntry(id="early",kind=AgendaEntry.TASK,jobsiteGe360Id="a",dueAt=at(day,8)),
            AgendaEntry(id="other",kind=AgendaEntry.EVENT,jobsiteGe360Id="b",dueAt=at(day,9)),
            AgendaEntry(id="done",kind=AgendaEntry.TASK,jobsiteGe360Id="a",dueAt=at(day,10),completed=true),
            AgendaEntry(id="note",dueAt=at(day,10),jobsiteGe360Id="a"),
            AgendaEntry(id="outside",kind=AgendaEntry.EVENT,jobsiteGe360Id="a",dueAt=at(day.plusDays(1),0)))
        val rows=CalendarUxPolicy.timed(entries,day,day.plusDays(1),"a",null)
        assertEquals(listOf("early","later"),rows.map { it.entry.id })
        assertEquals(listOf(8,14),rows.map { it.time.hour })
        assertTrue(CalendarUxPolicy.timed(entries,day,day.plusDays(1),"a","Milan").isEmpty())
    }
    @Test fun markersCombineSourcesWithoutRewritingCanonicalRows() {
        val work=PlanningRow("Site A",OperationsWorkflowItem("work","a","Work",OperationsExecutionState.TODO,day,"",1L))
        val entry=AgendaEntry(id="event",kind=AgendaEntry.EVENT,jobsiteGe360Id="b",dueAt=at(day,9))
        val timed=CalendarUxPolicy.timed(listOf(entry,entry),day,day.plusDays(1),null,null)
        assertEquals(CalendarDayMark(2,listOf("a","b")),CalendarUxPolicy.dayMarks(listOf(work),timed)[day])
        assertEquals(day,work.item.plannedDate)
        assertEquals(at(day,9),entry.dueAt)
        assertTrue(CalendarUxPolicy.colorSlot("site") in 0..5)
    }
}
