package it.edilmilan.ge360.centrocantiere

import android.content.Context
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.attrezzi.MaterialInventoryStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.galleria.GalleryStore

object QuickTaskReferences {
    fun people(context:Context)=DailyStore(context).use { it.personnel(activeOnly=true).map { p -> p.ge360Id to p.name } }.filter { it.first.isNotBlank() }
    fun materials(context:Context)=MaterialInventoryStore(context).use { it.list().filter { m -> m.active }.map { m -> m.ge360Id to (m.name+" · "+m.unit) } }.filter { it.first.isNotBlank() }
    fun documents(context:Context,site:String)=if(site.isBlank() || site==QuickCapturePolicy.GENERAL_SCOPE) emptyList() else
        DocumentStore(context).use { it.forJobsite(site).map { d -> d.ge360Id to listOf(d.type,d.documentNumber,d.supplier).filter { s -> s.isNotBlank() }.joinToString(" · ") } }.filter { it.first.isNotBlank() }
    fun photos(context:Context,site:String)=if(site.isBlank() || site==QuickCapturePolicy.GENERAL_SCOPE) emptyList() else
        GalleryStore(context).use { it.list(jobsiteId=site).map { p -> p.ge360Id to p.fileName.ifBlank { p.phase } } }.filter { it.first.isNotBlank() }
    fun verify(context:Context,site:String,details:QuickTaskDetails) {
        fun check(ids:List<String>,options:()->List<Pair<String,String>>) {
            if(ids.isNotEmpty()) require(options().map { it.first }.toSet().containsAll(ids)) { "Un riferimento non è più disponibile" }
        }
        check(details.personnelIds){people(context)}
        check(details.materialIds){materials(context)}
        if(details.materialAmounts.isNotEmpty()) MaterialInventoryStore(context).use { store ->
            details.materialAmounts.forEach { (id,amount) ->
                val material=store.findByGe360(id)
                require(material!=null && material.active && material.unit==amount.unit) { "Unità materiale cambiata" }
            }
        }
        check(details.documentIds){documents(context,site)}
        check(details.photoIds){photos(context,site)}
    }
}
