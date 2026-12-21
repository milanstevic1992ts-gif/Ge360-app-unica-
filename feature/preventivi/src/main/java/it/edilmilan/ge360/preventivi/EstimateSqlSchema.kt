package it.edilmilan.ge360.preventivi

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/** Schema operations only. The store owns upgrade order and transactions. */
internal object EstimateSqlSchema {
    fun createBaseTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE estimates(
            id INTEGER PRIMARY KEY AUTOINCREMENT, ge360_id TEXT NOT NULL UNIQUE, legacy_id TEXT NOT NULL DEFAULT '', number TEXT NOT NULL DEFAULT '',
            client_id INTEGER NOT NULL DEFAULT 0, client_ge360_id TEXT NOT NULL DEFAULT '', client_name TEXT NOT NULL DEFAULT '',
            jobsite_id TEXT NOT NULL DEFAULT '', jobsite_code TEXT NOT NULL DEFAULT '', jobsite_title TEXT NOT NULL DEFAULT '',
            title TEXT NOT NULL DEFAULT '', work_type TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'Bozza', document_type TEXT NOT NULL DEFAULT 'Provvisorio', validity_days INTEGER NOT NULL DEFAULT 30,
            general_description TEXT NOT NULL DEFAULT '', materials_included TEXT NOT NULL DEFAULT '', materials_client TEXT NOT NULL DEFAULT '', exclusions TEXT NOT NULL DEFAULT '', final_notes TEXT NOT NULL DEFAULT '',
            discount_type TEXT NOT NULL DEFAULT 'none', discount_value REAL NOT NULL DEFAULT 0, surcharge_type TEXT NOT NULL DEFAULT 'none', surcharge_value REAL NOT NULL DEFAULT 0,
            rounding REAL NOT NULL DEFAULT 0, subtotal REAL NOT NULL DEFAULT 0, final_total REAL NOT NULL DEFAULT 0, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
            calculation_version INTEGER NOT NULL DEFAULT 1 CHECK(calculation_version IN (1,2)))""")
        db.execSQL("""CREATE TABLE estimate_items(
            id INTEGER PRIMARY KEY AUTOINCREMENT, ge360_id TEXT NOT NULL UNIQUE, estimate_id INTEGER NOT NULL, price_list_code TEXT NOT NULL DEFAULT '',
            section_name TEXT NOT NULL DEFAULT '', room_name TEXT NOT NULL DEFAULT '', category TEXT NOT NULL DEFAULT '', name TEXT NOT NULL DEFAULT '', description TEXT NOT NULL DEFAULT '',
            quantity REAL NOT NULL DEFAULT 1, unit TEXT NOT NULL DEFAULT 'corpo', unit_price REAL NOT NULL DEFAULT 0, price_mode TEXT NOT NULL DEFAULT 'unit', included INTEGER NOT NULL DEFAULT 1,
            optional INTEGER NOT NULL DEFAULT 0, internal_note TEXT NOT NULL DEFAULT '', total REAL NOT NULL DEFAULT 0,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE price_list(
            id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL UNIQUE, name TEXT NOT NULL, category TEXT NOT NULL DEFAULT 'Personalizzate', unit TEXT NOT NULL DEFAULT 'corpo',
            suggested_price REAL, price_mode TEXT NOT NULL DEFAULT 'unit', active INTEGER NOT NULL DEFAULT 1, updated_at INTEGER NOT NULL)""")
        db.execSQL("CREATE INDEX idx_est_status ON estimates(status, updated_at DESC)")
        db.execSQL("CREATE INDEX idx_est_job ON estimates(jobsite_id, updated_at DESC)")
        db.execSQL("CREATE INDEX idx_est_client ON estimates(client_id, updated_at DESC)")
        db.execSQL("CREATE INDEX idx_est_items ON estimate_items(estimate_id, id)")
    }

    /** v9: nome, cognome e luogo dei lavori, tutti facoltativi. */
    fun addClientPlaceColumns(db: SQLiteDatabase) {
        CLIENT_PLACE_COLUMNS.forEach { column ->
            db.execSQL("ALTER TABLE estimates ADD COLUMN $column TEXT NOT NULL DEFAULT ''")
        }
    }

    fun addSurveyColumns(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE estimates ADD COLUMN survey_id TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE estimates ADD COLUMN survey_title TEXT NOT NULL DEFAULT ''")
    }

    val CLIENT_PLACE_COLUMNS = listOf("client_first_name", "client_last_name", "work_address", "work_floor")

    fun createIntegrityTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_integrity_history(
            event_uuid TEXT PRIMARY KEY NOT NULL, estimate_uuid TEXT NOT NULL,
            event_type TEXT NOT NULL, created_at INTEGER NOT NULL,
            snapshot_json TEXT NOT NULL, snapshot_hash TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_est_integrity_history ON estimate_integrity_history(estimate_uuid, created_at)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_integrity_relations(
            child_uuid TEXT PRIMARY KEY NOT NULL, parent_uuid TEXT NOT NULL,
            relation_type TEXT NOT NULL CHECK(relation_type IN ('Revisione','Extra','Variante')),
            created_at INTEGER NOT NULL, CHECK(child_uuid <> parent_uuid))""")
    }


    fun createMetricTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_metric_sources (
            item_ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            binding_ge360_id TEXT NOT NULL,
            snapshot_json TEXT NOT NULL,
            trust TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            UNIQUE(estimate_id, binding_ge360_id),
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_metric_est ON estimate_metric_sources(estimate_id)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_metric_events (
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            item_ge360_id TEXT NOT NULL,
            event_json TEXT NOT NULL,
            occurred_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_metric_events_est ON estimate_metric_events(estimate_id, occurred_at)")
    }


    fun createMetricVariantTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_metric_variants (
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            previous_item_ge360_id TEXT NOT NULL,
            candidate_binding_ge360_id TEXT NOT NULL,
            snapshot_json TEXT NOT NULL,
            status TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            UNIQUE(estimate_id, candidate_binding_ge360_id),
            UNIQUE(estimate_id, previous_item_ge360_id),
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_variants_est ON estimate_metric_variants(estimate_id,created_at)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_metric_variant_events (
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            variant_ge360_id TEXT NOT NULL,
            event_json TEXT NOT NULL,
            occurred_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_variant_events_est ON estimate_metric_variant_events(estimate_id,occurred_at)")
    }


    fun createMetricEconomicsTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_metric_economics(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            variant_ge360_id TEXT NOT NULL,
            data_json TEXT NOT NULL,
            status TEXT NOT NULL,
            proposed_at INTEGER NOT NULL,
            UNIQUE(estimate_id, variant_ge360_id),
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_metric_economics_est ON estimate_metric_economics(estimate_id,proposed_at)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_metric_economics_events(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            economics_ge360_id TEXT NOT NULL,
            event_json TEXT NOT NULL,
            occurred_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_metric_economics_events_est ON estimate_metric_economics_events(estimate_id,occurred_at)")
    }


    fun createAgreementTables(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_agreement_attachments(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            economics_ge360_id TEXT NOT NULL,
            correction_ge360_id TEXT NOT NULL DEFAULT '',
            data_json TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_agreement_files ON estimate_agreement_attachments(estimate_id,economics_ge360_id)")
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_agreement_corrections(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            economics_ge360_id TEXT NOT NULL,
            data_json TEXT NOT NULL,
            status TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS estimate_agreement_correction_events(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            correction_ge360_id TEXT NOT NULL,
            data_json TEXT NOT NULL,
            occurred_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_agreement_corrections ON estimate_agreement_corrections(estimate_id,created_at)")
        db.execSQL("""CREATE UNIQUE INDEX IF NOT EXISTS idx_agreement_one_pending_v6
            ON estimate_agreement_corrections(estimate_id,economics_ge360_id)
            WHERE status='RETTIFICA_PROPOSTA'""")
    }


    fun migrateAgreementCorrectionsV6(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE estimate_agreement_corrections RENAME TO estimate_agreement_corrections_v5")
        db.execSQL("""CREATE TABLE estimate_agreement_corrections(
            ge360_id TEXT PRIMARY KEY NOT NULL,
            estimate_id INTEGER NOT NULL,
            economics_ge360_id TEXT NOT NULL,
            data_json TEXT NOT NULL,
            status TEXT NOT NULL,
            created_at INTEGER NOT NULL,
            FOREIGN KEY(estimate_id) REFERENCES estimates(id) ON DELETE CASCADE
        )""")
        db.execSQL("""INSERT INTO estimate_agreement_corrections
            (ge360_id,estimate_id,economics_ge360_id,data_json,status,created_at)
            SELECT ge360_id,estimate_id,economics_ge360_id,data_json,status,created_at
            FROM estimate_agreement_corrections_v5""")
        // Compare both directions before dropping the old table. Any missing
        // or altered record aborts SQLiteOpenHelper's upgrade transaction.
        val columns = "ge360_id,estimate_id,economics_ge360_id,data_json,status,created_at"
        val oldTable = "estimate_agreement_corrections_v5"
        val newTable = "estimate_agreement_corrections"
        fun hasDifference(left: String, right: String): Boolean =
            db.rawQuery("SELECT $columns FROM $left EXCEPT SELECT $columns FROM $right LIMIT 1", null)
                .use { it.moveToFirst() }
        check(!hasDifference(oldTable, newTable) && !hasDifference(newTable, oldTable)) {
            "Migrazione rettifiche non verificata: database originale conservato"
        }
        db.execSQL("DROP TABLE estimate_agreement_corrections_v5")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_agreement_corrections ON estimate_agreement_corrections(estimate_id,created_at)")
        db.execSQL("""CREATE UNIQUE INDEX IF NOT EXISTS idx_agreement_one_pending_v6
            ON estimate_agreement_corrections(estimate_id,economics_ge360_id)
            WHERE status='RETTIFICA_PROPOSTA'""")
    }


    fun seedPriceList(db:SQLiteDatabase){
        val now=System.currentTimeMillis()
        val seeds=listOf(
            arrayOf("RAS-RETE-001","Rasatura completa con rete","Rasature e pitturazioni","m²","20","unit"),arrayOf("PIT-LAV-001","Pitturazione lavabile","Rasature e pitturazioni","m²","10","unit"),arrayOf("PIT-BIA-001","Pitturazione bianca","Rasature e pitturazioni","m²","12","unit"),
            arrayOf("PAV-SPC-001","Posa pavimento SPC","Pavimenti","m²","21","unit"),arrayOf("PAV-PIA-001","Posa piastrelle","Pavimenti","m²","40","unit"),arrayOf("PAV-AUT-001","Autolivellante","Pavimenti","m²","40","unit"),arrayOf("IMP-NAN-001","Impermeabilizzazione Nanoflex","Pavimenti","m²","40","unit"),
            arrayOf("BAT-001","Posa battiscopa","Battiscopa e profili","ml","8","unit"),arrayOf("CAR-CON-001","Controsoffitto completo cartongesso","Cartongesso","m²","70","unit"),arrayOf("CAR-MUR-001","Muro cartongesso con pannelli OSB forniti","Cartongesso","m²","65","unit"),
            arrayOf("BAG-PIC-001","Bagno piccolo completo","Bagni a corpo","corpo","3800","body"),arrayOf("BAG-GRA-001","Bagno grande completo","Bagni a corpo","corpo","4200","body"),arrayOf("BAG-STD-001","Bagno completo standard","Bagni a corpo","corpo","4300","body"),
            arrayOf("TRAC-500","Chiusura tracce — intervento limitato","Chiusura tracce","corpo","500","body"),arrayOf("TRAC-900","Chiusura tracce — intervento medio-esteso","Chiusura tracce","corpo","900","body"),arrayOf("TRAC-1500","Chiusura tracce — intervento esteso","Chiusura tracce","corpo","1500","body")
        )
        seeds.forEach{s->db.insert("price_list",null,ContentValues().apply{put("code",s[0]);put("name",s[1]);put("category",s[2]);put("unit",s[3]);put("suggested_price",s[4].toDouble());put("price_mode",s[5]);put("active",1);put("updated_at",now)})}
    }
}
