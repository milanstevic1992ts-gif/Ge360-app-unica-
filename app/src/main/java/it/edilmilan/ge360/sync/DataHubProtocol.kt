package it.edilmilan.ge360.sync

import org.json.JSONObject

/** Fail closed: an HTTP 2xx is not a module acknowledgement. */
internal object DataHubProtocol {
    private val moduleName = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")
    private val sha = Regex("^[0-9a-f]{64}$")
    data class State(val revision: Int, val checksum: String)
    data class Ack(val name: String, val status: String, val revision: Int, val checksum: String) {
        val accepted: Boolean get() = status in setOf("created", "updated", "unchanged")
    }
    private fun string(row: JSONObject, field: String): String =
        row.get(field) as? String ?: error("Campo Data Hub non valido: $field")
    private fun revision(row: JSONObject): Int {
        val value = row.get("serverRevision")
        require(value is Number && value.toString().matches(Regex("^[0-9]+$"))) { "Revisione server non valida" }
        return value.toString().toIntOrNull() ?: error("Revisione server fuori intervallo")
    }
    private fun name(row: JSONObject): String = string(row, "name").also {
        require(moduleName.matches(it)) { "Nome modulo Data Hub non valido" }
    }
    private fun checksum(row: JSONObject, rev: Int): String = string(row, "checksum").also {
        require(sha.matches(it) || (rev == 0 && it.isEmpty())) { "Checksum Data Hub non valido" }
    }

    /**
     * Modules this server declares. An older server without the list gets everything
     * except [LATER_MODULES], which it would reject together with the whole request.
     */
    fun supported(capabilities: JSONObject?, wanted: Collection<String>): Set<String> {
        val rows = capabilities?.optJSONArray("syncModules")
            ?: return wanted.filter { it !in LATER_MODULES }.toSet()
        val declared = (0 until rows.length()).mapNotNull { rows.opt(it) as? String }.toSet()
        return wanted.filter { it in declared }.toSet()
    }
    /** Strict contracts, one request each: a refusal stops that module only. Evidence precedes its costs. */
    private val ISOLATED = listOf("compensi", "agenda", "fisco_registro",
        "materiali_prove", "materiali_costi", "ripartizioni", "avanzamento")
    private val LATER_MODULES = ISOLATED.toSet()
    /** Declared by servers that accept only one write for each revision. */
    fun appliesOnce(capabilities: JSONObject?): Boolean = declares(capabilities, "sync.compare-and-set-v1")
    /** Conflicts are found on the phone: the server panel knows them only if the phone says so. */
    fun acceptsReport(capabilities: JSONObject?): Boolean = declares(capabilities, "sync.report-v1")
    /** Choices made on the server panel, to bring back here. */
    fun hasDecisions(capabilities: JSONObject?): Boolean = declares(capabilities, "invoices.decisions-v1")
    /** Data confirmed in "Segretaria" on the panel. */
    fun hasSecretary(capabilities: JSONObject?): Boolean = declares(capabilities, "secretary.decisions-v1")
    /** Ordini lasciati da ULTRON per le liste del telefono. */
    fun hasAssistant(capabilities: JSONObject?): Boolean = declares(capabilities, "assistant.voice-v1")
    private fun declares(capabilities: JSONObject?, feature: String): Boolean {
        val rows = capabilities?.optJSONArray("features") ?: return false
        return (0 until rows.length()).any { rows.opt(it) == feature }
    }
    /** Module names and a count, never data. */
    fun report(device: String, pending: Int, conflicts: Collection<String>): JSONObject =
        JSONObject().put("deviceId", device).put("pending", pending.coerceIn(0, 1000))
            .put("conflicts", org.json.JSONArray(conflicts.distinct().sorted()))

    /** Small requests: on a weak mobile link one failure must not void every module. */
    private const val MAX_BATCH = 4
    fun pushBatches(names: Collection<String>): List<List<String>> {
        require(names.distinct().size == names.size)
        return names.filterNot { it in LATER_MODULES }.chunked(MAX_BATCH) +
            ISOLATED.filter { it in names }.map { listOf(it) }
    }

    fun state(response: JSONObject): Map<String, State> {
        val rows = response.getJSONArray("modules")
        val result = linkedMapOf<String, State>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val name = name(row)
            val rev = revision(row)
            require(rev > 0) { "Modulo server con revisione non valida" }
            require(result.put(name, State(rev, checksum(row, rev))) == null) { "Modulo duplicato nello stato Data Hub" }
        }
        return result
    }

    fun acknowledgements(
        response: JSONObject,
        device: String,
        expected: Map<String, Int>,
        previousChecksums: Map<String, String> = emptyMap()
    ): List<Ack> {
        require(expected.isNotEmpty())
        require(string(response, "status") == "ok" && string(response, "deviceId") == device) {
            "Risposta Data Hub non associata alla richiesta"
        }
        val rows = response.getJSONArray("results")
        require(rows.length() == expected.size) { "Numero conferme Data Hub errato" }
        val seen = hashSetOf<String>()
        val result = mutableListOf<Ack>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val name = name(row)
            val base = expected[name] ?: error("Conferma per modulo non inviato")
            require(seen.add(name)) { "Conferma Data Hub duplicata" }
            val status = string(row, "status")
            val rev = revision(row)
            val digest = checksum(row, rev)
            when (status) {
                "created" -> require(base == 0 && rev == 1) { "Revisione creazione incoerente" }
                "updated" -> require(base > 0 && rev.toLong() == base.toLong() + 1L) { "Revisione aggiornamento incoerente" }
                "unchanged" -> require(base > 0 && rev == base) { "Revisione invariata incoerente" }
                "conflict" -> Unit
                "checksum_mismatch" -> require(rev == 0) { "Revisione errore checksum incoerente" }
                else -> error("Esito Data Hub sconosciuto")
            }
            val previous = previousChecksums[name]
            if (previous != null) {
                if (status == "unchanged") require(digest == previous) { "Checksum invariato incoerente" }
                if (status == "updated") require(digest != previous) { "Checksum aggiornato incoerente" }
            }
            result += Ack(name, status, rev, digest)
        }
        require(seen == expected.keys) { "Conferme Data Hub incomplete" }
        return result
    }
}
