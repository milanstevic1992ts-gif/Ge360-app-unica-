package it.edilmilan.ge360.backup

import org.json.JSONObject
import java.time.LocalDate

/** Additional STEP 70 gate before any archive mutation. No automatic remapping. */
internal object OperationsRestorePolicy {
    private fun rows(root:JSONObject?,name:String):List<JSONObject> {
        if(root==null || !root.has(name))return emptyList()
        val a=root.getJSONArray(name)
        return (0 until a.length()).map{a.getJSONObject(it)}
    }
    private fun keyed(rows:List<JSONObject>,key:(JSONObject)->String):Map<String,JSONObject> {
        val map=linkedMapOf<String,JSONObject>()
        rows.forEach{row->val id=key(row);require(id.isNotBlank() && map.put(id,row)==null){"Identità operativa mancante o duplicata"}}
        return map
    }
    private fun effective(old:JSONObject?,next:JSONObject?,field:String,replace:Boolean,key:(JSONObject)->String):Map<String,JSONObject> {
        val prior=keyed(rows(old,field),key)
        if(next==null)return prior
        val incoming=keyed(rows(next,field),key)
        if(replace && !next.has(field)) require(prior.isEmpty()) {"Backup precedente senza "+field+": sostituzione rifiutata"}
        return if(replace) incoming else prior+incoming
    }
    fun check(localWorkflow:String?,incomingWorkflow:String?,localDaily:String?,incomingDaily:String?,replace:Boolean) {
        val old=localWorkflow?.let(::JSONObject);val next=incomingWorkflow?.let(::JSONObject)
        val oldDaily=localDaily?.let(::JSONObject);val nextDaily=incomingDaily?.let(::JSONObject)
        val tasks=effective(old,next,"tasks",replace){it.getString("ge360Id")}
        val oldTasks=keyed(rows(old,"tasks")){it.getString("ge360Id")}
        val newTasks=keyed(rows(next,"tasks")){it.getString("ge360Id")}
        if(next!=null && replace) oldTasks.forEach{(id,row)->
            val candidate=newTasks[id] ?: return@forEach
            listOf("operationsDate","operationsOriginalDate","operationsEndDate","operationsDetails").forEach{field->
                require(!row.has(field) || row.isNull(field) || (candidate.has(field) && !candidate.isNull(field))){"Backup precedente senza dati operativi: sostituzione rifiutata"}
            }
            val raw=row.optString("operationsDetails","")
            if(raw.isNotBlank() && it.edilmilan.ge360.centrocantiere.QuickTaskDetails.decode(raw).series!=null) {
                val replacement=candidate.optString("operationsDetails","")
                require(replacement.isNotBlank() && it.edilmilan.ge360.centrocantiere.QuickTaskDetails.decode(replacement).series==it.edilmilan.ge360.centrocantiere.QuickTaskDetails.decode(raw).series) { "Backup precedente senza identità serie" }
            }
            if(raw.isNotBlank() && it.edilmilan.ge360.centrocantiere.QuickTaskDetails.decode(raw).materialAmounts.isNotEmpty()) {
                val replacement=candidate.optString("operationsDetails","")
                require(replacement.isNotBlank() && JSONObject(replacement).has("materialAmounts")) { "Backup precedente senza quantità materiali: sostituzione rifiutata" }
            }
        }
        tasks.values.forEach{row->
            require(row.getString("jobsiteId").isNotBlank())
            listOf("operationsDate","operationsOriginalDate","operationsEndDate").forEach{field->
                if(row.has(field) && !row.isNull(field))row.getString(field).takeIf{it.isNotEmpty()}?.let{LocalDate.parse(it)}
            }
        }
        tasks.values.forEach { row ->
            if(row.has("operationsDetails") && !row.isNull("operationsDetails")) {
                val date=row.optString("operationsDate","").takeIf { it.isNotBlank() }?.let(LocalDate::parse)
                it.edilmilan.ge360.centrocantiere.QuickTaskDetails.decode(row.getString("operationsDetails")).validate(date)
            }
            val end=row.optString("operationsEndDate","").takeIf { it.isNotBlank() }?.let(LocalDate::parse)
            if(end!=null) {
                val start=LocalDate.parse(row.getString("operationsDate"))
                require(end>=start && java.time.temporal.ChronoUnit.DAYS.between(start,end)<=365) {"Intervallo operativo non valido"}
            }
        }
        val plans=effective(old,next,"taskPlans",replace){it.getString("taskGe360Id")}
        effective(old,next,"operationalTemplates",replace){it.getString("uuid")}
        val edges=plans.mapValues{(id,plan)->
            val task=tasks[id] ?: error("Piano senza attività")
            val site=task.getString("jobsiteId")
            require(plan.getString("jobsiteId")==site)
            require(plan.getInt("plannedWorkdays") in 0..260)
            val a=plan.getJSONArray("predecessorIds")
            val deps=(0 until a.length()).map{a.getString(it)}
            require(deps.distinct().size==deps.size && id !in deps)
            // Existing legacy plans may already have dangling links. Never accept new managed ones.
            if(task.optString("templateId").startsWith("operations-template:"))require(deps.all{tasks[it]?.optString("jobsiteId")==site}){"Dipendenza operativa mancante o di altro cantiere"}
            deps.filter{it in plans}
        }
        // Iterative Kahn traversal, bounded by graph size, no recursion on imported data.
        val remaining=edges.mapValues{it.value.size}.toMutableMap()
        val dependents=mutableMapOf<String,MutableList<String>>()
        edges.forEach{(id,deps)->deps.forEach{dependents.getOrPut(it){mutableListOf()}.add(id)}}
        val queue=java.util.ArrayDeque<String>()
        remaining.filterValues{it==0}.keys.forEach{queue.add(it)}
        var visited=0
        while(queue.isNotEmpty()){
            val id=queue.removeFirst();visited++
            dependents[id].orEmpty().forEach{dependent->
                val n=remaining.getValue(dependent)-1;remaining[dependent]=n;if(n==0)queue.add(dependent)
            }
        }
        require(visited==plans.size){"Dipendenze circolari nel backup"}
        val people=effective(oldDaily,nextDaily,"personnel",replace){it.getString("ge360Id")}
        val crews=effective(oldDaily,nextDaily,"crewPresets",replace){it.getString("uuid")}
        crews.values.forEach{crew->
            val a=crew.getJSONArray("memberIds");val members=(0 until a.length()).map{a.getString(it)}
            require(members.isNotEmpty() && members.distinct().size==members.size && members.all{it in people}){"Squadra con identità non presente o duplicata"}
        }
        val availability=effective(oldDaily,nextDaily,"crewAvailability",replace){
            it.getString("personnelId")+"|"+LocalDate.parse(it.getString("date"))
        }
        availability.values.forEach{row->
            require(row.getString("personnelId") in people && row.getInt("capacityMinutes") in 0..1440){"Disponibilità personale incoerente"}
        }
    }
}
