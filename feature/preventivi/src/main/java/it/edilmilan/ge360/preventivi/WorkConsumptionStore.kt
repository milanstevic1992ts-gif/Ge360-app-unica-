package it.edilmilan.ge360.preventivi

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

/**
 * Coda locale degli eventi di consumo. Ha un proprio file, separato dai preventivi:
 * gli eventi restano qui anche senza connessione e si tolgono solo quando il server conferma.
 */
class WorkConsumptionStore(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS work_consumption_events(
            id TEXT PRIMARY KEY NOT NULL,
            jobsite_id TEXT NOT NULL,
            work_code TEXT NOT NULL,
            payload TEXT NOT NULL,
            recorded_at INTEGER NOT NULL,
            synced INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_work_consumption_synced ON work_consumption_events(synced, recorded_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    /** Salva un evento. Un evento gia' presente con lo stesso id non viene duplicato. */
    fun save(event: WorkConsumptionEvent): Boolean {
        require(event.valid()) { "Evento di consumo non valido" }
        val values = ContentValues().apply {
            put("id", event.id)
            put("jobsite_id", event.jobsiteId)
            put("work_code", event.workCode)
            put("payload", event.toJson().toString())
            put("recorded_at", event.recordedAt)
            put("synced", 0)
        }
        return writableDatabase.insertWithOnConflict(
            "work_consumption_events", null, values, SQLiteDatabase.CONFLICT_IGNORE
        ) != -1L
    }

    /** Eventi non ancora confermati dal server, dal piu' vecchio. */
    fun pending(limit: Int = 200): List<WorkConsumptionEvent> =
        readableDatabase.query(
            "work_consumption_events", arrayOf("payload"), "synced=0", null, null, null,
            "recorded_at ASC", limit.toString()
        ).use { cursor ->
            val out = mutableListOf<WorkConsumptionEvent>()
            while (cursor.moveToNext()) {
                runCatching { WorkConsumptionEvent.fromJson(JSONObject(cursor.getString(0))) }
                    .getOrNull()?.let { out += it }
            }
            out
        }

    fun pendingCount(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM work_consumption_events WHERE synced=0", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    /** Segna come ricevuti dal server gli eventi confermati. Restituisce quanti ne ha cambiati. */
    fun markSynced(ids: Collection<String>): Int {
        if (ids.isEmpty()) return 0
        val db = writableDatabase
        var changed = 0
        db.beginTransaction()
        try {
            ids.forEach { id ->
                changed += db.update("work_consumption_events", ContentValues().apply { put("synced", 1) }, "id=?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return changed
    }

    companion object {
        const val DB_NAME = "ge360_consumi.db"
        const val DB_VERSION = 1
    }
}
