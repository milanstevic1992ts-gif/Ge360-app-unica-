package it.edilmilan.ge360.backup

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Preflight of incoming and retained records. No automatic UUID reassignment. */
internal object RestoreGraphV11 {
    data class Data(val links: RestoreLinksV10.Snapshot, val daily: String?, val finances: String)
    private val uuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private fun key(value: String) = if (uuid.matches(value)) value.lowercase(Locale.ROOT) else value
    private fun id(row: JSONObject): String {
        val camel = row.optString("ge360Id")
        val snake = row.optString("ge360_id")
        require(camel.isBlank() || snake.isBlank() || camel == snake) { "Identificativi UUID contraddittori" }
        return camel.ifBlank { snake }
    }
    private fun rows(root: JSONObject, field: String): List<JSONObject> {
        if (!root.has(field)) return emptyList()
        val a = root.getJSONArray(field)
        return (0 until a.length()).map { a.getJSONObject(it) }
    }
    private fun verifyIds(records: List<JSONObject>, kind: String) {
        val seen = hashSetOf<String>()
        records.forEach {
            val value = id(it)
            require(value == value.trim()) { "Identificativo con spazi: $kind" }
            if (value.isNotEmpty()) require(seen.add(key(value))) { "Identificativo duplicato: $kind" }
        }
    }
    private fun mergeRows(old: List<JSONObject>, incoming: List<JSONObject>, kind: String,
                          combine: (JSONObject, JSONObject) -> JSONObject = { _, next -> next }): List<JSONObject> {
        verifyIds(old, kind)
        verifyIds(incoming, kind)
        val merged = old.toMutableList()
        val positions = old.mapIndexedNotNull { i, row -> id(row).takeIf { it.isNotBlank() }?.let { key(it) to i } }.toMap()
        incoming.forEach { row ->
            val value = id(row)
            val index = if (value.isBlank()) null else positions[key(value)]
            if (index == null) merged.add(row)
            else {
                require(id(old[index]) == value) { "Conflitto maiuscole/minuscole UUID: $kind" }
                merged[index] = combine(old[index], row)
            }
        }
        return merged
    }
    private fun module(old: String?, incoming: String?, replace: Boolean, vararg fields: String): String? {
        if (incoming == null) return old
        val next = JSONObject(incoming)
        val previous = old?.let(::JSONObject) ?: JSONObject()
        fields.forEach { field ->
            val incomingRows = rows(next, field)
            // These two legacy sidecars survive a replace when absent.
            val preserved = !next.has(field) && field in setOf("factualTimeline", "workBindings")
            val oldRows = if (replace && !preserved) emptyList() else rows(previous, field)
            val combined = mergeRows(oldRows, incomingRows, field) { a, b ->
                if (field == "floorPlans") {
                    JSONObject(b.toString()).put("rooms",
                        JSONArray(mergeRows(rows(a, "rooms"), rows(b, "rooms"), "stanze") { oldRoom, newRoom ->
                            if (!newRoom.has("walls")) JSONObject(newRoom.toString()).put("walls", JSONArray(rows(oldRoom, "walls")))
                            else newRoom
                        }))
                } else b
            }
            next.put(field, JSONArray(combined))
        }
        return next.toString()
    }

    fun check(incoming: Data, local: Data, replace: Boolean): RestoreLinksV10.Report {
        val i = incoming.links
        val l = local.links
        val incomingClients = JSONObject(i.clients)
        incomingClients.getJSONArray("clients")
        // Numeric IDs are only a temporary mapping for relationship history
        // inside this specific archive. They must never identify two clients.
        val backupIds = hashSetOf<Long>()
        rows(incomingClients, "clients").forEach { row ->
            val number = row.optLong("backupId", 0)
            if (number > 0) require(backupIds.add(number)) { "ID locale cliente ambiguo nel backup" }
        }
        JSONObject(i.jobs).getJSONArray("jobsites")
        JSONObject(i.estimates).getJSONArray("estimates")
        JSONObject(incoming.finances).getJSONArray("transactions")
        val effective = RestoreLinksV10.Snapshot(
            clients = requireNotNull(module(l.clients, i.clients, replace, "clients", "factualTimeline")),
            jobs = requireNotNull(module(l.jobs, i.jobs, replace, "jobsites", "progressItems", "milestones", "progressSnapshots")),
            estimates = requireNotNull(module(l.estimates, i.estimates, replace, "estimates")),
            scanner = requireNotNull(module(l.scanner, i.scanner, replace, "documents")),
            gallery = requireNotNull(module(l.gallery, i.gallery, replace, "photos")),
            floorPlans = module(l.floorPlans, i.floorPlans, replace, "floorPlans", "workBindings"),
            jobsiteArchive = module(l.jobsiteArchive, i.jobsiteArchive, replace, "files", "memos")
        )
        val daily = module(local.daily, incoming.daily, replace, "personnel", "assignments", "sessions", "reports")
        val finances = requireNotNull(module(local.finances, incoming.finances, replace, "transactions"))
        val base = RestoreLinksV10.check(effective, replaceAll = true)
        val jobs = rows(JSONObject(effective.jobs), "jobsites").associateBy(::id)
        val clients = rows(JSONObject(effective.clients), "clients").associateBy(::id)
        val estimates = rows(JSONObject(effective.estimates), "estimates")
        val items = estimates.flatMap { rows(it, "items") }
        verifyIds(items, "voci di tutti i preventivi")
        val expenses = rows(JSONObject(finances), "transactions")
        verifyIds(expenses, "spese")
        val expenseById = expenses.associateBy(::id)
        var checked = base.checkedLinks
        var historical = base.historicalLinksSkipped
        var records = base.checkedRecords
        fun link(value: String, available: Set<String>, kind: String) {
            if (value.isBlank()) return
            require(value == value.trim()) { "Riferimento con spazi: $kind" }
            if (!uuid.matches(value)) {
                historical++
                return
            }
            checked++
            require(value in available) { "Riferimento UUID non presente: $kind" }
        }
        fun job(value: String) = link(value, jobs.keys, "cantiere")
        rows(JSONObject(effective.jobs), "progressSnapshots").forEach { job(it.optString("jobsiteId")) }
        rows(JSONObject(effective.clients), "factualTimeline").forEach { event ->
            link(event.optString("clientGe360Id"), clients.keys, "cliente della cronologia")
            job(event.optString("jobsiteGe360Id"))
        }
        records += items.size
        expenses.forEach { expense ->
            if (!expense.optString("scope").equals("private", true)) job(expense.optString("jobsite_id"))
        }
        records += expenses.size
        rows(JSONObject(effective.scanner), "documents").forEach { document ->
            val expenseId = document.optString("expense_ge360_id")
            link(expenseId, expenseById.keys, "spesa associata al documento")
            val expenseJob = expenseById[expenseId]?.optString("jobsite_id").orEmpty()
            val documentJob = document.optString("jobsite_id")
            if (uuid.matches(expenseJob) && uuid.matches(documentJob)) {
                checked++
                require(expenseJob == documentJob) { "Documento e spesa appartengono a cantieri diversi" }
            }
        }
        daily?.let {
            val root = JSONObject(it)
            val people = rows(root, "personnel")
            verifyIds(people, "personale")
            val personIds = people.map(::id).toSet()
            val names = hashMapOf<String, String>()
            people.forEach { person ->
                val name = person.optString("name").trim().lowercase(Locale.ROOT)
                val personId = id(person)
                if (name.isNotBlank() && personId.isNotBlank()) {
                    val previous = names.put(name, personId)
                    require(previous == null || previous == personId) { "Identità personale in conflitto" }
                }
            }
            listOf("sessions", "assignments", "reports").forEach { field ->
                val data = rows(root, field)
                verifyIds(data, field)
                records += data.size
                val naturalKeys = hashSetOf<List<String>>()
                data.forEach { row ->
                    job(row.optString("jobsiteId"))
                    if (field != "reports") link(row.optString("personnelId"), personIds, "persona")
                    if (field != "sessions") {
                        val natural = if (field == "reports") listOf(row.optString("jobsiteId"), row.optString("workDate"))
                        else listOf(row.optString("personnelId"), row.optString("jobsiteId"), row.optString("workDate"))
                        if (natural.all { value -> value.isNotBlank() }) {
                            require(naturalKeys.add(natural)) { "Identità giornaliera in conflitto: $field" }
                        }
                    }
                }
            }
            records += people.size
        }
        effective.floorPlans?.let {
            val plans = rows(JSONObject(it), "floorPlans")
            val rooms = plans.flatMap { plan -> rows(plan, "rooms") }
            verifyIds(rooms, "stanze di tutti i rilievi")
            val walls = rooms.flatMap { room -> rows(room, "walls") }
            verifyIds(walls, "pareti di tutti i rilievi")
            records += rooms.size + walls.size
        }
        return RestoreLinksV10.Report(checked, records, historical)
    }
}
