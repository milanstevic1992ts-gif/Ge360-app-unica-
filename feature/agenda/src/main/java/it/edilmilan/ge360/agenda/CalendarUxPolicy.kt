package it.edilmilan.ge360.agenda

import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class CalendarTimedRow(val entry:AgendaEntry,val day:LocalDate,val time:LocalTime,val at:Long)
internal data class CalendarDayMark(val count:Int,val siteKeys:List<String>)

/** Read-only, bounded presentation. Existing workflow and Agenda UUIDs remain owners. */
internal object CalendarUxPolicy {
    fun move(mode:OperationsPeriod,anchor:LocalDate,delta:Int):LocalDate=when(mode) {
        OperationsPeriod.DAY -> anchor.plusDays(delta.toLong())
        OperationsPeriod.WEEK -> anchor.plusWeeks(delta.toLong())
        OperationsPeriod.MONTH -> anchor.plusMonths(delta.toLong())
        OperationsPeriod.AGENDA -> anchor.plusDays(delta.toLong()*30)
    }

    fun gridDays(mode:OperationsPeriod,anchor:LocalDate):List<LocalDate> {
        require(mode==OperationsPeriod.MONTH || mode==OperationsPeriod.WEEK)
        val (from,until)=OperationsPlanningPolicy.bounds(mode,anchor)
        val start=from.minusDays((from.dayOfWeek.value-1).toLong())
        val count=if(mode==OperationsPeriod.WEEK) 7 else
            ((ChronoUnit.DAYS.between(start,until)+6)/7*7).toInt()
        return (0 until count).map { start.plusDays(it.toLong()) }
    }

    fun timed(entries:List<AgendaEntry>,from:LocalDate,until:LocalDate,site:String?,owner:String?):List<CalendarTimedRow> {
        if(owner!=null || from>=until) return emptyList()
        val zone=ZoneId.systemDefault()
        val a=from.atStartOfDay(zone).toInstant().toEpochMilli()
        val b=until.atStartOfDay(zone).toInstant().toEpochMilli()
        return entries.asSequence().filter { it.kind!=AgendaEntry.NOTE && !it.completed &&
            (site==null || it.jobsiteGe360Id==site) }
            .flatMap { entry -> AgendaCalendar.occurrences(entry,a,b).asSequence() }
            .distinctBy { it.entry.id to it.at }
            .map { occurrence ->
                val date=Instant.ofEpochMilli(occurrence.at).atZone(zone)
                CalendarTimedRow(occurrence.entry,date.toLocalDate(),date.toLocalTime(),occurrence.at)
            }.sortedWith(compareBy<CalendarTimedRow> { it.at }.thenBy { it.entry.id }).toList()
    }

    fun dayMarks(rows:List<PlanningRow>,timed:List<CalendarTimedRow>):Map<LocalDate,CalendarDayMark> {
        val dates=rows.mapNotNull { row -> row.item.plannedDate?.let { it to row.item.jobsiteUuid } }+
            timed.map { it.day to it.entry.jobsiteGe360Id }
        return dates.groupBy({it.first},{it.second}).mapValues { (_,sites) ->
            CalendarDayMark(sites.size,sites.distinct().sorted())
        }
    }

    fun colorSlot(key:String):Int = Math.floorMod(key.hashCode(),6)
}
