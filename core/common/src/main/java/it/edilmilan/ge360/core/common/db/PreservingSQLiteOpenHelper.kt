package it.edilmilan.ge360.core.common.db

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteOpenHelper

/**
 * Keep existing DB files on detected corruption. Never use Android's
 * default deletion handler or silently reset an unsupported schema.
 * Recovery is an explicit operator/backup procedure.
 */
abstract class PreservingSQLiteOpenHelper(
    context: Context, name: String, private val schemaVersion: Int
) : SQLiteOpenHelper(context.applicationContext, name, null, schemaVersion,
    DatabaseErrorHandler { db ->
        // Do not delete, rename, copy or attempt SQL on a corrupt connection.
        throw SQLiteDatabaseCorruptException("Database GE360 danneggiato: conservare i file e recuperare da backup")
    }), AutoCloseable {
    final override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion in 1 until newVersion && newVersion == schemaVersion) {
            "Percorso migrazione GE360 non supportato"
        }
        migrate(db, oldVersion, newVersion)
    }

    protected open fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Migrazione GE360 non implementata: database conservato")
    }

    final override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Downgrade GE360 non supportato: database conservato")
    }
}

/** Android SQLite supports nested transactions on the same thread.
 * A failed nested operation poisons the outer transaction, intentionally.
 * No disk/network/preferences work should be included in this boundary.
 */
fun <T> SQLiteDatabase.atomicWrite(block: () -> T): T =
    TransactionBoundary.run({ beginTransaction() }, { setTransactionSuccessful() }, { endTransaction() }, block)

fun requireSingleUpdate(count: Int) {
    check(count == 1) { "Record non più presente o scrittura ambigua" }
}
