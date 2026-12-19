package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.giornata.PersonnelAssignment
import java.time.LocalDate
import java.time.LocalTime
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal data class CalendarTimedRow(val entry:AgendaEntry,val day:LocalDate,val time:LocalTime,val at:Long, val endAt:Long = at, val occurrenceAt:Long = at)
internal enum class CalendarLayer(val label:String) {
    APPOINTMENT("Appuntamenti"), WORK("Lavorazioni"), DEADLINE("Scadenze"), CREW("Squadra")
}
internal data class CalendarDeadlineRow(val source:AgendaSourceDeadline,val day:LocalDate)
internal data class CalendarCrewSite(val jobsiteUuid:String,val label:String,val people:List<String>)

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

    /** One count per layer and day; the grid never hides that something exists. */
    fun dayLayers(rows:List<PlanningRow>,timed:List<CalendarTimedRow>,deadlines:List<CalendarDeadlineRow>,
                  crew:Map<LocalDate,List<CalendarCrewSite>>,from:LocalDate,until:LocalDate):Map<LocalDate,Map<CalendarLayer,Int>> {
        val marks=timed.map { it.day to CalendarLayer.APPOINTMENT }+
            rows.flatMap { row -> workDays(row,from,until).map { it to CalendarLayer.WORK } }+
            deadlines.map { it.day to CalendarLayer.DEADLINE }+
            crew.flatMap { (day,sites) -> sites.map { day to CalendarLayer.CREW } }
        return marks.filter { it.first>=from && it.first<until }
            .groupBy({it.first},{it.second})
            .mapValues { (_,layers) -> layers.groupingBy { it }.eachCount() }
    }

    /** Workflow tasks are already shown as work: only dates owned elsewhere become deadlines. */
    fun deadlines(sources:List<AgendaSourceDeadline>,site:String?,owner:String?,
                  zone:ZoneId=ZoneId.systemDefault()):List<CalendarDeadlineRow> =
        if(owner!=null) emptyList() else sources.filter { it.dateAt>0L && it.sourceType in DEADLINE_TYPES &&
            (site==null || it.jobsiteGe360Id==site) }
            .map { CalendarDeadlineRow(it,Instant.ofEpochMilli(it.dateAt).atZone(zone).toLocalDate()) }
            .sortedWith(compareBy<CalendarDeadlineRow> { it.day }.thenBy { it.source.key })

    /** Past client facts never close, so only open jobsite dates are reported as late. */
    fun lateDeadlines(rows:List<CalendarDeadlineRow>,today:LocalDate,shownFrom:LocalDate,shownUntil:LocalDate):List<CalendarDeadlineRow> =
        rows.filter { it.source.sourceType!=AgendaSourceDeadline.CLIENT_FACT && it.day<today &&
            (it.day<shownFrom || it.day>=shownUntil) }

    fun crew(assignments:List<PersonnelAssignment>,from:LocalDate,until:LocalDate,site:String?,owner:String?):Map<LocalDate,List<CalendarCrewSite>> {
        if(owner!=null) return emptyMap()
        return assignments.filter { it.status!=PersonnelAssignment.STATUS_CANCELLED && (site==null || it.jobsiteId==site) }
            .mapNotNull { row -> runCatching { LocalDate.parse(row.workDate) }.getOrNull()?.let { it to row } }
            .filter { it.first>=from && it.first<until }
            .groupBy({it.first},{it.second})
            .mapValues { (_,rows) ->
                rows.groupBy { it.jobsiteId }.map { (id,people) ->
                    CalendarCrewSite(id,people.first().jobsiteTitle.ifBlank { people.first().jobsiteCode }.ifBlank { "Cantiere" },
                        people.map { it.personnelName.ifBlank { "Persona" }+" "+hoursLabel(it.plannedMinutes) })
                }.sortedBy { it.label }
            }
    }

    fun hoursLabel(minutes:Int):String =
        if(minutes%60==0) "${minutes/60}h" else "${minutes/60}h${"%02d".format(java.util.Locale.ROOT,minutes%60)}"

    /** Entries whose time blocks touch on the visible days. Missing durations use the same 30 minutes as the conflict check. */
    fun overlapping(rows:List<CalendarTimedRow>):Set<String> {
        val blocks=rows.filter { AgendaConflictPolicy.blocksTime(it.entry) }
        fun end(row:CalendarTimedRow)=if(row.entry.durationMinutes>0) row.endAt else row.at+AgendaConflictPolicy.length(row.entry)
        val found=mutableSetOf<String>()
        blocks.forEachIndexed { index,a ->
            blocks.drop(index+1).forEach { b ->
                if(a.entry.id!=b.entry.id && a.at<end(b) && b.at<end(a)) { found+=a.entry.id; found+=b.entry.id }
            }
        }
        return found
    }

    /** Working day by default, widened only when something falls outside it. */
    fun visibleHours(rows:List<CalendarTimedRow>,work:List<WorkflowHourBlock>,all:Boolean):IntRange {
        if(all) return 0..23
        val zone=ZoneId.systemDefault()
        val starts=rows.map { it.time.hour }+work.map { it.start/60 }
        val ends=rows.map { row ->
            val last=Instant.ofEpochMilli(maxOf(row.at,row.endAt-1)).atZone(zone)
            if(last.toLocalDate()>row.day) 23 else last.hour
        }+work.map { (maxOf(it.start,it.end-1)/60).coerceAtMost(23) }
        return minOf(WORK_START,starts.minOrNull() ?: WORK_START)..maxOf(WORK_END,ends.maxOrNull() ?: WORK_END)
    }

    fun isFullDay(row:CalendarTimedRow):Boolean {
        val zone=ZoneId.systemDefault()
        return row.at==row.day.atStartOfDay(zone).toInstant().toEpochMilli() &&
            row.endAt==row.day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    }

    /** Two short lines for the time column of a card. */
    fun timeColumn(row:CalendarTimedRow):Pair<String,String> {
        val zone=ZoneId.systemDefault()
        val dayEnd=row.day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val start=clock(row.at)
        if(row.entry.durationMinutes==0) return start to ""
        if(isFullDay(row)) return "Tutto" to "il giorno"
        return start to if(row.endAt==dayEnd) "24:00" else clock(row.endAt)
    }

    private fun clock(at:Long):String {
        val time=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
        return "%02d:%02d".format(java.util.Locale.ROOT,time.hour,time.minute)
    }

    private val DEADLINE_TYPES=setOf(AgendaSourceDeadline.CLIENT_FACT,AgendaSourceDeadline.JOB_END,AgendaSourceDeadline.JOB_MILESTONE)
    private const val WORK_START=7
    private const val WORK_END=19

    fun colorSlot(key:String):Int = Math.floorMod(key.hashCode(),6)
}
