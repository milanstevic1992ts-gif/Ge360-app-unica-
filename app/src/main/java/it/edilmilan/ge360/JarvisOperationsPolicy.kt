package it.edilmilan.ge360

import it.edilmilan.ge360.centrocantiere.OperationsPlanningState
import it.edilmilan.ge360.centrocantiere.OperationsExecutionState
import it.edilmilan.ge360.centrocantiere.SmartSchedulingPolicy
import java.time.LocalDate

internal enum class JarvisReadiness(val label:String) {
    BLOCKED("Impedimento registrato"), TECHNICAL("Verifica tecnica richiesta"),
    UNVERIFIED("Prerequisiti da verificare")
}
internal data class JarvisOperationsSummary(val today:LocalDate,val due:List<OperationsBoardRow>,
    val tomorrow:List<OperationsBoardRow>,val week:Map<LocalDate,Int>,val undated:List<OperationsBoardRow>,
    val warnings:List<String>,val schedulingHints:List<String> = emptyList()) {
    val overdue get() = due.filter { it.task.planning(today) == OperationsPlanningState.OVERDUE }
    val blocked get()=due.count{JarvisOperationsPolicy.readiness(it)==JarvisReadiness.BLOCKED}
}
internal object JarvisOperationsPolicy {
    fun readiness(row:OperationsBoardRow):JarvisReadiness=when {
        row.impediment!=null || row.task.state==OperationsExecutionState.BLOCKED -> JarvisReadiness.BLOCKED
        row.technicalCheck -> JarvisReadiness.TECHNICAL
        else -> JarvisReadiness.UNVERIFIED
    }
    fun summarize(today:LocalDate,rows:List<OperationsBoardRow>,warnings:List<String>):JarvisOperationsSummary {
        require(rows.all{it.site.id==it.task.jobsiteUuid})
        require(rows.map{it.task.taskUuid}.distinct().size==rows.size)
        val open=rows.filter{it.task.isOpen}.sortedWith(compareBy<OperationsBoardRow>{it.task.plannedDate}
            .thenBy{it.site.label}.thenBy{it.task.taskUuid})
        val items=open.map { it.task }
        val hints=if(warnings.isNotEmpty()) emptyList() else open.asSequence()
            .filter { it.impediment==null && !it.technicalCheck && it.task.details.personnelIds.isNotEmpty() &&
                (it.task.plannedDate==null || (it.task.plannedEndDate ?: it.task.plannedDate)?.isBefore(today)==true ||
                    SmartSchedulingPolicy.conflicts(it.task,items).isNotEmpty()) }
            .take(20).mapNotNull { row ->
                val days=SmartSchedulingPolicy.suggestedDays(row.task,items,today)
                if(days.isEmpty()) null else row.site.label+" · "+row.task.title+" → verifica "+days.joinToString(", ")
            }.take(5).toList()
        return JarvisOperationsSummary(today,open.filter{it.task.plannedDate?.let{d->!d.isAfter(today)}==true},
            open.filter{it.task.occursOn(today.plusDays(1))},
            (0..6).associate{offset->val day=today.plusDays(offset.toLong());day to open.count{it.task.occursOn(day)}},
            open.filter{it.task.plannedDate==null},warnings.distinct(),hints)
    }
    /** Counts only, no site/person names, free text, credentials or IDs. No commands. */
    fun serverPrompt(summary:JarvisOperationsSummary,logisticsCount:Int?,crewAlertCount:Int?):String=buildString {
        appendLine("Analisi operativa in sola lettura. Suggerisci verifiche e organizzazione, senza eseguire azioni.")
        appendLine("Data locale: "+summary.today)
        appendLine("Attività aperte con data entro oggi: "+summary.due.size)
        appendLine("Impedimenti registrati entro oggi: "+summary.blocked)
        appendLine("Attività aperte domani: "+summary.tomorrow.size)
        appendLine("Attività senza data: "+summary.undated.size)
        appendLine("Proposte locali di ripianificazione da verificare: "+(if(summary.warnings.isEmpty()) summary.schedulingHints.size.toString() else "non verificabile"))
        appendLine("Attività aperte per giorno nei prossimi sette giorni: "+summary.week.entries.joinToString(", "){it.key.toString()+"="+it.value})
        appendLine("Elementi logistici operativi entro domani o senza data: "+(logisticsCount?.toString() ?: "non verificabile"))
        appendLine("Segnalazioni carico personale/giorno: "+(crewAlertCount?.toString() ?: "non verificabile"))
        appendLine("Fonti parziali: "+if(summary.warnings.isEmpty())"nessun errore di lettura rilevato" else "sì; tutti i conteggi sono parziali e non dimostrano assenza di problemi")
        append("I conteggi sono osservazioni locali, non prova di disponibilità o sicurezza. Non inventare nomi, date, durate, materiali o assegnazioni. Se mancano dati, chiedi verifica.")
    }
}
