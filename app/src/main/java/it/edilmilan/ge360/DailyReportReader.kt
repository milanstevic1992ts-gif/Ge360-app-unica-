package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.giornata.*
import it.edilmilan.ge360.galleria.GalleryStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.FirStore
import it.edilmilan.ge360.attrezzi.ToolsStore
import java.time.LocalDate
import java.time.ZoneId

internal data class DailyReportRead(val existing:DailyReport?,val proposed:DailyReport,val warnings:List<String>,val running:Int)

internal object DailyReportReader {
    fun read(context:Context,job:JobsiteRecord,date:LocalDate):DailyReportRead {
        val site=job.ge360Id
        require(site.isNotBlank())
        val zone=ZoneId.systemDefault()
        val from=date.atStartOfDay(zone).toInstant().toEpochMilli()
        val until=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val warnings=mutableListOf<String>()
        fun <T> read(label:String,work:()->T):T?=runCatching(work).onFailure{warnings+=label+" non verificabile"}.getOrNull()
        // The canonical existing report must be readable before allowing any edit.
        val existing=DailyStore(context).use{it.report(site,date.toString())}
        val history=read("Eventi lavorazioni"){JobsiteWorkflowStore(context).use{store->
            DailyReportPolicy.events(site,from,until,store.eventsInRange(site,from,until))
        }}
        val current=read("Piano corrente"){JobsiteWorkflowStore(context).use{store->
            store.operationsItems(site).filter{it.isOpen && it.plannedDate?.let { day -> !day.isAfter(date) } == true}
        }}
        val people=read("Personale e ore"){DailyStore(context).use{store->
            DailyReportPolicy.people(site,date,store.assignments(date,date,jobsiteId=site),store.sessions(date.toString(),site))
        }}
        val photos=read("Foto"){GalleryStore(context).use{store->
            store.list(site).filter{it.createdAt>=from && it.createdAt<until}
        }}
        val docs=read("Documenti"){DocumentStore(context).use{store->
            store.forJobsite(site).filter{it.createdAt>=from && it.createdAt<until}
        }}
        val fir=read("FIR"){FirStore(context).use{store->
            store.forJobsite(site).filter{it.createdAt>=from && it.createdAt<until}
        }}
        val requests=read("Materiali e attrezzi"){ToolsStore(context).use{store->
            store.requests(site).filter{it.createdAt>=from && it.createdAt<until}
        }}
        val proposed=DailyReport(jobsiteId=site,jobsiteCode=job.code,jobsiteTitle=job.displayTitle(),workDate=date.toString())
        proposed.doneToday=buildString{
            appendLine("Completamenti registrati nella giornata:")
            if(history==null)appendLine("Fonte non verificabile.")
            else if(history.completed.isEmpty())appendLine("Nessun completamento registrato.")
            else history.completed.forEach{appendLine("• "+it.title)}
        }.trim()
        proposed.nextSteps=buildString{
            appendLine("Piano corrente consultato alla generazione (non storico della data):")
            if(current==null)appendLine("Fonte non verificabile.")
            else if(current.isEmpty())appendLine("Nessuna attività aperta con data entro il giorno selezionato.")
            else current.forEach{appendLine("• "+it.title+" · "+it.plannedDate+" · "+it.state.name)}
            appendLine("Riprogrammazioni registrate nella giornata:")
            if(history==null)appendLine("Fonte non verificabile.")
            else if(history.rescheduled.isEmpty())appendLine("Nessuna riprogrammazione registrata.")
            else history.rescheduled.forEach{appendLine("• "+DailyReportPolicy.rescheduleLabel(it))}
        }.trim()
        proposed.issues=buildString{
            appendLine("Ultimo stato registrato nella giornata (esclusi completamenti):")
            if(history==null)appendLine("Fonte non verificabile.")
            else if(history.otherStatus.isEmpty())appendLine("Nessun altro stato registrato.")
            else history.otherStatus.forEach{appendLine("• "+it.title+" · "+it.detail)}
            if(warnings.isNotEmpty())appendLine("Fonti parziali: "+warnings.joinToString("; "))
        }.trim()
        proposed.materialsNeeded=buildString{
            appendLine("Richieste registrate nella giornata (stato corrente):")
            if(requests==null)appendLine("Fonte non verificabile.")
            else if(requests.isEmpty())appendLine("Nessuna richiesta registrata.")
            else requests.forEach{appendLine("• "+it.name+" · "+it.quantity+" "+it.unit+" · "+it.status)}
        }.trim()
        proposed.notes=buildString{
            appendLine("PERSONALE · assegnazioni correnti e sessioni chiuse attribuite alla data")
            if(people==null)appendLine("Fonte non verificabile.")
            else {
                appendLine("Previste: "+DailyReportPolicy.hours(people.sumOf{it.planned}))
                appendLine("Registrate chiuse: "+DailyReportPolicy.hours(people.sumOf{it.closed}))
                people.forEach{p->appendLine("• "+p.name+(if(p.key.startsWith("legacy:")) " (identità storica non collegata)" else "")+
                    " · previste "+DailyReportPolicy.hours(p.planned)+" · chiuse "+DailyReportPolicy.hours(p.closed)+
                    if(p.running>0)" · "+p.running+" sessioni aperte" else "")}
                if(people.any{it.running>0})appendLine("Sessioni aperte escluse dal consuntivo definitivo.")
            }
            appendLine("\nFOTO REGISTRATE · non necessariamente scattate nella giornata")
            if(photos==null)appendLine("Fonte non verificabile.") else {
                appendLine(photos.size.toString()+" riferimenti")
                photos.forEach{appendLine("• "+it.fileName.ifBlank{"Foto"}+" · "+it.phase+" · "+it.ge360Id)}
            }
            appendLine("\nDOCUMENTI REGISTRATI · non prova di consegna o conformità")
            if(docs==null)appendLine("Fonte non verificabile.") else {
                appendLine(docs.size.toString()+" riferimenti")
                docs.forEach{appendLine("• "+it.type+" "+it.documentNumber+" · "+it.supplier+" · "+it.ge360Id)}
            }
            appendLine("\nFIR REGISTRATI")
            if(fir==null)appendLine("Fonte non verificabile.") else fir.forEach{appendLine("• "+it.firNumber+" · "+it.status+" · "+it.ge360Id)}
            appendLine("Riferimenti ad archivi originali; allegati non incorporati.")
        }.trim()
        return DailyReportRead(existing,proposed,warnings.distinct(),people?.sumOf{it.running} ?: 0)
    }
}
