package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.OperationsWorkflowItem
import it.edilmilan.ge360.giornata.PersonnelAssignment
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
        assertEquals(mapOf(day to mapOf(CalendarLayer.APPOINTMENT to 1,CalendarLayer.WORK to 1)),
            CalendarUxPolicy.dayLayers(listOf(work),timed,emptyList(),emptyMap(),day,day.plusDays(1)))
        assertEquals(day,work.item.plannedDate)
        assertEquals(at(day,9),entry.dueAt)
        assertTrue(CalendarUxPolicy.colorSlot("site") in 0..5)
    }

    @Test fun deadlinesKeepOnlyForeignDatesAndLateOnesSkipClientHistory() {
        fun source(type:String,d:LocalDate,site:String="a")=AgendaSourceDeadline(type+d,type,"t","s",at(d,0),jobsiteGe360Id=site)
        val rows=CalendarUxPolicy.deadlines(listOf(
            source(AgendaSourceDeadline.JOB_MILESTONE,day.minusDays(20)),
            source(AgendaSourceDeadline.CLIENT_FACT,day.minusDays(20)),
            source(AgendaSourceDeadline.JOB_WORKFLOW_TASK,day),
            source(AgendaSourceDeadline.JOB_END,day,"b")),null,null)
        assertEquals(3,rows.size)
        assertEquals(listOf(AgendaSourceDeadline.JOB_MILESTONE),
            CalendarUxPolicy.lateDeadlines(rows,day,day,day.plusDays(7)).map { it.source.sourceType })
        assertTrue(CalendarUxPolicy.lateDeadlines(rows,day,day.minusDays(30),day).isEmpty())
        assertTrue(CalendarUxPolicy.deadlines(rows.map { it.source },null,"Milan").isEmpty())
    }
    @Test fun crewGroupsBySiteAndIgnoresCancelled() {
        fun work(person:String,site:String,status:String=PersonnelAssignment.STATUS_PLANNED)=PersonnelAssignment(
            personnelId=person,personnelName=person,jobsiteId=site,jobsiteTitle=site,workDate=day.toString(),plannedMinutes=450,status=status)
        val rows=listOf(work("Marco","a"),work("Luca","a"),work("Ivan","b",PersonnelAssignment.STATUS_CANCELLED))
        assertEquals(listOf(CalendarCrewSite("a","a",listOf("Marco 7h30","Luca 7h30"))),
            CalendarUxPolicy.crew(rows,day,day.plusDays(1),null,null)[day])
        assertTrue(CalendarUxPolicy.crew(rows,day,day.plusDays(1),"b",null).isEmpty())
    }
    @Test fun hoursOpenOnWorkingDayAndWidenWhenNeeded() {
        fun rows(hour:Int,minutes:Int)=CalendarUxPolicy.timed(listOf(AgendaEntry(id="e",kind=AgendaEntry.EVENT,
            dueAt=at(day,hour),durationMinutes=minutes)),day,day.plusDays(1),null,null)
        assertEquals(7..19,CalendarUxPolicy.visibleHours(emptyList(),emptyList(),false))
        assertEquals(6..19,CalendarUxPolicy.visibleHours(rows(6,60),emptyList(),false))
        assertEquals(7..19,CalendarUxPolicy.visibleHours(rows(19,60),emptyList(),false))
        assertEquals(7..21,CalendarUxPolicy.visibleHours(rows(20,90),emptyList(),false))
        assertEquals(0..23,CalendarUxPolicy.visibleHours(emptyList(),emptyList(),true))
    }
    @Test fun timeColumnAndOverlaps() {
        val a=AgendaEntry(id="a",kind=AgendaEntry.EVENT,dueAt=at(day,9),durationMinutes=60)
        val touching=AgendaEntry(id="b",kind=AgendaEntry.EVENT,dueAt=at(day,10))
        val inside=AgendaEntry(id="c",kind=AgendaEntry.EVENT,dueAt=at(day,9)+45*60_000L)
        val rows=CalendarUxPolicy.timed(listOf(a,touching,inside),day,day.plusDays(1),null,null)
        assertEquals("09:00" to "10:00",CalendarUxPolicy.timeColumn(rows.first { it.entry.id=="a" }))
        assertEquals("10:00" to "",CalendarUxPolicy.timeColumn(rows.first { it.entry.id=="b" }))
        assertEquals(setOf("a","b","c"),CalendarUxPolicy.overlapping(rows))
        assertTrue(CalendarUxPolicy.overlapping(rows.filter { it.entry.id!="c" }).isEmpty())
    }
}
