package it.edilmilan.ge360

import android.content.Context
import it.edilmilan.ge360.FieldOrder.Action
import it.edilmilan.ge360.FieldOrder.Order
import it.edilmilan.ge360.FieldOrder.Shelf
import it.edilmilan.ge360.FieldOrder.Site
import it.edilmilan.ge360.attrezzi.JobResource
import it.edilmilan.ge360.attrezzi.ResourceKind
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.centrocantiere.WorkflowStatuses
import it.edilmilan.ge360.centrocantiere.WorkflowTask
import it.edilmilan.ge360.home.HomeJarvisChatView.Choice
import it.edilmilan.ge360.home.HomeJarvisChatView.Reply
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Jarvis fa da segretaria: scrive nelle liste dei cantieri quello che Milan dice, lo toglie, lo spunta.
 * Esegue subito e lascia «Annulla»: in cantiere una conferma ogni volta è di troppo. Mai sul thread principale.
 */
internal object Secretary {
    private const val SAME_SITE_MS = 5 * 60_000L
    private var lastSite: Pair<String, Long>? = null
    private var lastUndo: (() -> Unit)? = null
    private val undoWords = Regex("^(?:no )?(?:annulla|sbagliato|ho sbagliato|torna indietro)(?: tutto)?$")
    private val dayName = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ITALIAN)

    /** Null quando non è un ordine: allora tocca all'assistente. */
    fun handle(context: Context, spoken: String): Reply? {
        if (undoWords.matches(spoken.trim().lowercase(Locale.ITALIAN).trimEnd('.', '!'))) {
            val undo = lastUndo ?: return Reply("Non ho niente da annullare.")
            undo()
            return Reply("Annullato.")
        }
        val records = ErrandStore.sites(context)
        val orders = read(context, spoken, records).ifEmpty { return null }
        return join(orders.map { perform(context, it, records) })
    }

    /** Una frase mandata da ULTRON: solo se è chiara, perché qui non c'è nessuno a cui chiedere. */
    fun fromAssistant(context: Context, sentence: String): Pair<Boolean, String> {
        val records = ErrandStore.sites(context)
        val orders = read(context, sentence, records)
        val clear = orders.isNotEmpty() && orders.all { it.action != Action.SHOW && !it.everything && !it.siteUnknown && (it.sites.size == 1 || it.sites.isEmpty() && it.shelf == Shelf.TODO) }
        if (!clear) return false to "Non chiaro: serve un cantiere preciso e una cosa sola"
        val reply = join(orders.map { perform(context, it, records) })
        return reply.actions.isEmpty() to reply.text
    }

    private fun read(context: Context, text: String, records: List<JobsiteRecord>) =
        FieldOrder.parse(text, records.map { Site(it.ge360Id, ErrandStore.label(it), listOf(it.address, it.title, it.clientName, it.code)) }, known(context), SiteDayStore.today())

    /** I nomi del suo catalogo e dei pacchetti: la dettatura storpiata torna al nome giusto. */
    private fun known(context: Context): Map<String, SiteDayPlanner.Kind> = ToolsStore(context).use { it.catalog() }
        .filter { '/' !in it.name }.associate { SiteDayPlanner.normalize(it.name) to if (it.kind == ResourceKind.TOOL) SiteDayPlanner.Kind.TOOL else SiteDayPlanner.Kind.MATERIAL } + SiteDayStore.knownNames(context)

    private fun join(replies: List<Reply>): Reply {
        val undos = replies.mapNotNull { it.undo }
        val undo: (() -> Unit)? = if (undos.isEmpty()) null else ({ undos.asReversed().forEach { it() }; lastUndo = null })
        if (undo != null) lastUndo = undo
        return Reply(replies.joinToString("\n") { it.text }, replies.flatMap { it.actions }, undo)
    }

    private fun perform(context: Context, order: Order, records: List<JobsiteRecord>): Reply {
        val named = order.sites.mapNotNull { site -> records.firstOrNull { it.ge360Id == site.id } }
        return when (order.action) {
            Action.SHOW -> if (named.size > 1 || order.siteUnknown) which(context, order, named.ifEmpty { records }) else show(context, order, named.ifEmpty { records }, named.isNotEmpty())
            Action.ADD -> {
                if (named.size == 1) return add(context, order, named.single())
                if (named.isEmpty() && !order.siteUnknown && order.shelf == Shelf.TODO) return general(context, order)
                val recent = lastSite?.takeIf { named.isEmpty() && !order.siteUnknown && System.currentTimeMillis() - it.second < SAME_SITE_MS }?.let { (id, _) -> records.firstOrNull { it.ge360Id == id } }
                if (recent != null) add(context, order, recent) else which(context, order, named.ifEmpty { records })
            }
            Action.REMOVE, Action.DONE -> if (order.siteUnknown) which(context, order, records) else change(context, order, named.ifEmpty { records })
        }
    }

    private fun which(context: Context, order: Order, among: List<JobsiteRecord>): Reply {
        if (among.isEmpty()) return Reply("Non hai cantieri aperti: aprine uno e riprova.")
        return Reply(if (order.siteUnknown) "Quel cantiere non lo trovo. Quale?" else "Per quale cantiere?", among.take(MAX_CHOICES).map { site ->
            val chosen = order.copy(sites = listOf(Site(site.ge360Id, ErrandStore.label(site), emptyList())), siteUnknown = false)
            Choice(ErrandStore.label(site)) { join(listOf(perform(context, chosen, listOf(site)))) }
        })
    }

    // --- scrivere -----------------------------------------------------------------------------------------------------

    private fun add(context: Context, order: Order, site: JobsiteRecord): Reply {
        lastSite = site.ge360Id to System.currentTimeMillis()
        val place = ErrandStore.label(site)
        if (order.shelf == Shelf.TODO) {
            val task = JobsiteWorkflowStore(context).use { it.addTodo(site, order.title, JobsiteTodoPolicy.PHASE_PRACTICAL, order.due) }
            ErrandStore.plan(context, listOf(task.ge360Id), order.due)
            return Reply("$place${whenIs(order.due)}: ${order.title}. ${promise(order.due)}", undo = { drop(context, task) })
        }
        val before = ToolsStore(context).use { it.jobResources(site.ge360Id) }
        fun same(name: String) = before.firstOrNull { SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(name) }
        // «aggiungi la colla» quando ce ne sono già tre sacchi in lista: restano tre.
        val needs = order.needs.map { need -> same(need.name)?.takeIf { need.quantity == 1.0 && need.unit == "pz" && open(it) }?.let { need.copy(quantity = it.quantity, unit = it.unit) } ?: need }
        SiteDayStore.addNeeds(context, site, needs)
        val rows = ToolsStore(context).use { it.jobResources(site.ge360Id) }
        val ids = needs.mapNotNull { need -> rows.firstOrNull { SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(need.name) } }
        ErrandStore.plan(context, ids.map { it.ge360Id }, order.due)
        val text = listOf(true to "da comprare", false to "da portare").mapNotNull { (buy, label) ->
            needs.filter { it.buy == buy }.takeIf { it.isNotEmpty() }?.joinToString(", ", "$label ") { named(it.name, it.quantity, it.unit) } }.joinToString("; ")
        return Reply("$place${whenIs(order.due)}: $text. ${promise(order.due)}", undo = {
            ErrandStore.forget(context, ids.map { it.ge360Id })
            needs.forEach { need ->
                val old = same(need.name)
                if (old != null) SiteDayStore.restore(context, old)
                else ids.firstOrNull { SiteDayPlanner.normalize(it.name) == SiteDayPlanner.normalize(need.name) }?.let { SiteDayStore.removeNeed(context, site.ge360Id, it.id) }
            }
        })
    }

    private fun general(context: Context, order: Order): Reply {
        val task = ErrandStore.general(context, order.title, order.due)
        ErrandStore.plan(context, listOf(task.ge360Id), order.due)
        return Reply("Segnato${whenIs(order.due)}: ${order.title}. ${promise(order.due)}", undo = { drop(context, task) })
    }

    private fun drop(context: Context, task: WorkflowTask) {
        ErrandStore.forget(context, listOf(task.ge360Id))
        JobsiteWorkflowStore(context).use { store -> store.tasks(task.jobsiteId).firstOrNull { it.ge360Id == task.ge360Id }?.let(store::deleteTask) }
    }

    // --- togliere e spuntare ------------------------------------------------------------------------------------------

    private class Row(val site: JobsiteRecord, val name: String, val resource: JobResource? = null, val task: WorkflowTask? = null)

    private fun open(row: JobResource) = SiteDayPlanner.stateOf(row.status) in setOf(SiteDayPlanner.State.TO_LOAD, SiteDayPlanner.State.TO_BUY, SiteDayPlanner.State.MISSING)

    private fun rows(context: Context, sites: List<JobsiteRecord>): List<Row> {
        val places = sites + JobsiteRecord(ge360Id = ErrandStore.GENERAL, title = "Promemoria")
        return ToolsStore(context).use { tools -> places.flatMap { site -> tools.jobResources(site.ge360Id).filter(::open).map { Row(site, it.name, resource = it) } } } +
            places.flatMap { site -> ErrandStore.todos(context, site.ge360Id).map { Row(site, it.title, task = it) } }
    }

    private fun change(context: Context, order: Order, sites: List<JobsiteRecord>): Reply {
        val here = order.sites.size == 1
        val rows = rows(context, sites).filter { !here || it.site.ge360Id != ErrandStore.GENERAL }
        if (order.everything) {
            if (!here) return which(context, order, sites)
            if (rows.isEmpty()) return Reply("${ErrandStore.label(sites.single())}: la lista è già vuota.")
            val label = if (order.action == Action.REMOVE) "Tolgo" else "Segno come fatte"
            return Reply("$label ${rows.size} cose da ${ErrandStore.label(sites.single())}: ${rows.joinToString(", ") { it.name }}?",
                listOf(Choice("Sì, ${rows.size} cose") { join(rows.map { apply(context, order.action, it) }) }))
        }
        val wanted = order.needs.map { it.name }.ifEmpty { listOf(order.words) }
        return join(wanted.map { name ->
            // Le cose dette insieme («colla e scala») si cercano una per una; se no vale la frase intera.
            val found = FieldOrder.pick(name, rows) { it.name }
            val same = found.map { it.name + it.site.ge360Id }.distinct()
            when {
                found.isEmpty() -> Reply("«$name» non c'è nelle liste" + (if (here) " di ${ErrandStore.label(sites.single())}" else "") + ".")
                same.size == 1 -> apply(context, order.action, found.first())
                else -> Reply(if (order.action == Action.REMOVE) "Quale tolgo?" else "Quale hai preso?",
                    found.take(MAX_CHOICES).map { row -> Choice(row.name + " · " + ErrandStore.label(row.site)) { join(listOf(apply(context, order.action, row))) } })
            }
        })
    }

    private fun apply(context: Context, action: Action, row: Row): Reply {
        val place = ErrandStore.label(row.site)
        lastSite = row.site.ge360Id.takeIf { it != ErrandStore.GENERAL }?.let { it to System.currentTimeMillis() } ?: lastSite
        row.task?.let { task ->
            val status = if (action == Action.REMOVE) WorkflowStatuses.NOT_NEEDED else WorkflowStatuses.DONE
            fun set(value: String) = JobsiteWorkflowStore(context).use { store -> store.tasks(task.jobsiteId).firstOrNull { it.ge360Id == task.ge360Id }?.let { store.updateStatus(it, value) } }
            set(status)
            return Reply((if (action == Action.REMOVE) "Tolto" else "Fatto") + ": ${row.name}, $place.", undo = { set(WorkflowStatuses.TODO) })
        }
        val resource = checkNotNull(row.resource)
        val before = resource.copy()
        val buy = SiteDayPlanner.stateOf(resource.status) != SiteDayPlanner.State.TO_LOAD
        if (action == Action.REMOVE) SiteDayStore.removeNeed(context, row.site.ge360Id, resource.id) else SiteDayStore.taken(context, resource, true, buy)
        return Reply((if (action == Action.REMOVE) "Tolto" else if (buy) "Comprato" else "Preso") + ": ${row.name}, $place.", undo = { SiteDayStore.restore(context, before) })
    }

    // --- leggere ------------------------------------------------------------------------------------------------------

    private fun show(context: Context, order: Order, sites: List<JobsiteRecord>, one: Boolean): Reply {
        val parts = sites.mapNotNull { site ->
            val rows = rows(context, listOf(site)).filter { it.site.ge360Id == site.ge360Id }
            fun list(label: String, shelf: Shelf, keep: (Row) -> Boolean) = if (order.shelf != Shelf.ANY && order.shelf != shelf) null
                else rows.filter(keep).takeIf { it.isNotEmpty() }?.joinToString(", ", "$label ") { row -> row.resource?.let { named(it.name, it.quantity, it.unit) } ?: row.name }
            val text = listOfNotNull(
                list("da portare", Shelf.BRING) { it.resource != null && SiteDayPlanner.stateOf(it.resource.status) == SiteDayPlanner.State.TO_LOAD },
                list("da comprare", Shelf.BUY) { it.resource != null && SiteDayPlanner.stateOf(it.resource.status) != SiteDayPlanner.State.TO_LOAD },
                list("da fare", Shelf.TODO) { it.task != null }).joinToString("; ")
            if (text.isEmpty()) null else ErrandStore.label(site) + ": " + text + "."
        }
        return Reply(parts.joinToString("\n").ifEmpty { if (one) "${ErrandStore.label(sites.single())}: niente in lista." else "Niente in lista." })
    }

    private fun named(name: String, quantity: Double, unit: String) =
        if (quantity == 1.0 && unit == "pz") name.lowercase(Locale.ITALIAN) else "${name.lowercase(Locale.ITALIAN)} (${SiteDayPlanner.number(quantity)} $unit)"

    private fun whenIs(due: LocalDate?): String = when (due) {
        null -> ""
        SiteDayStore.today() -> ", oggi"
        SiteDayStore.today().plusDays(1) -> ", domani"
        else -> ", " + due.format(dayName)
    }

    private fun promise(due: LocalDate?) = if (due == null) "È in checklist: te lo ricordo finché non l'hai preso." else "Te lo ricordo e poi ti chiedo."
    private const val MAX_CHOICES = 8
}
