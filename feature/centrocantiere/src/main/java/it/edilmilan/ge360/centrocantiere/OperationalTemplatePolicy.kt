package it.edilmilan.ge360.centrocantiere

import java.util.Locale
import java.util.UUID

/** An editable recipe, never a second checklist. Durations are optional operator inputs. */
data class OperationalTemplateStep(val spec: WorkflowTaskTemplate, val days: Int = 0,
    val technicalCheck: Boolean = false)
data class OperationalTemplate(val uuid: String, val title: String, val steps: List<OperationalTemplateStep>,
    val sequential: Boolean = true, val revision: Long = 0)
data class TemplateApplication(val tasks: List<WorkflowTask>, val plans: List<WorkflowTaskPlan>)

object OperationalTemplatePolicy {
    const val PREFIX = "operations-template:"
    const val TECH_PHASE = "Verifica tecnica"
    fun managed(task: WorkflowTask) = task.templateId.startsWith(PREFIX)
    fun normalize(title: String) = title.trim().lowercase(Locale.ITALY)
        .replace(Regex("[^a-z0-9àèéìòù]+")," ").trim()

    fun validate(model: OperationalTemplate) {
        require(model.uuid.isNotBlank() && model.title.isNotBlank() && model.title.length <= 100)
        require(model.steps.size in 1..80) { "Da 1 a 80 lavorazioni" }
        val names = model.steps.map { normalize(it.spec.title) }
        require(names.all { it.isNotBlank() } && names.distinct().size == names.size) { "Titoli vuoti o duplicati" }
        require(model.steps.all { it.spec.title.length <= 180 && it.spec.detail.length <= 2000 &&
            it.spec.phase.length <= 100 && it.days in 0..260 }) { "Dati lavorazione fuori limite" }
    }

    fun conflicts(model: OperationalTemplate, existing: List<WorkflowTask>): List<String> {
        val names = existing.map { normalize(it.title) }.toSet()
        return model.steps.map { it.spec.title }.filter { normalize(it) in names }
    }

    fun materialize(model: OperationalTemplate, site: String, workType: String, existing: List<WorkflowTask>,
                    startOrder: Int, id: () -> String = { UUID.randomUUID().toString() }): TemplateApplication {
        validate(model)
        require(site.isNotBlank() && existing.all { it.jobsiteId == site })
        require(conflicts(model,existing).isEmpty()) { "Lavorazioni già presenti: personalizza il modello prima di applicarlo" }
        require(startOrder <= Int.MAX_VALUE - model.steps.size * 10)
        val rows = model.steps.mapIndexed { i, step ->
            val spec = step.spec
            WorkflowTask(ge360Id=id(),jobsiteId=site,workType=workType,templateId=PREFIX+model.uuid,
                phase=if(step.technicalCheck) TECH_PHASE else spec.phase,sortOrder=startOrder+(i+1)*10,
                title=spec.title.trim(),detail=spec.detail.trim(),source=WorkflowSources.STANDARD,
                workPackId=spec.workPackId,photoRequired=spec.photoRequired,documentRequired=spec.documentRequired)
        }
        require(rows.all { it.ge360Id.isNotBlank() } && rows.map { it.ge360Id }.distinct().size==rows.size)
        val plans = rows.mapIndexed { i, task ->
            WorkflowTaskPlan(task.ge360Id,site,model.steps[i].days,
                if(model.sequential && i>0) listOf(rows[i-1].ge360Id) else emptyList(),
                if(model.steps[i].technicalCheck) "Verifica reale obbligatoria; nessuna attesa calcolata automaticamente" else "")
        }
        return TemplateApplication(rows,plans)
    }

    /** Build the read-only dependency index once per site, not once per task. */
    fun impediments(rows:List<WorkflowTask>,plans:List<WorkflowTaskPlan>):Map<String,String?> {
        val tasks=rows.groupBy { it.jobsiteId }.mapValues { (_,items) -> items.associateBy { it.ge360Id } }
        val planIndex=plans.groupBy { it.jobsiteId to it.taskGe360Id }
        return rows.filter(::managed).associate { task -> task.ge360Id to
            indexedImpediment(task,tasks[task.jobsiteId].orEmpty(),planIndex[task.jobsiteId to task.ge360Id]?.singleOrNull()) }
    }

    /** Fail closed for managed tasks if their local plan was lost or never synchronized. */
    fun impediment(task: WorkflowTask, rows: List<WorkflowTask>, plans: List<WorkflowTaskPlan>): String? {
        if(!managed(task)) return null
        return indexedImpediment(task,rows.filter { it.jobsiteId==task.jobsiteId }.associateBy { it.ge360Id },
            plans.singleOrNull { it.taskGe360Id==task.ge360Id && it.jobsiteId==task.jobsiteId })
    }

    private fun indexedImpediment(task:WorkflowTask,byId:Map<String,WorkflowTask>,plan:WorkflowTaskPlan?):String? {
        if(plan==null)return "Piano del modello non disponibile: verifica le dipendenze"
        val waiting = plan.predecessorIds.map { id ->
            val previous = byId[id] ?: return "Predecessore non presente: verifica il piano"
            if(previous.status == WorkflowStatuses.DONE ||
                (previous.status == WorkflowStatuses.NOT_NEEDED && previous.phase != TECH_PHASE)) null else previous.title
        }.filterNotNull()
        return if(waiting.isEmpty()) null else "Prima completa: "+waiting.joinToString(", ")
    }

    fun requireTransition(task: WorkflowTask, target: String, rows: List<WorkflowTask>, plans: List<WorkflowTaskPlan>) {
        if(!managed(task) || task.status == target) return
        if(target==WorkflowStatuses.IN_PROGRESS || target==WorkflowStatuses.DONE) {
            require(impediment(task,rows,plans)==null) { impediment(task,rows,plans) ?: "Dipendenza non risolta" }
        }
        if(target==WorkflowStatuses.NOT_NEEDED && task.phase==TECH_PHASE)
            error("Verifica tecnica: conferma il controllo reale prima di proseguire")
        if(task.status==WorkflowStatuses.DONE && target!=WorkflowStatuses.DONE) {
            require(plans.none { p -> task.ge360Id in p.predecessorIds &&
                rows.any { it.ge360Id==p.taskGe360Id && it.status in setOf(WorkflowStatuses.IN_PROGRESS,WorkflowStatuses.DONE) } }) {
                "Riapri prima le attività successive già iniziate o concluse"
            }
        }
    }

    private fun step(title:String,phase:String="Lavorazioni",check:Boolean=false) =
        OperationalTemplateStep(WorkflowTaskTemplate(phase,title,
            if(check) "Controllare il supporto secondo il prodotto e le condizioni reali; spuntare soltanto a verifica avvenuta." else ""),technicalCheck=check)

    fun builtIns(): List<OperationalTemplate> = WorkflowTemplates.ALL.map { model ->
        OperationalTemplate(model.id,model.title,model.tasks.map { OperationalTemplateStep(it) })
    } + listOf(
        OperationalTemplate("rasatura-pittura","Rasatura e pitturazione",listOf(
            step("Proteggere pavimenti e serramenti","Preparazione"),step("Preparare il supporto"),
            step("Montare paraspigoli"),step("Applicare rasatura"),step("Verificare asciugatura rasatura",check=true),
            step("Levigare superfici"),step("Applicare fissativo"),step("Verificare asciugatura fissativo",check=true),
            step("Applicare pittura"),step("Ritocchi e pulizia finale"))),
        OperationalTemplate("spc-lvt","Pavimento SPC / LVT",listOf(
            step("Verificare supporto e quote"),step("Preparare e livellare il fondo"),
            step("Verificare maturazione e idoneità del fondo",check=true),step("Posare pavimento"),
            step("Montare battiscopa e profili"),step("Controllo finale"))),
        OperationalTemplate("bagno-impermeabilizzazione","Impermeabilizzazione bagno",listOf(
            step("Verificare supporto e pendenze"),step("Preparare angoli, bandelle e scarichi"),
            step("Applicare impermeabilizzazione"),step("Verificare maturazione e continuità impermeabilizzazione",check=true),
            step("Autorizzare la posa dei rivestimenti")))
    )
}
