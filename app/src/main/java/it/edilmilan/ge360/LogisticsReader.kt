package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.attrezzi.*
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.FirStore
import java.time.LocalDate
import java.util.Locale

internal data class LogisticsRead(val rows:List<LogisticsRow>,val jobs:List<JobsiteRecord>,
    val tasks:Map<String,OperationsWorkflowItem>,val warnings:List<String>,val capture:OperationsBoardRead)

internal object LogisticsReader {
    private fun qty(value:Double)=String.format(Locale.ITALY,"%.2f",value).trimEnd('0').trimEnd(',')
    fun read(context:Context,today:LocalDate):LogisticsRead {
        val warnings=mutableListOf<String>()
        val jobs=runCatching { JobsiteStore(context).use { it.list() } }.onFailure { warnings+="Cantieri non leggibili" }
            .getOrDefault(emptyList()).filter { it.status!=JobsiteStore.STATUS_ARCHIVED && it.ge360Id.isNotBlank() }
        val sites=jobs.map { it.ge360Id }.toSet()
        val general=QuickCapturePolicy.GENERAL_SCOPE
        val rows=mutableListOf<LogisticsRow>()
        val tasks=mutableMapOf<String,OperationsWorkflowItem>()
        val suggestions=mutableMapOf<String,List<String>>()
        fun safe(label:String,work:()->Unit) { runCatching(work).onFailure { warnings+=label+" non disponibile / dati parziali" } }
        fun day(raw:String,label:String):LocalDate?=runCatching { LogisticsPolicy.date(raw) }
            .onFailure { warnings+="Data non valida: "+label }.getOrNull()
        fun known(site:String)=site.isBlank() || site in sites || site==general
        fun scope(site:String)=site.ifBlank { general }
        val stock=runCatching { MaterialInventoryStore(context).use { it.list() } }
            .onFailure { warnings+="Magazzino non leggibile" }.getOrDefault(emptyList())
        safe("Lavorazioni") {
            JobsiteWorkflowStore(context).use { store ->
                (sites+general).forEach { site -> safe("Lavorazioni "+site) {
                    val all=store.tasks(site)
                    val plans=store.taskPlans(site)
                    suggestions[site]=QuickCapturePolicy.suggestions(all,site)
                    all.filter { QuickCapturePolicy.category(it) in LogisticsPolicy.categories }.forEach { raw ->
                        safe("Attività "+raw.title) {
                            val item=OperationsWorkflowPolicy.project(raw)
                            if(item.isOpen) {
                                val impediment=OperationalTemplatePolicy.impediment(raw,all,plans)
                                tasks[item.taskUuid]=item
                                rows+=LogisticsRow("workflow:"+item.taskUuid,site,LogisticsSection.ACTIONS,item.title,
                                    listOfNotNull(item.categoryLabel,raw.detail.take(300).takeIf{it.isNotBlank()},
                                        item.state.name,impediment).joinToString(" · "),item.plannedDate,
                                    sourceId=item.taskUuid,actionable=impediment==null && item.state!=OperationsExecutionState.BLOCKED)
                            }
                        }
                    }
                } }
            }
        }
        safe("Richieste e attrezzi") {
            ToolsStore(context).use { store ->
                store.requests().filter { known(it.jobsiteId) && it.status !in setOf("Consegnato","Rifiutato","Annullato") }.forEach { req ->
                    val match=if(req.kind==ResourceKind.MATERIAL) LogisticsPolicy.stockMatch(req.name,req.unit,stock) else null
                    rows+=LogisticsRow("request:"+req.ge360Id,scope(req.jobsiteId),LogisticsSection.PURCHASES,req.name,
                        listOfNotNull(qty(req.quantity)+" "+req.unit,req.status,req.note.take(200).takeIf{it.isNotBlank()},
                            match?.let { "Giacenza registrata: "+qty(it.stockQty)+" "+it.unit+" (non riservata)" }).joinToString(" · "),
                        supplier=match?.supplier?.trim()?.takeIf{it.isNotBlank()},urgent=req.urgent,sourceId=req.ge360Id)
                }
                jobs.forEach { job ->
                    store.jobResources(job.ge360Id).forEach { res ->
                        val match=if(res.kind==ResourceKind.MATERIAL) stock.filter { it.active && res.catalogGe360Id.isNotBlank() &&
                            it.catalogGe360Id==res.catalogGe360Id }.singleOrNull() else null
                        rows+=LogisticsRow("resource:"+res.ge360Id,job.ge360Id,LogisticsSection.TOOLS,res.name,
                            listOfNotNull(res.kind.name,qty(res.quantity)+" "+res.unit,"Stato registrato: "+res.status,
                                match?.location?.takeIf{it.isNotBlank()}?.let{"Ubicazione magazzino: "+it},
                                res.note.take(160).takeIf{it.isNotBlank()}).joinToString(" · "),
                            urgent=res.status in setOf("Mancante","Da comprare"),sourceId=res.ge360Id,
                            actionable=res.status in setOf("Da portare","Mancante","Da comprare","Comprato"))
                    }
                }
                store.tasks().filter { known(it.jobsiteId) && it.status !in setOf("Fatto","Annullato") }.forEach { task ->
                    rows+=LogisticsRow("team:"+task.ge360Id,scope(task.jobsiteId),LogisticsSection.TEAM,task.title,
                        listOf(task.type,task.status,task.assignedTo,task.description.take(200)).filter{it.isNotBlank()}.joinToString(" · "),
                        day(task.dueDate,task.title),urgent=task.priority>=2,sourceId=task.ge360Id)
                }
            }
        }
        safe("Furgone") {
            VanPreparationStore(context).list().filter { known(it.jobsiteId) && !it.completed }.forEach { plan ->
                rows+=LogisticsRow("van:"+plan.id,scope(plan.jobsiteId),LogisticsSection.VAN,"Preparare furgone",
                    "Ultima pianificazione: "+plan.toolCount+" attrezzi · "+plan.materialCount+" materiali · "+plan.missingCount+" mancanti",
                    day(plan.date,"furgone"),urgent=plan.missingCount>0,sourceId=plan.id)
            }
        }
        safe("FIR") {
            FirStore(context).use { store -> store.list().filter { known(it.jobsiteId) && it.status!=FirStore.STATUS_CLOSED }.forEach { fir ->
                rows+=LogisticsRow("fir:"+fir.ge360Id,scope(fir.jobsiteId),LogisticsSection.FIR,
                    "FIR "+fir.firNumber.ifBlank{"senza numero"},listOf(fir.status,fir.wasteDescription,fir.destinationPlant,
                        fir.issueDate.takeIf{it.isNotBlank()}?.let{"Emissione: "+it}.orEmpty()).filter{it.isNotBlank()}.joinToString(" · "),
                    sourceId=fir.ge360Id,actionable=false)
            } }
        }
        safe("DDT") {
            DocumentStore(context).use { store -> store.list().filter { known(it.jobsiteId) && it.type.equals("DDT",true) }.forEach { doc ->
                rows+=LogisticsRow("ddt:"+doc.ge360Id,scope(doc.jobsiteId),LogisticsSection.DDT,
                    "DDT "+doc.documentNumber.ifBlank{"senza numero"},
                    listOf(doc.supplier,doc.documentDate,"Documento registrato; consegna da verificare nel modulo originale").filter{it.isNotBlank()}.joinToString(" · "),
                    sourceId=doc.ge360Id,actionable=false)
            } }
        }
        stock.filter { it.active && it.isLow }.forEach { item ->
            rows+=LogisticsRow("stock:"+item.ge360Id,general,LogisticsSection.STOCK,item.name,
                "Giacenza "+qty(item.stockQty)+" "+item.unit+" · soglia "+qty(item.minQty)+" "+item.unit,
                supplier=item.supplier.trim().takeIf{it.isNotBlank()},sourceId=item.ge360Id)
        }
        if(rows.any { it.sourceId.isBlank() }) warnings+="Alcuni record non hanno UUID: apri gli archivi originali"
        val unique=rows.filter{it.sourceId.isNotBlank()}.groupBy{it.key}
        if(unique.any{it.value.size>1}) warnings+="UUID duplicati: verifica gli archivi originali"
        val capture=OperationsBoardRead(OperationsTodayPolicy.build(today,emptyList(),emptySet(),warnings),jobs,suggestions)
        return LogisticsRead(unique.values.filter{it.size==1}.map{it.single()},jobs,tasks,warnings.distinct(),capture)
    }
}
