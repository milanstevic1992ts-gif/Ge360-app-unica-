package it.edilmilan.ge360.agenda

import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class CalendarTimedRow(val entry:AgendaEntry,val day:LocalDate,val time:LocalTime,val at:Long, val endAt:Long = at, val occurrenceAt:Long = at)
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
            .flatMap { entry ->
                val duration = entry.durationMinutes * 60_000L
                AgendaCalendar.occurrences(entry,(a-duration).coerceAtLeast(0L),b).asSequence().flatMap { occurrence ->
                    val end = occurrence.at + duration
                    val last = if(duration==0L) occurrence.at else end-1
                    val startDay=Instant.ofEpochMilli(maxOf(a,occurrence.at)).atZone(zone).toLocalDate()
                    val lastDay=Instant.ofEpochMilli(minOf(b-1,last)).atZone(zone).toLocalDate()
                    if(last < a || lastDay < startDay) emptySequence() else
                        generateSequence(startDay){ it.plusDays(1) }.takeWhile { it<=lastDay }.map { day ->
                            val start=maxOf(occurrence.at,day.atStartOfDay(zone).toInstant().toEpochMilli())
                            val finish=minOf(end,day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                            CalendarTimedRow(entry,day,Instant.ofEpochMilli(start).atZone(zone).toLocalTime(),start,finish,occurrence.at)
                        }
                }
            }.distinctBy { Triple(it.entry.id,it.occurrenceAt,it.day) }
            .sortedWith(compareBy<CalendarTimedRow> { it.at }.thenBy { it.entry.id }).toList()
    }

    fun workDays(row:PlanningRow, from:LocalDate, until:LocalDate):List<LocalDate> {
        val start=row.item.plannedDate ?: return emptyList()
        val end=row.item.plannedEndDate ?: start
        return generateSequence(maxOf(start,from)) { it.plusDays(1) }
            .takeWhile { it<=end && it<until }.toList()
    }

    fun dayMarks(rows:List<PlanningRow>,timed:List<CalendarTimedRow>,
                 from:LocalDate?=null,until:LocalDate?=null):Map<LocalDate,CalendarDayMark> {
        val dates=rows.flatMap { row -> row.item.plannedDate?.let { start ->
            workDays(row,from ?: start,until ?: (row.item.plannedEndDate ?: start).plusDays(1))
                .map { it to row.item.jobsiteUuid }
        }.orEmpty() }+
            timed.map { it.day to it.entry.jobsiteGe360Id }
        return dates.groupBy({it.first},{it.second}).mapValues { (_,sites) ->
            CalendarDayMark(sites.size,sites.distinct().sorted())
        }
    }

    fun colorSlot(key:String):Int = Math.floorMod(key.hashCode(),6)
}
