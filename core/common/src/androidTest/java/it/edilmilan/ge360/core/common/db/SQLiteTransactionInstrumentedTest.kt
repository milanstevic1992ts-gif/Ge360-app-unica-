package it.edilmilan.ge360.core.common.db

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SQLiteTransactionInstrumentedTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Store(context: Context, name: String, version: Int,
                        private val migration: ((SQLiteDatabase) -> Unit)? = null) :
        PreservingSQLiteOpenHelper(context, name, version) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE records (id INTEGER PRIMARY KEY, label TEXT NOT NULL)")
        }
        override fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (migration == null) super.migrate(db, oldVersion, newVersion)
            else migration.invoke(db)
        }
    }

    private fun withDb(block: (String) -> Unit) {
        val name = "ge360-test-${UUID.randomUUID()}.db"
        try { block(name) } finally { context.deleteDatabase(name) }
    }
    private fun insert(db: SQLiteDatabase, id: Int) {
        db.insertOrThrow("records", null, ContentValues().apply {
            put("id", id); put("label", "original")
        })
    }
    private fun count(db: SQLiteDatabase): Int =
        db.rawQuery("SELECT COUNT(*) FROM records", null).use { it.moveToFirst(); it.getInt(0) }

    @Test fun nestedFailureRollsBackEntireWrite() = withDb { name ->
        Store(context, name, 1).use { helper ->
            val db = helper.writableDatabase
            insert(db, 1)
            assertTrue(runCatching {
                db.atomicWrite {
                    db.delete("records", null, null)
                    db.atomicWrite {
                        insert(db, 2)
                        error("simulated failure")
                    }
                }
            }.isFailure)
            assertEquals(1, count(db))
            assertEquals(1, db.rawQuery("SELECT id FROM records", null).use { it.moveToFirst(); it.getInt(0) })
        }
    }

    @Test fun nestedSuccessCommitsTogether() = withDb { name ->
        Store(context, name, 1).use { helper ->
            val db = helper.writableDatabase
            db.atomicWrite { insert(db, 1); db.atomicWrite { insert(db, 2) } }
            assertEquals(2, count(db))
        }
    }

    @Test fun unsupportedUpgradePreservesOriginalVersionAndRows() = withDb { name ->
        Store(context, name, 1).use { insert(it.writableDatabase, 1) }
        Store(context, name, 2).use { assertTrue(runCatching { it.writableDatabase }.isFailure) }
        Store(context, name, 1).use { assertEquals(1, count(it.writableDatabase)) }
    }

    @Test fun failedMigrationRollsBackDataAndSchema() = withDb { name ->
        Store(context, name, 1).use { insert(it.writableDatabase, 1) }
        Store(context, name, 2) { db ->
            db.execSQL("ALTER TABLE records ADD COLUMN extra TEXT")
            db.delete("records", null, null)
            error("simulated migration failure")
        }.use { assertTrue(runCatching { it.writableDatabase }.isFailure) }
        Store(context, name, 1).use { helper ->
            val db = helper.writableDatabase
            assertEquals(1, db.version)
            assertEquals(1, count(db))
            db.rawQuery("PRAGMA table_info(records)", null).use { assertEquals(2, it.count) }
        }
    }

    @Test fun unsupportedDowngradeDoesNotRecreateDatabase() = withDb { name ->
        Store(context, name, 2).use { insert(it.writableDatabase, 1) }
        Store(context, name, 1).use { assertTrue(runCatching { it.writableDatabase }.isFailure) }
        Store(context, name, 2).use { assertEquals(1, count(it.writableDatabase)) }
    }

    @Test fun concurrentReadThenInsertIsSerializedAcrossHelpers() = withDb { name ->
        Store(context, name, 1).use { first ->
            Store(context, name, 1).use { second ->
                val db1 = first.writableDatabase
                val db2 = second.writableDatabase
                val start = CountDownLatch(1)
                val workers = Executors.newFixedThreadPool(2)
                try {
                    val results = listOf(db1, db2).map { db ->
                        workers.submit<Int> {
                            check(start.await(5, TimeUnit.SECONDS))
                            db.atomicWrite {
                                if (count(db) == 0) { insert(db, 1); 1 } else 0
                            }
                        }
                    }
                    start.countDown()
                    assertEquals(1, results.sumOf { it.get(15, TimeUnit.SECONDS) })
                    assertEquals(1, count(db1))
                } finally { workers.shutdownNow() }
            }
        }
    }
}
