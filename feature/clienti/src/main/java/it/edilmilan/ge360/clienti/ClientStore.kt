package it.edilmilan.ge360.clienti

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.GreetingSentKey
import it.edilmilan.ge360.core.common.GreetingSettingsStore
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import it.edilmilan.ge360.core.common.db.atomicWrite
import it.edilmilan.ge360.core.common.db.requireSingleUpdate
import android.net.Uri
import android.os.Environment
import android.telephony.PhoneNumberUtils
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import it.edilmilan.ge360.core.common.ClientCheckIn
import it.edilmilan.ge360.core.common.ClientMind
import it.edilmilan.ge360.core.common.ClientStory
import java.util.Locale
import java.util.UUID


data class ClientRecord(
    var id: Long = 0,
    var ge360Id: String = "",
    var ge360JobsiteId: String = "",
    var firstName: String = "",
    var lastName: String = "",
    var phone: String = "",
    var email: String = "",
    var address: String = "",
    var notes: String = "",
    var contactUri: String = "",
    var temperature: String = "Da coltivare",
    var aiTemperature: String = "Non analizzata",
    var relationshipPhase: String = "Nuovo contatto",
    var pulse: Int = 50,
    var birthday: String = "",
    var followUp: String = "",
    var lastInteractionAt: Long = 0,
    /** Passo 2: profilo per il sollecito, testo "chiave=valore;…" (vedi ClientProfile). */
    var profile: String = "",
    var greetingsEnabled: Boolean = true,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
) {
    fun fullName(): String = listOf(firstName.trim(), lastName.trim()).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { "Cliente senza nome" }
}

data class ClientInteraction(
    val id: Long = 0,
    val clientId: Long,
    val signal: String,
    val reason: String,
    val detail: String,
    val delta: Int,
    val pulseAfter: Int,
    val createdAt: Long
)

/**
 * Passo 6 — un augurio registrato: inviato su WhatsApp o saltato per quest'anno.
 * Uno solo per cliente, ricorrenza e anno (vincolo UNIQUE in tabella).
 */
data class GreetingSendRecord(
    val ge360Id: String = UUID.randomUUID().toString(),
    val clientGe360Id: String,
    val occasionKey: String,
    val occasionLabel: String,
    val year: Int,
    val status: String = STATUS_SENT,
    val tone: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val STATUS_SENT = "Inviato"
        const val STATUS_SKIPPED = "Saltato"
    }
}

class ClientStore(context: Context) : PreservingSQLiteOpenHelper(context, DB_NAME, DB_VERSION) {
    private val appContext: Context = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE clients (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ge360_id TEXT NOT NULL DEFAULT '',
                ge360_jobsite_id TEXT NOT NULL DEFAULT '',
                first_name TEXT NOT NULL DEFAULT '',
                last_name TEXT NOT NULL DEFAULT '',
                phone TEXT NOT NULL DEFAULT '',
                email TEXT NOT NULL DEFAULT '',
                address TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                contact_uri TEXT NOT NULL DEFAULT '',
                temperature TEXT NOT NULL DEFAULT 'Da coltivare',
                ai_temperature TEXT NOT NULL DEFAULT 'Non analizzata',
                relationship_phase TEXT NOT NULL DEFAULT 'Nuovo contatto',
                pulse INTEGER NOT NULL DEFAULT 50,
                birthday TEXT NOT NULL DEFAULT '',
                follow_up TEXT NOT NULL DEFAULT '',
                last_interaction_at INTEGER NOT NULL DEFAULT 0,
                profile TEXT NOT NULL DEFAULT '',
                greetings_enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )""".trimIndent()
        )
        db.execSQL(
            """CREATE TABLE relationship_interactions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                client_id INTEGER NOT NULL,
                signal TEXT NOT NULL DEFAULT '',
                reason TEXT NOT NULL DEFAULT '',
                detail TEXT NOT NULL DEFAULT '',
                delta INTEGER NOT NULL DEFAULT 0,
                pulse_after INTEGER NOT NULL DEFAULT 50,
                created_at INTEGER NOT NULL,
                FOREIGN KEY(client_id) REFERENCES clients(id) ON DELETE CASCADE
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX idx_clients_name ON clients(last_name, first_name)")
        db.execSQL("CREATE INDEX idx_clients_ge360 ON clients(ge360_id)")
        db.execSQL("CREATE INDEX idx_interactions_client ON relationship_interactions(client_id, created_at DESC)")
        createFactualTimeline(db)
        createGreetingSends(db)
    }

    /** v5: auguri inviati o saltati. Legati al cliente per UUID, come la cronologia. */
    private fun createGreetingSends(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS greeting_sends(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            client_ge360_id TEXT NOT NULL,
            occasion_key TEXT NOT NULL,
            occasion_label TEXT NOT NULL DEFAULT '',
            year INTEGER NOT NULL,
            status TEXT NOT NULL DEFAULT 'Inviato',
            tone TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL,
            UNIQUE(client_ge360_id, occasion_key, year)
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_greeting_sends_client ON greeting_sends(client_ge360_id, created_at DESC)")
    }

    private fun createFactualTimeline(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS factual_client_timeline(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            client_ge360_id TEXT NOT NULL,
            jobsite_ge360_id TEXT NOT NULL DEFAULT '',
            kind TEXT NOT NULL,
            description TEXT NOT NULL,
            source TEXT NOT NULL DEFAULT 'Manuale',
            operator_label TEXT NOT NULL DEFAULT 'Operatore (manuale)',
            occurred_at INTEGER NOT NULL,
            next_action_date TEXT NOT NULL DEFAULT '',
            created_at INTEGER NOT NULL
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_factual_client_timeline_client ON factual_client_timeline(client_ge360_id, occurred_at DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_factual_client_timeline_followup ON factual_client_timeline(next_action_date)")
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createFactualTimeline(db)
        // v3: profilo del cliente per la strategia di sollecito (Passo 2).
        if (oldVersion < 3) db.execSQL("ALTER TABLE clients ADD COLUMN profile TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 4) db.execSQL("ALTER TABLE clients ADD COLUMN greetings_enabled INTEGER NOT NULL DEFAULT 1")
        // v5: archivio degli auguri (Passo 6).
        if (oldVersion < 5) createGreetingSends(db)
        require(newVersion == DB_VERSION) { "Migrazione Clienti non supportata" }
    }

    fun search(query: String = ""): List<ClientRecord> {
        val q = query.trim()
        val where: String?
        val args: Array<String>?
        if (q.isEmpty()) {
            where = null
            args = null
        } else {
            val like = "%$q%"
            where = "first_name LIKE ? OR last_name LIKE ? OR phone LIKE ? OR email LIKE ? OR address LIKE ? OR notes LIKE ? OR temperature LIKE ? OR relationship_phase LIKE ?"
            args = Array(8) { like }
        }
        val result = mutableListOf<ClientRecord>()
        readableDatabase.query("clients", null, where, args, null, null, "last_name COLLATE NOCASE, first_name COLLATE NOCASE").use { cursor ->
            while (cursor.moveToNext()) result += fromCursor(cursor)
        }
        return result
    }

    fun get(id: Long): ClientRecord? {
        readableDatabase.query("clients", null, "id=?", arrayOf(id.toString()), null, null, null, "1").use { cursor ->
            return if (cursor.moveToFirst()) fromCursor(cursor) else null
        }
    }

    fun getByGe360Id(ge360Id: String): ClientRecord? {
        if (ge360Id.isBlank()) return null
        readableDatabase.query("clients", null, "ge360_id=?", arrayOf(ge360Id), null, null, null, "1").use { cursor ->
            return if (cursor.moveToFirst()) fromCursor(cursor) else null
        }
    }

    fun save(client: ClientRecord): Long {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        var oldTemperature: String? = null
        db.beginTransaction()
        try {
            if (client.id > 0) {
                val previous = get(client.id) ?: error("Cliente non più presente")
                oldTemperature = previous.temperature
                if (previous.ge360Id.isNotBlank()) {
                    if (client.ge360Id.isBlank()) client.ge360Id = previous.ge360Id
                    require(client.ge360Id == previous.ge360Id) { "UUID cliente non modificabile" }
                }
            }
            ensureIdentity(client)
            db.query("clients", arrayOf("id"), "ge360_id = ? COLLATE NOCASE AND id <> ?",
                arrayOf(client.ge360Id, client.id.toString()), null, null, null, "1").use {
                require(!it.moveToFirst()) { "Identificativo cliente già assegnato" }
            }
            client.pulse = client.pulse.coerceIn(0, 100)
            client.updatedAt = now
            if (client.createdAt <= 0) client.createdAt = now
            val values = toValues(client)
            val saved = if (client.id > 0) {
                check(db.update("clients", values, "id=?", arrayOf(client.id.toString())) == 1)
                client.id
            } else db.insertOrThrow("clients", null, values).also { client.id = it }
            // Il cambio di temperatura resta nella storia: prima si vedeva solo l'ultima.
            if (oldTemperature != null && oldTemperature != client.temperature) addFactualEvent(ClientFactualEventV1.newManual(
                client.ge360Id, "Altro", ClientStory.relationChange(oldTemperature, client.temperature), "Manuale"))
            db.setTransactionSuccessful()
            return saved
        } finally {
            db.endTransaction()
        }
    }

    fun delete(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val uuid = get(id)?.ge360Id.orEmpty()
            if (uuid.isNotBlank()) db.delete("factual_client_timeline", "client_ge360_id=?", arrayOf(uuid))
            if (uuid.isNotBlank()) db.delete("greeting_sends", "client_ge360_id=?", arrayOf(uuid))
            db.delete("clients", "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun findDuplicate(phone: String, email: String): ClientRecord? {
        val p = normalizePhone(phone)
        val e = email.trim().lowercase(Locale.ROOT)
        return search().firstOrNull {
            (p.isNotEmpty() && normalizePhone(it.phone) == p) ||
                (e.isNotEmpty() && it.email.trim().lowercase(Locale.ROOT) == e)
        }
    }

    /** Salva solo il profilo, senza toccare gli altri campi della scheda. */
    fun updateProfile(clientId: Long, encoded: String) {
        val values = ContentValues().apply {
            put("profile", encoded.trim())
            put("updated_at", System.currentTimeMillis())
        }
        requireSingleUpdate(writableDatabase.update("clients", values, "id=?", arrayOf(clientId.toString())))
    }

    /** Interruttore "Invia auguri" della scheda: tocca solo questo campo. */
    fun setGreetingsEnabled(clientId: Long, enabled: Boolean) {
        val values = ContentValues().apply {
            put("greetings_enabled", if (enabled) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        requireSingleUpdate(writableDatabase.update("clients", values, "id=?", arrayOf(clientId.toString())))
    }

    /** Auguri registrati, i piu' recenti per primi. Filtri facoltativi per cliente e anni. */
    fun greetingSends(clientGe360Id: String? = null, years: Collection<Int>? = null): List<GreetingSendRecord> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (!clientGe360Id.isNullOrBlank()) { where += "client_ge360_id=?"; args += clientGe360Id }
        if (years != null) {
            if (years.isEmpty()) return emptyList()
            where += "year IN (" + years.joinToString(",") { "?" } + ")"
            args += years.map { it.toString() }
        }
        val rows = mutableListOf<GreetingSendRecord>()
        readableDatabase.query("greeting_sends", null, where.joinToString(" AND ").ifBlank { null },
            args.toTypedArray().takeIf { it.isNotEmpty() }, null, null, "created_at DESC, ge360_id DESC").use { c ->
            while (c.moveToNext()) rows += greetingFromCursor(c)
        }
        return rows
    }

    /** Chiavi gia' chiuse (inviate o saltate) negli anni dati: quelle righe non tornano in lista. */
    fun greetingDoneKeys(years: Collection<Int>): Set<GreetingSentKey> =
        greetingSends(years = years).map { GreetingSentKey(it.clientGe360Id, it.occasionKey, it.year) }.toSet()

    /**
     * Registra un augurio. Se e' "Inviato" aggiunge anche un'interazione Neutra
     * (motivo [interactionReason]) nello stesso passaggio: resta nello storico
     * senza cambiare il polso. False se per quel cliente, ricorrenza e anno
     * c'era gia' una registrazione: niente doppioni.
     */
    fun recordGreeting(clientId: Long, record: GreetingSendRecord, interactionReason: String): Boolean =
        writableDatabase.atomicWrite {
            val client = get(clientId) ?: error("Cliente non disponibile")
            require(client.ge360Id == record.clientGe360Id) { "Cliente cambiato, riapri la lista" }
            val inserted = writableDatabase.insertWithOnConflict("greeting_sends", null, greetingValues(record),
                SQLiteDatabase.CONFLICT_IGNORE) != -1L
            if (inserted && record.status == GreetingSendRecord.STATUS_SENT)
                addInteraction(clientId, "Neutro", interactionReason, "Auguri inviati su WhatsApp")
            inserted
        }

    private fun greetingValues(r: GreetingSendRecord) = ContentValues().apply {
        put("ge360_id", r.ge360Id)
        put("client_ge360_id", r.clientGe360Id)
        put("occasion_key", r.occasionKey)
        put("occasion_label", r.occasionLabel)
        put("year", r.year)
        put("status", r.status)
        put("tone", r.tone)
        put("created_at", r.createdAt)
    }

    private fun greetingFromCursor(c: Cursor) = GreetingSendRecord(
        ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
        clientGe360Id = c.getString(c.getColumnIndexOrThrow("client_ge360_id")),
        occasionKey = c.getString(c.getColumnIndexOrThrow("occasion_key")),
        occasionLabel = c.getString(c.getColumnIndexOrThrow("occasion_label")),
        year = c.getInt(c.getColumnIndexOrThrow("year")),
        status = c.getString(c.getColumnIndexOrThrow("status")),
        tone = c.getString(c.getColumnIndexOrThrow("tone")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
    )

    private fun greetingToJson(r: GreetingSendRecord) = JSONObject()
        .put("ge360Id", r.ge360Id)
        .put("clientGe360Id", r.clientGe360Id)
        .put("occasionKey", r.occasionKey)
        .put("occasionLabel", r.occasionLabel)
        .put("year", r.year)
        .put("status", r.status)
        .put("tone", r.tone)
        .put("createdAt", r.createdAt)

    private fun greetingFromJson(o: JSONObject) = GreetingSendRecord(
        ge360Id = o.optString("ge360Id", "").ifBlank { UUID.randomUUID().toString() },
        clientGe360Id = o.optString("clientGe360Id", ""),
        occasionKey = o.optString("occasionKey", ""),
        occasionLabel = o.optString("occasionLabel", ""),
        year = o.optInt("year", 0),
        status = o.optString("status", GreetingSendRecord.STATUS_SENT)
            .takeIf { it == GreetingSendRecord.STATUS_SENT || it == GreetingSendRecord.STATUS_SKIPPED } ?: GreetingSendRecord.STATUS_SENT,
        tone = o.optString("tone", ""),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )

    fun updateTemperature(clientId: Long, value: String) {
        val current = get(clientId) ?: return
        current.temperature = value
        save(current)
    }

    fun addInteraction(clientId: Long, signal: String, reason: String, detail: String,
                       requestNote: String? = null, expected: ClientRecord? = null,
                       at: Long = System.currentTimeMillis()): Int = writableDatabase.atomicWrite {
        val db = writableDatabase
        val client = get(clientId) ?: error("Cliente non disponibile")
        require(expected == null || (client.ge360Id == expected.ge360Id && client.pulse == expected.pulse &&
            client.temperature == expected.temperature)) { "Cliente aggiornato, riapri la scheda" }
        val newPulse = RelationshipRules.preview(client.pulse, client.temperature, signal).pulse
        val actualDelta = newPulse - client.pulse
        val now = at
        val row = ContentValues().apply {
            put("client_id", clientId)
            put("signal", signal.trim())
            put("reason", reason.trim())
            put("detail", detail.trim())
            put("delta", actualDelta)
            put("pulse_after", newPulse)
            put("created_at", now)
        }
        db.insertOrThrow("relationship_interactions", null, row)
        val update = ContentValues().apply {
            put("pulse", newPulse)
            if (!requestNote.isNullOrBlank()) put("notes",
                listOf(client.notes, requestNote).filter { it.isNotBlank() }.joinToString("\n"))
            put("last_interaction_at", now)
            put("updated_at", now)
        }
        requireSingleUpdate(db.update("clients", update, "id=?", arrayOf(clientId.toString())))
        newPulse
    }

    /**
     * «Segna com'è andata»: contatto, reazioni e promessa in un solo passaggio, o
     * tutto o niente. Un millisecondo di distanza tiene fermo l'ordine delle reazioni.
     */
    fun checkIn(clientGe360Id: String, contact: ClientCheckIn.Contact, reactions: List<ClientMind.Reaction>,
                note: String, promise: String = "") = writableDatabase.atomicWrite {
        val client = getByGe360Id(clientGe360Id) ?: error("Cliente non trovato")
        val now = System.currentTimeMillis()
        addFactualEvent(ClientFactualEventV1.newManual(clientGe360Id, contact.kind,
            ClientCheckIn.description(contact, reactions, note), contact.source))
        reactions.forEachIndexed { index, reaction ->
            addInteraction(client.id, reaction.relation, reaction.label, contact.label, at = now + index)
        }
        if (promise.isNotBlank()) addFactualEvent(ClientFactualEventV1.newManual(clientGe360Id, "Impegno preso", promise, contact.source))
    }

    fun pulseChange(clientId: Long, since: Long): Int = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(delta),0) FROM relationship_interactions WHERE client_id=? AND created_at>=?",
        arrayOf(clientId.toString(), since.toString())
    ).use { it.moveToFirst(); it.getInt(0) }

    fun interactions(clientId: Long, limit: Int = 30): List<ClientInteraction> {
        val rows = mutableListOf<ClientInteraction>()
        readableDatabase.query(
            "relationship_interactions", null, "client_id=?", arrayOf(clientId.toString()),
            null, null, "created_at DESC", limit.coerceIn(1, 100).toString()
        ).use { c ->
            while (c.moveToNext()) {
                rows += ClientInteraction(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    clientId = c.getLong(c.getColumnIndexOrThrow("client_id")),
                    signal = c.getString(c.getColumnIndexOrThrow("signal")),
                    reason = c.getString(c.getColumnIndexOrThrow("reason")),
                    detail = c.getString(c.getColumnIndexOrThrow("detail")),
                    delta = c.getInt(c.getColumnIndexOrThrow("delta")),
                    pulseAfter = c.getInt(c.getColumnIndexOrThrow("pulse_after")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                )
            }
        }
        return rows
    }

    /** Tutto quello che dice come ragiona: trattative, reazioni in cantiere, motivi dei no. */
    fun mind(client: ClientRecord): List<ClientMind.Seen> = ClientMind.traits(
        ClientMind.facts(factualTimeline(client.ge360Id, 200).map { it.occurredAt to it.description }) +
            interactions(client.id, 100).mapNotNull { row -> ClientMind.Reaction.of(row.reason)?.let { ClientMind.fact(row.createdAt, it) } })

    /** Umore attuale dei clienti che hanno almeno una reazione segnata, letto in una volta sola. */
    fun moods(): Map<Long, ClientMind.Mood> = reactions().mapValues { row -> ClientMind.mood(row.value.map { it.second }) }

    /** Le reazioni di tutti i clienti, dalla piu' vecchia, in una lettura sola. */
    fun reactions(): Map<Long, List<Pair<Long, ClientMind.Reaction>>> {
        val out = mutableMapOf<Long, MutableList<Pair<Long, ClientMind.Reaction>>>()
        readableDatabase.query("relationship_interactions", arrayOf("client_id", "reason", "created_at"), null, null, null, null, "created_at, id").use { c ->
            while (c.moveToNext()) ClientMind.Reaction.of(c.getString(1))?.let { out.getOrPut(c.getLong(0)) { mutableListOf() } += c.getLong(2) to it }
        }
        return out
    }

    fun resolveContest(clientGe360Id: String, how: String) {
        val client = getByGe360Id(clientGe360Id) ?: error("Cliente non trovato")
        val solved = ClientMind.Reaction.RESOLVED
        addInteraction(client.id, solved.relation, solved.label, how.trim().take(ClientCheckIn.NOTE_MAX))
    }

    /** A factual, append-only history. It does not change temperature, pulse or AI profiling. */
    fun factualTimeline(clientGe360Id: String, limit: Int = 50): List<ClientFactualEventV1> {
        if (clientGe360Id.isBlank()) return emptyList()
        val out = mutableListOf<ClientFactualEventV1>()
        readableDatabase.query("factual_client_timeline", null,
            "client_ge360_id=?", arrayOf(clientGe360Id), null, null,
            "occurred_at DESC, created_at DESC, ge360_id DESC",
            limit.coerceIn(1, 200).toString()).use { c ->
            while (c.moveToNext()) {
                out += ClientFactualEventV1(
                    ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
                    clientGe360Id = c.getString(c.getColumnIndexOrThrow("client_ge360_id")),
                    jobsiteGe360Id = c.getString(c.getColumnIndexOrThrow("jobsite_ge360_id")).ifBlank { null },
                    kind = c.getString(c.getColumnIndexOrThrow("kind")),
                    description = c.getString(c.getColumnIndexOrThrow("description")),
                    source = c.getString(c.getColumnIndexOrThrow("source")),
                    operatorLabel = c.getString(c.getColumnIndexOrThrow("operator_label")),
                    occurredAt = c.getLong(c.getColumnIndexOrThrow("occurred_at")),
                    nextActionDate = c.getString(c.getColumnIndexOrThrow("next_action_date")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                )
            }
        }
        return out
    }

    /**
     * All dated factual follow-ups, without the "last 200 interactions" cutoff.
     * The timeline remains authoritative; Agenda only presents these read-only.
     */
    fun datedFactualActions(clientGe360Id: String = ""): List<ClientFactualEventV1> {
        val where = if (clientGe360Id.isNotBlank()) {
            "next_action_date<>'' AND client_ge360_id=?"
        } else "next_action_date<>''"
        val args = if (clientGe360Id.isNotBlank()) arrayOf(clientGe360Id) else null
        val rows = mutableListOf<ClientFactualEventV1>()
        readableDatabase.query(
            "factual_client_timeline", null, where, args, null, null,
            "next_action_date ASC, ge360_id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) rows += ClientFactualEventV1(
                ge360Id = cursor.getString(cursor.getColumnIndexOrThrow("ge360_id")),
                clientGe360Id = cursor.getString(cursor.getColumnIndexOrThrow("client_ge360_id")),
                jobsiteGe360Id = cursor.getString(cursor.getColumnIndexOrThrow("jobsite_ge360_id")).ifBlank { null },
                kind = cursor.getString(cursor.getColumnIndexOrThrow("kind")),
                description = cursor.getString(cursor.getColumnIndexOrThrow("description")),
                source = cursor.getString(cursor.getColumnIndexOrThrow("source")),
                operatorLabel = cursor.getString(cursor.getColumnIndexOrThrow("operator_label")),
                occurredAt = cursor.getLong(cursor.getColumnIndexOrThrow("occurred_at")),
                nextActionDate = cursor.getString(cursor.getColumnIndexOrThrow("next_action_date")),
                createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
            )
        }
        return rows
    }

    fun addFactualEvent(event: ClientFactualEventV1) {
        require(event.isValid()) { "Evento cliente incompleto o non valido" }
        require(getByGe360Id(event.clientGe360Id) != null) { "Cliente UUID non presente" }
        writableDatabase.insertOrThrow("factual_client_timeline", null, factualEventValues(event))
    }

    private fun factualEventValues(x: ClientFactualEventV1) = ContentValues().apply {
        put("ge360_id", x.ge360Id)
        put("client_ge360_id", x.clientGe360Id)
        put("jobsite_ge360_id", x.jobsiteGe360Id.orEmpty())
        put("kind", x.kind)
        put("description", x.description)
        put("source", x.source)
        put("operator_label", x.operatorLabel)
        put("occurred_at", x.occurredAt)
        put("next_action_date", x.nextActionDate)
        put("created_at", x.createdAt)
    }

    fun exportJson(): String {
        val root = JSONObject()
            .put("app", "GE360 Clienti")
            .put("formatVersion", 3)
            .put("exportedAt", System.currentTimeMillis())
        val clients = JSONArray()
        search().forEach { clients.put(toJson(it)) }
        root.put("clients", clients)
        val history = JSONArray()
        readableDatabase.query("relationship_interactions", null, null, null, null, null, "created_at ASC").use { c ->
            while (c.moveToNext()) {
                history.put(
                    JSONObject()
                        .put("clientId", c.getLong(c.getColumnIndexOrThrow("client_id")))
                        .put("signal", c.getString(c.getColumnIndexOrThrow("signal")))
                        .put("reason", c.getString(c.getColumnIndexOrThrow("reason")))
                        .put("detail", c.getString(c.getColumnIndexOrThrow("detail")))
                        .put("delta", c.getInt(c.getColumnIndexOrThrow("delta")))
                        .put("pulseAfter", c.getInt(c.getColumnIndexOrThrow("pulse_after")))
                        .put("createdAt", c.getLong(c.getColumnIndexOrThrow("created_at")))
                )
            }
        }
        root.put("relationshipInteractions", history)
        val timeline = JSONArray()
        readableDatabase.query("factual_client_timeline", null, null, null, null, null,
            "occurred_at ASC, created_at ASC").use { c ->
            while (c.moveToNext()) {
                val event = ClientFactualEventV1(
                    ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
                    clientGe360Id = c.getString(c.getColumnIndexOrThrow("client_ge360_id")),
                    jobsiteGe360Id = c.getString(c.getColumnIndexOrThrow("jobsite_ge360_id")).ifBlank { null },
                    kind = c.getString(c.getColumnIndexOrThrow("kind")),
                    description = c.getString(c.getColumnIndexOrThrow("description")),
                    source = c.getString(c.getColumnIndexOrThrow("source")),
                    operatorLabel = c.getString(c.getColumnIndexOrThrow("operator_label")),
                    occurredAt = c.getLong(c.getColumnIndexOrThrow("occurred_at")),
                    nextActionDate = c.getString(c.getColumnIndexOrThrow("next_action_date")),
                    createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                )
                timeline.put(event.toJson())
            }
        }
        root.put("factualTimeline", timeline)
        // Passo 6: auguri inviati o saltati e impostazioni degli auguri.
        val greetings = JSONArray()
        greetingSends().sortedBy { it.createdAt }.forEach { greetings.put(greetingToJson(it)) }
        root.put("greetingSends", greetings)
        runCatching { root.put("greetingSettings", GreetingSettingsStore.exportJson(appContext)) }
        return root.toString(2)
    }

    fun importJson(json: String, replaceAll: Boolean): Int {
        val root = JSONObject(json)
        val rows = root.getJSONArray("clients")
        val history = root.optJSONArray("relationshipInteractions")
        val factualArray = root.optJSONArray("factualTimeline")
        val greetingArray = root.optJSONArray("greetingSends")
        val factualEvents = if (factualArray == null) null else {
            (0 until factualArray.length()).map {
                ClientFactualEventV1.fromJson(factualArray.getJSONObject(it))
            }.also { events ->
                require(events.all { it.isValid() }) { "Evento cronologia cliente invalido nel backup" }
                require(events.distinctBy { it.ge360Id }.size == events.size) {
                    "UUID evento cliente duplicato nel backup"
                }
            }
        }
        val db = writableDatabase
        val idMap = mutableMapOf<Long, Long>()
        var imported = 0
        db.beginTransaction()
        try {
            if (replaceAll) {
                if (factualEvents != null) db.delete("factual_client_timeline", null, null)
                if (greetingArray != null) db.delete("greeting_sends", null, null)
                db.delete("relationship_interactions", null, null)
                db.delete("clients", null, null)
            }
            for (i in 0 until rows.length()) {
                val source = rows.getJSONObject(i)
                val incoming = fromJson(source)
                val existingByUuid = getByGe360Id(incoming.ge360Id)
                val duplicate = if (incoming.ge360Id.isNotBlank()) existingByUuid else findDuplicate(incoming.phone, incoming.email)
                if (duplicate != null) {
                    incoming.id = duplicate.id
                    if (!source.has("greetingsEnabled")) incoming.greetingsEnabled = duplicate.greetingsEnabled
                    if (incoming.ge360Id.isBlank() && duplicate.ge360Id.isNotBlank()) incoming.ge360Id = duplicate.ge360Id
                    if (duplicate.ge360JobsiteId.isNotBlank()) incoming.ge360JobsiteId = duplicate.ge360JobsiteId
                    incoming.createdAt = duplicate.createdAt
                }
                val newId = save(incoming)
                idMap[source.optLong("backupId", 0)] = newId
                imported++
            }
            if (history != null) {
                for (i in 0 until history.length()) {
                    val item = history.getJSONObject(i)
                    val newClientId = idMap[item.optLong("clientId", 0)] ?: continue
                    val createdAt = item.optLong("createdAt", System.currentTimeMillis())
                    val signal = item.optString("signal", "")
                    if (!interactionExists(newClientId, createdAt, signal)) {
                        val values = ContentValues().apply {
                            put("client_id", newClientId)
                            put("signal", signal)
                            put("reason", item.optString("reason", ""))
                            put("detail", item.optString("detail", ""))
                            put("delta", item.optInt("delta", 0))
                            put("pulse_after", item.optInt("pulseAfter", 50).coerceIn(0, 100))
                            put("created_at", createdAt)
                        }
                        db.insert("relationship_interactions", null, values)
                    }
                }
            }
            factualEvents?.forEach { event ->
                // Never attach a timeline event by name or legacy numeric SQLite ID.
                require(getByGe360Id(event.clientGe360Id) != null) {
                    "Evento cronologia con cliente UUID non presente nel backup"
                }
                val existing = readableDatabase.query("factual_client_timeline", null,
                    "ge360_id=?", arrayOf(event.ge360Id), null, null, null, "1").use { c ->
                    if (!c.moveToFirst()) null else JSONObject()
                        .put("ge360Id", c.getString(c.getColumnIndexOrThrow("ge360_id")))
                        .put("clientGe360Id", c.getString(c.getColumnIndexOrThrow("client_ge360_id")))
                        .put("jobsiteGe360Id", c.getString(c.getColumnIndexOrThrow("jobsite_ge360_id")))
                        .put("kind", c.getString(c.getColumnIndexOrThrow("kind")))
                        .put("description", c.getString(c.getColumnIndexOrThrow("description")))
                        .put("source", c.getString(c.getColumnIndexOrThrow("source")))
                        .put("operatorLabel", c.getString(c.getColumnIndexOrThrow("operator_label")))
                        .put("occurredAt", c.getLong(c.getColumnIndexOrThrow("occurred_at")))
                        .put("nextActionDate", c.getString(c.getColumnIndexOrThrow("next_action_date")))
                        .put("createdAt", c.getLong(c.getColumnIndexOrThrow("created_at")))
                }
                if (existing != null) {
                    require(existing.toString() == event.toJson().toString()) {
                        "Evento cronologia già presente ma divergente: merge interrotto"
                    }
                } else db.insertOrThrow("factual_client_timeline", null, factualEventValues(event))
            }
            if (greetingArray != null) for (i in 0 until greetingArray.length()) {
                val record = greetingFromJson(greetingArray.getJSONObject(i))
                // Senza cliente o senza ricorrenza la riga non significa niente: si salta.
                if (record.occasionKey.isBlank() || record.year <= 0 || getByGe360Id(record.clientGe360Id) == null) continue
                // Gia' presente (stesso UUID o stesso cliente/ricorrenza/anno): si tiene quella locale.
                db.insertWithOnConflict("greeting_sends", null, greetingValues(record), SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        // Fuori dalla transazione: sono preferenze, non righe SQLite.
        root.optJSONObject("greetingSettings")?.let { settings ->
            runCatching { GreetingSettingsStore.importJson(appContext, settings) }
        }
        return imported
    }

    private fun interactionExists(clientId: Long, createdAt: Long, signal: String): Boolean {
        readableDatabase.query(
            "relationship_interactions", arrayOf("id"),
            "client_id=? AND created_at=? AND signal=?",
            arrayOf(clientId.toString(), createdAt.toString(), signal), null, null, null, "1"
        ).use { return it.moveToFirst() }
    }

    private fun ensureIdentity(client: ClientRecord) {
        if (client.ge360Id.isBlank()) client.ge360Id = UUID.randomUUID().toString()
    }

    private fun toValues(c: ClientRecord) = ContentValues().apply {
        put("ge360_id", c.ge360Id)
        put("ge360_jobsite_id", c.ge360JobsiteId)
        put("first_name", c.firstName.trim())
        put("last_name", c.lastName.trim())
        put("phone", c.phone.trim())
        put("email", c.email.trim())
        put("address", c.address.trim())
        put("notes", c.notes.trim())
        put("contact_uri", c.contactUri)
        put("temperature", c.temperature.ifBlank { "Da coltivare" })
        put("ai_temperature", c.aiTemperature.ifBlank { "Non analizzata" })
        put("relationship_phase", c.relationshipPhase.ifBlank { "Nuovo contatto" })
        put("pulse", c.pulse.coerceIn(0, 100))
        put("birthday", c.birthday.trim())
        put("follow_up", c.followUp.trim())
        put("last_interaction_at", c.lastInteractionAt)
        put("profile", c.profile.trim())
        put("greetings_enabled", if (c.greetingsEnabled) 1 else 0)
        put("created_at", c.createdAt)
        put("updated_at", c.updatedAt)
    }

    private fun fromCursor(c: Cursor) = ClientRecord(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
        ge360JobsiteId = c.getString(c.getColumnIndexOrThrow("ge360_jobsite_id")),
        firstName = c.getString(c.getColumnIndexOrThrow("first_name")),
        lastName = c.getString(c.getColumnIndexOrThrow("last_name")),
        phone = c.getString(c.getColumnIndexOrThrow("phone")),
        email = c.getString(c.getColumnIndexOrThrow("email")),
        address = c.getString(c.getColumnIndexOrThrow("address")),
        notes = c.getString(c.getColumnIndexOrThrow("notes")),
        contactUri = c.getString(c.getColumnIndexOrThrow("contact_uri")),
        temperature = c.getString(c.getColumnIndexOrThrow("temperature")),
        aiTemperature = c.getString(c.getColumnIndexOrThrow("ai_temperature")),
        relationshipPhase = c.getString(c.getColumnIndexOrThrow("relationship_phase")),
        pulse = c.getInt(c.getColumnIndexOrThrow("pulse")),
        birthday = c.getString(c.getColumnIndexOrThrow("birthday")),
        followUp = c.getString(c.getColumnIndexOrThrow("follow_up")),
        lastInteractionAt = c.getLong(c.getColumnIndexOrThrow("last_interaction_at")),
        profile = c.getString(c.getColumnIndexOrThrow("profile")),
        greetingsEnabled = c.getInt(c.getColumnIndexOrThrow("greetings_enabled")) != 0,
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
    )

    private fun toJson(c: ClientRecord) = JSONObject()
        .put("backupId", c.id)
        .put("ge360Id", c.ge360Id)
        .put("ge360JobsiteId", c.ge360JobsiteId)
        .put("firstName", c.firstName)
        .put("lastName", c.lastName)
        .put("phone", c.phone)
        .put("email", c.email)
        .put("address", c.address)
        .put("notes", c.notes)
        .put("contactUri", c.contactUri)
        .put("temperature", c.temperature)
        .put("aiTemperature", c.aiTemperature)
        .put("relationshipPhase", c.relationshipPhase)
        .put("pulse", c.pulse)
        .put("birthday", c.birthday)
        .put("followUp", c.followUp)
        .put("lastInteractionAt", c.lastInteractionAt)
        .put("profile", c.profile)
        .put("greetingsEnabled", c.greetingsEnabled)
        .put("createdAt", c.createdAt)
        .put("updatedAt", c.updatedAt)

    private fun fromJson(o: JSONObject) = ClientRecord(
        ge360Id = o.optString("ge360Id", ""),
        ge360JobsiteId = o.optString("ge360JobsiteId", ""),
        firstName = o.optString("firstName", ""),
        lastName = o.optString("lastName", ""),
        phone = o.optString("phone", ""),
        email = o.optString("email", ""),
        address = o.optString("address", ""),
        notes = o.optString("notes", ""),
        contactUri = o.optString("contactUri", ""),
        temperature = o.optString("temperature", "Da coltivare"),
        aiTemperature = o.optString("aiTemperature", "Non analizzata"),
        relationshipPhase = o.optString("relationshipPhase", "Nuovo contatto"),
        pulse = o.optInt("pulse", 50).coerceIn(0, 100),
        birthday = o.optString("birthday", ""),
        followUp = o.optString("followUp", ""),
        lastInteractionAt = o.optLong("lastInteractionAt", 0),
        profile = o.optString("profile", ""),
        greetingsEnabled = o.optBoolean("greetingsEnabled", true),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )

    companion object {
        private const val DB_NAME = "ge360_clienti.db"
        private const val DB_VERSION = 5

        fun normalizePhone(phone: String): String {
            var value = PhoneNumberUtils.normalizeNumber(phone.trim()) ?: ""
            if (value.startsWith("00")) value = "+" + value.drop(2)
            return value
        }
    }
}

object ClientBackupManager {
    private const val PREFS = "ge360_clienti_backup"
    private const val DRIVE_URI = "drive_uri"
    private const val JOB_ID = 360101
    private const val KEEP_LOCAL = 10

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, ClientBackupJobService::class.java))
            .setPersisted(true)
            .setPeriodic(24L * 60L * 60L * 1000L)
            .build()
        scheduler.schedule(job)
    }

    fun configuredTree(context: Context): Uri? = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(DRIVE_URI, null)?.takeIf { it.isNotBlank() }?.let(Uri::parse)

    fun configureDrive(context: Context, uri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            uri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(DRIVE_URI, uri.toString()).apply()
    }

    private val soon = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Copia subito dopo una modifica, una alla volta e senza far aspettare chi scrive. */
    fun performSoon(context: Context) {
        val app = context.applicationContext
        soon.execute { runCatching { perform(app) } }
    }

    fun perform(context: Context): String {
        val json = ClientStore(context).let { store ->
            try { store.exportJson() } finally { store.close() }
        }
        val file = writeLocal(context, json)
        rotateLocal(context)
        val drive = copyToDrive(context, file.name, json)
        return if (drive) "Backup locale + Google Drive completato" else "Backup locale completato"
    }

    fun latestLocal(context: Context): File? = backupDir(context).listFiles()
        ?.filter { it.isFile && it.extension.equals("json", true) }
        ?.maxByOrNull { it.lastModified() }

    fun restoreLatest(context: Context, replaceAll: Boolean): Int {
        val file = latestLocal(context) ?: return 0
        val store = ClientStore(context)
        return try { store.importJson(file.readText(Charsets.UTF_8), replaceAll) } finally { store.close() }
    }

    private fun writeLocal(context: Context, json: String): File {
        val name = "GE360-Clienti_${SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ITALY).format(Date())}.json"
        return File(backupDir(context), name).apply { writeText(json, Charsets.UTF_8) }
    }

    private fun backupDir(context: Context): File {
        val root = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        return File(root, "GE360/Backups/Clienti").apply { mkdirs() }
    }

    private fun rotateLocal(context: Context) {
        backupDir(context).listFiles()
            ?.filter { it.isFile && it.extension.equals("json", true) }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(KEEP_LOCAL)
            ?.forEach { it.delete() }
    }

    private fun copyToDrive(context: Context, name: String, json: String): Boolean {
        val value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(DRIVE_URI, null) ?: return false
        return try {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(value)) ?: return false
            val folder = tree.findFile("GE360") ?: tree.createDirectory("GE360") ?: return false
            val backups = folder.findFile("Backups") ?: folder.createDirectory("Backups") ?: return false
            val clienti = backups.findFile("Clienti") ?: backups.createDirectory("Clienti") ?: return false
            val doc = clienti.createFile("application/json", name) ?: return false
            context.contentResolver.openOutputStream(doc.uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: return false
            clienti.listFiles()
                .filter { it.isFile && it.name?.endsWith(".json", true) == true }
                .sortedByDescending { it.lastModified() }
                .drop(KEEP_LOCAL)
                .forEach { runCatching { it.delete() } }
            true
        } catch (_: Exception) {
            false
        }
    }
}

class ClientBackupJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            runCatching { ClientBackupManager.perform(applicationContext) }
            jobFinished(params, false)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
