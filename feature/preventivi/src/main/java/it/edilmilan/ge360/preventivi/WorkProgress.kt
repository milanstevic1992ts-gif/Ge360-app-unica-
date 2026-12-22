package it.edilmilan.ge360.preventivi

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import java.util.Locale

/**
 * Avanzamento delle lavorazioni in cantiere: una spunta per voce del preventivo.
 * Lo stato di avanzamento non cambia il contenuto del preventivo, quindi resta
 * modificabile anche su un preventivo accettato, in corso o completato.
 */
object WorkProgress {
    const val TODO = "todo"
    const val IN_PROGRESS = "in_progress"
    const val DONE = "done"
    val ALL = setOf(TODO, IN_PROGRESS, DONE)

    /** Un tocco segna fatta la lavorazione; un tocco su una fatta la riporta da fare. */
    fun nextOnTap(current: String): String = if (current == DONE) TODO else DONE

    fun label(status: String): String = when (status) {
        DONE -> "Fatta"
        IN_PROGRESS -> "In corso"
        else -> "Da fare"
    }

    data class Room(val name: String, val items: List<EstimateItem>, val done: Int) {
        val total: Int get() = items.size
    }

    /** Lavorazioni raggruppate per stanza, nell'ordine del preventivo. Le voci escluse non contano. */
    fun rooms(items: List<EstimateItem>, statuses: Map<String, String>): List<Room> =
        items.filter { it.included && it.ge360Id.isNotBlank() }
            .groupBy { it.room.trim().ifBlank { it.section.trim().ifBlank { "Generale" } } }
            .map { (name, rows) -> Room(name, rows, rows.count { statuses[it.ge360Id] == DONE }) }

    fun percent(rooms: List<Room>): Int {
        val total = rooms.sumOf { it.total }
        return if (total == 0) 0 else rooms.sumOf { it.done } * 100 / total
    }

    private fun key(item: EstimateItem): String =
        (item.room.trim() + "|" + item.name.trim()).lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ")

    /**
     * Lavorazioni gia' fatte nell'originale che la variante non contiene piu'.
     * La variante copia le voci con nuovi id, quindi il confronto e' per stanza + nome.
     */
    fun removedButDone(original: List<EstimateItem>, statuses: Map<String, String>, variant: List<EstimateItem>): List<EstimateItem> {
        val kept = variant.filter { it.included }.map(::key).toSet()
        return original.filter { statuses[it.ge360Id] == DONE && key(it) !in kept }
    }
}

/** Archivio separato dai preventivi: ogni cambio di stato resta nello storico con data e ora. */
class WorkProgressStore(context: Context) : PreservingSQLiteOpenHelper(context, DB_NAME, DB_VERSION) {
    data class Change(val itemId: String, val previous: String, val status: String, val at: Long)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS work_progress(
            item_id TEXT PRIMARY KEY NOT NULL,
            estimate_id TEXT NOT NULL,
            status TEXT NOT NULL,
            updated_at INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_work_progress_estimate ON work_progress(estimate_id)")
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS work_progress_log(
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            estimate_id TEXT NOT NULL,
            item_id TEXT NOT NULL,
            previous TEXT NOT NULL,
            status TEXT NOT NULL,
            at INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_work_progress_log_estimate ON work_progress_log(estimate_id, at)")
    }


    fun statuses(estimateId: String): Map<String, String> =
        readableDatabase.query("work_progress", arrayOf("item_id", "status"), "estimate_id=?", arrayOf(estimateId),
            null, null, null).use { c ->
            val out = mutableMapOf<String, String>()
            while (c.moveToNext()) out[c.getString(0)] = c.getString(1)
            out
        }

    /** Cambia lo stato e lo annota nello storico. Restituisce lo stato precedente. */
    fun set(estimateId: String, itemId: String, status: String, now: Long = System.currentTimeMillis()): String {
        require(status in WorkProgress.ALL) { "Stato non valido" }
        require(estimateId.isNotBlank() && itemId.isNotBlank())
        val db = writableDatabase
        db.beginTransaction()
        try {
            val previous = db.query("work_progress", arrayOf("status"), "item_id=?", arrayOf(itemId), null, null, null)
                .use { if (it.moveToFirst()) it.getString(0) else WorkProgress.TODO }
            if (previous != status) {
                db.insertWithOnConflict("work_progress", null, ContentValues().apply {
                    put("item_id", itemId); put("estimate_id", estimateId)
                    put("status", status); put("updated_at", now)
                }, SQLiteDatabase.CONFLICT_REPLACE)
                db.insertOrThrow("work_progress_log", null, ContentValues().apply {
                    put("estimate_id", estimateId); put("item_id", itemId)
                    put("previous", previous); put("status", status); put("at", now)
                })
            }
            db.setTransactionSuccessful()
            return previous
        } finally {
            db.endTransaction()
        }
    }

    fun history(estimateId: String, limit: Int = 100): List<Change> =
        readableDatabase.query("work_progress_log", arrayOf("item_id", "previous", "status", "at"), "estimate_id=?",
            arrayOf(estimateId), null, null, "at DESC, id DESC", limit.toString()).use { c ->
            val out = mutableListOf<Change>()
            while (c.moveToNext()) out += Change(c.getString(0), c.getString(1), c.getString(2), c.getLong(3))
            out
        }

    /** Copia per il Data Hub: tutti gli stati e gli ultimi [CHANGES_SENT] cambi. */
    fun exportForSyncJson(): String {
        val items = readableDatabase.query("work_progress", arrayOf("item_id", "estimate_id", "status", "updated_at"),
            null, null, null, null, "item_id").use { c ->
            val out = mutableListOf<WorkProgressExport.Item>()
            while (c.moveToNext()) out += WorkProgressExport.Item(c.getString(0), c.getString(1), c.getString(2), c.getLong(3))
            out
        }
        val changes = readableDatabase.query("work_progress_log",
            arrayOf("item_id", "estimate_id", "previous", "status", "at"), null, null, null, null,
            "id DESC", CHANGES_SENT.toString()).use { c ->
            val out = mutableListOf<WorkProgressExport.Change>()
            while (c.moveToNext()) out += WorkProgressExport.Change(c.getString(0), c.getString(1), c.getString(2),
                c.getString(3), c.getLong(4))
            out
        }
        return WorkProgressExport.json(items, changes)
    }

    companion object {
        private const val CHANGES_SENT = 1000
        const val DB_NAME = "ge360_avanzamento.db"
        const val DB_VERSION = 1
    }
}
