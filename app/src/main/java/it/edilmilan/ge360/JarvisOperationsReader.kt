package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.giornata.*
import java.time.LocalDate

internal data class JarvisCrewAlert(val name:String,val day:LocalDate,val description:String)
internal data class JarvisOperationsRead(val summary:JarvisOperationsSummary,val capture:OperationsBoardRead,
    val logistics:List<LogisticsRow>?,val crew:List<JarvisCrewAlert>?,val reportCount:Int?,val warnings:List<String>,
    val assignmentsToday:List<String>?)
internal object JarvisOperationsReader {
    fun read(context:Context,today:LocalDate):JarvisOperationsRead {
        val warnings=mutableListOf<String>()
        val jobs=JobsiteStore(context).use{it.list()}.filter{it.ge360Id.isNotBlank() && it.status!=JobsiteStore.STATUS_ARCHIVED}
            .distinctBy{it.ge360Id}
        val sites=jobs.map{OperationsBoardSite(it.ge360Id,it.displayTitle())}
            .filter{it.id!=QuickCapturePolicy.GENERAL_SCOPE}+OperationsBoardSite(QuickCapturePolicy.GENERAL_SCOPE,"Attività aziendali")
        val rows=mutableListOf<OperationsBoardRow>()
        val suggestions=mutableMapOf<String,List<String>>()
        JobsiteWorkflowStore(context).use{store->
            sites.forEach{site->
                runCatching{
                    val tasks=store.tasks(site.id);val plans=store.taskPlans(site.id)
                    suggestions[site.id]=QuickCapturePolicy.suggestions(tasks,site.id)
                    tasks.forEach{task->
                        runCatching{OperationsWorkflowPolicy.project(task)}.onSuccess{
                            rows+=OperationsBoardRow(site,it,OperationalTemplatePolicy.impediment(task,tasks,plans),task.phase==OperationalTemplatePolicy.TECH_PHASE)
                        }.onFailure{warnings+="Attività non leggibile: "+site.label}
                    }
                }.onFailure{warnings+="Lavorazioni parziali: "+site.label}
            }
        }
        val capture=OperationsBoardRead(OperationsTodayPolicy.build(today,rows,emptySet(),warnings.toList()),jobs,suggestions)
        val logistics=runCatching{LogisticsReader.read(context,today)}.onFailure{warnings+="Logistica non verificabile"}.getOrNull()
        logistics?.warnings?.let{warnings.addAll(it)}
        val logistical=logistics?.let{data->LogisticsPolicy.visible(data.rows,null,1,today).filter{it.actionable}}
        var assignmentsToday: List<String>? = null
        val crew=runCatching{DailyStore(context).use{store->
            val assignments=store.assignments(today,today.plusDays(6))
            val availability=store.crewAvailability(today,today.plusDays(6))
            val people=store.personnel().associateBy{it.ge360Id}
            assignmentsToday = assignments.filter { it.workDate == today.toString() && it.status == PersonnelAssignment.STATUS_PLANNED }
                .sortedWith(compareBy({ it.personnelId }, { it.jobsiteId }, { it.ge360Id }))
                .map { assignment ->
                    val person = people[assignment.personnelId]?.name ?: "Persona da verificare"
                    val site = sites.singleOrNull { it.id == assignment.jobsiteId }?.label ?: "Cantiere da verificare"
                    "$person (${assignment.personnelId}) · $site (${assignment.jobsiteId})"
                }
            val alerts=mutableListOf<JarvisCrewAlert>()
            assignments.map{it.personnelId to LocalDate.parse(it.workDate)}.distinct().forEach{(id,day)->
                val person=people[id]
                val load=CrewPlanningPolicy.load(id,day,assignments,availability.singleOrNull{it.personnelId==id && it.date==day})
                val messages=listOfNotNull(
                    if(person==null || !person.active)"Identità assente o non attiva" else null,
                    if(load.overCapacity)"Ore pianificate oltre capacità ("+DailyReportPolicy.hours(load.plannedMinutes)+" / "+DailyReportPolicy.hours(load.capacityMinutes.toLong())+")" else null,
                    if(load.multipleSites)"Più cantieri: verificare gli orari, non è prova di sovrapposizione" else null)
                if(messages.isNotEmpty())alerts+=JarvisCrewAlert(person?.name ?: "Persona non verificata",day,messages.joinToString(" · "))
            }
            alerts.sortedBy{it.day}
        }}.onFailure{warnings+="Carico squadre non verificabile"}.getOrNull()
        val reports=runCatching{DailyStore(context).use{store->jobs.count{store.report(it.ge360Id,today.toString())?.closed==true}}}
            .onFailure{warnings+="Rapportini non verificabili"}.getOrNull()
        return JarvisOperationsRead(JarvisOperationsPolicy.summarize(today,rows,warnings),capture,logistical,crew,reports,warnings.distinct(),assignmentsToday)
    }
}
