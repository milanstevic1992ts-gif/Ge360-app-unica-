package it.edilmilan.ge360.preventivi

import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class EstimateClientPlaceMigrationTest {
    @Test fun version8DatabaseKeepsEstimatesAndGainsOptionalFields() {
        val context = RuntimeEnvironment.getApplication()
        val file = context.getDatabasePath("ge360_preventivi.db")
        file.parentFile?.mkdirs()
        val old = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            EstimateSqlSchema.createBaseTables(old)
            EstimateSqlSchema.createMetricTables(old)
            EstimateSqlSchema.createMetricVariantTables(old)
            EstimateSqlSchema.createMetricEconomicsTables(old)
            EstimateSqlSchema.createAgreementTables(old)
            EstimateSqlSchema.createIntegrityTables(old)
            old.execSQL("""INSERT INTO estimates(ge360_id, number, client_name, title, created_at, updated_at, calculation_version)
                VALUES('old-1', 'P-1', 'Mario Rossi', 'Bagno', 1, 1, 2)""")
            old.version = 8
        } finally {
            old.close()
        }

        val store = EstimateStore(context)
        try {
            val loaded = requireNotNull(store.getByGe360Id("old-1"))
            assertEquals("Mario Rossi", loaded.clientName)
            assertEquals("", loaded.clientFirstName)
            assertEquals("", loaded.workAddress)
            assertEquals("", loaded.workFloor)
            assertEquals("", loaded.surveyId)

            // save() apre altri archivi con use{}, che Robolectric non sa chiudere:
            // qui si scrive direttamente nelle colonne nuove e si rilegge dallo store.
            store.writableDatabase.execSQL("""UPDATE estimates SET client_first_name='Mario', client_last_name='Rossi',
                work_address='Via Roma 12', work_floor='3', survey_id='p1', survey_title='Casa' WHERE ge360_id='old-1'""")

            val again = requireNotNull(store.getByGe360Id("old-1"))
            assertEquals("Mario", again.clientFirstName)
            assertEquals("Rossi", again.clientLastName)
            assertEquals("Via Roma 12", again.workAddress)
            assertEquals("3", again.workFloor)
            assertEquals("p1", again.surveyId)
            assertEquals("Casa", again.surveyTitle)
            assertTrue(EstimateDocumentFormatter.customerSummary(again).contains("Luogo dei lavori: Via Roma 12, Piano 3"))
            assertEquals(listOf("old-1"), store.searchHeaders("Roma 12").map { it.ge360Id })
        } finally {
            store.close()
        }
    }
}
