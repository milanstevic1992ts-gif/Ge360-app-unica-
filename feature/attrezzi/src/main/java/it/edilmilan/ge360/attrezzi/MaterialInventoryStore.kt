package it.edilmilan.ge360.attrezzi

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.core.common.db.PreservingSQLiteOpenHelper
import it.edilmilan.ge360.core.common.db.atomicWrite
import it.edilmilan.ge360.core.common.db.requireSingleUpdate
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Archivio Materiali 2.0.
 *
 * Viene aperto solo dalla schermata Materiali: non parte nel bootstrap di GE360.
 * Le richieste di acquisto restano nel ToolsStore per evitare duplicazioni; qui vivono
 * invece anagrafica avanzata, giacenze e movimenti di magazzino.
 */
data class MaterialStockItem(
    var id: Long = 0,
    var ge360Id: String = "",
    var catalogGe360Id: String = "",
    var name: String = "",
    var category: String = "Altro",
    var unit: String = "pz",
    var brand: String = "",
    var supplier: String = "",
    var packageSize: Double = 1.0,
    var packageUnit: String = "",
    var stockQty: Double = 0.0,
    var minQty: Double = 0.0,
    var targetQty: Double = 0.0,
    var avgUnitCost: Double = 0.0,
    var location: String = "",
    var barcode: String = "",
    var note: String = "",
    var active: Boolean = true,
    var updatedAt: Long = System.currentTimeMillis()
) {
    val isLow: Boolean get() = minQty > 0.0 && stockQty <= minQty
    val targetShortage: Double
        get() {
            val target = if (targetQty > 0.0) targetQty else minQty
            return (target - stockQty).coerceAtLeast(0.0)
        }
    val inventoryValue: Double get() = stockQty.coerceAtLeast(0.0) * avgUnitCost.coerceAtLeast(0.0)
}

data class MaterialStockMovement(
    var id: Long = 0,
    var ge360Id: String = "",
    var materialGe360Id: String = "",
    var materialName: String = "",
    var type: String = TYPE_LOAD,
    /** Quantità firmata: positiva = entrata, negativa = uscita. */
    var quantity: Double = 0.0,
    var unit: String = "pz",
    var unitCost: Double = 0.0,
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var note: String = "",
    var createdAt: Long = System.currentTimeMillis(),
    var valueCents: Long = -1L,
    var requestId: String = "",
    var reversesId: String = ""
) {
    companion object {
        const val TYPE_LOAD = "Carico"
        const val TYPE_CONSUME = "Consumo"
        const val TYPE_RETURN = "Reso"
        const val TYPE_ADJUST_PLUS = "Rettifica +"
        const val TYPE_ADJUST_MINUS = "Rettifica -"
        val TYPES = listOf(TYPE_LOAD, TYPE_CONSUME, TYPE_RETURN, TYPE_ADJUST_PLUS, TYPE_ADJUST_MINUS)
    }
}

data class MaterialInventorySummary(
    val activeMaterials: Int,
    val lowStock: Int,
    val unitsInStock: Double,
    val inventoryValue: Double,
    val movements: Int
)

class MaterialInventoryStore(context: Context) : PreservingSQLiteOpenHelper(context, DB_NAME, DB_VERSION) {
    private val provenance = context.applicationContext.getSharedPreferences(
        "ge360_material_movement_provenance", Context.MODE_PRIVATE
    )

    /** Old exports did not declare completeness: they must not produce a false precise delta. */
    fun hasCompleteMovementHistory(): Boolean {
        // Open the DB first: onCreate establishes provenance for brand-new installations.
        readableDatabase
        return readableDatabase.rawQuery("SELECT complete FROM inventory_provenance WHERE id=1",null)
            .use { it.moveToFirst() && it.getInt(0) == 1 }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE materials(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ge360_id TEXT NOT NULL UNIQUE,
                catalog_ge360_id TEXT NOT NULL DEFAULT '',
                name TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'Altro',
                unit TEXT NOT NULL DEFAULT 'pz',
                brand TEXT NOT NULL DEFAULT '',
                supplier TEXT NOT NULL DEFAULT '',
                package_size REAL NOT NULL DEFAULT 1,
                package_unit TEXT NOT NULL DEFAULT '',
                stock_qty REAL NOT NULL DEFAULT 0,
                min_qty REAL NOT NULL DEFAULT 0,
                target_qty REAL NOT NULL DEFAULT 0,
                avg_unit_cost REAL NOT NULL DEFAULT 0,
                location TEXT NOT NULL DEFAULT '',
                barcode TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                active INTEGER NOT NULL DEFAULT 1,
                updated_at INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """CREATE TABLE material_movements(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ge360_id TEXT NOT NULL UNIQUE,
                material_ge360_id TEXT NOT NULL,
                material_name TEXT NOT NULL,
                type TEXT NOT NULL,
                quantity REAL NOT NULL,
                unit TEXT NOT NULL,
                unit_cost REAL NOT NULL DEFAULT 0,
                jobsite_id TEXT NOT NULL DEFAULT '',
                jobsite_code TEXT NOT NULL DEFAULT '',
                jobsite_title TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX idx_materials_name ON materials(active, category, name COLLATE NOCASE)")
        db.execSQL("CREATE INDEX idx_materials_catalog ON materials(catalog_ge360_id)")
        db.execSQL("CREATE INDEX idx_material_movements_material ON material_movements(material_ge360_id, created_at DESC)")
        db.execSQL("CREATE INDEX idx_material_movements_job ON material_movements(jobsite_id, created_at DESC)")
        addIntegritySchema(db, true)
    }

    override fun migrate(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion == 1 && newVersion == 2)
        addIntegritySchema(db, provenance.getBoolean("complete_history_v1", false))
        // Legacy histories can include stock edited outside movements. Never
        // certify them as complete merely because the old preference was true.
        if (!runCatching { balancesAgree(db) }.getOrDefault(false)) setCompleteness(db, false)
    }

    private fun addIntegritySchema(db: SQLiteDatabase, complete: Boolean) {
        db.execSQL("ALTER TABLE material_movements ADD COLUMN value_cents INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE material_movements ADD COLUMN request_id TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE material_movements ADD COLUMN reverses_id TEXT NOT NULL DEFAULT ''")
        db.execSQL("CREATE UNIQUE INDEX idx_material_request ON material_movements(request_id) WHERE request_id<>''")
        db.execSQL("CREATE UNIQUE INDEX idx_material_reversal ON material_movements(reverses_id) WHERE reverses_id<>''")
        db.execSQL("CREATE TABLE inventory_provenance(id INTEGER PRIMARY KEY CHECK(id=1), complete INTEGER NOT NULL CHECK(complete IN (0,1)))")
        db.execSQL("INSERT INTO inventory_provenance VALUES(1,${if (complete) 1 else 0})")
        db.execSQL("""CREATE TABLE inventory_expense_links(
            uuid TEXT PRIMARY KEY NOT NULL, movement_id TEXT NOT NULL, expense_id TEXT NOT NULL,
            jobsite_id TEXT NOT NULL, expense_cents INTEGER NOT NULL CHECK(expense_cents>0),
            expense_date TEXT NOT NULL, cents INTEGER NOT NULL CHECK(cents>0),
            created_at INTEGER NOT NULL, reason TEXT NOT NULL,
            voided_at INTEGER NOT NULL DEFAULT 0, void_reason TEXT NOT NULL DEFAULT '')""")
        db.execSQL("CREATE INDEX idx_inventory_expense ON inventory_expense_links(expense_id)")
        db.execSQL("CREATE INDEX idx_inventory_link_movement ON inventory_expense_links(movement_id)")
    }

    fun expenseLinks(): List<InventoryExpenseReconciliation.Link> {
        val out = mutableListOf<InventoryExpenseReconciliation.Link>()
        readableDatabase.query("inventory_expense_links",null,null,null,null,null,"created_at, uuid").use { c ->
            while(c.moveToNext()) out += InventoryExpenseReconciliation.Link(c.getString(0),c.getString(1),
                InventoryExpenseReconciliation.Expense(c.getString(2),c.getString(3),c.getLong(4),c.getString(5)),
                c.getLong(6),c.getLong(7),c.getString(8),c.getLong(9),c.getString(10))
        }
        return out
    }

    private fun insertExpenseLink(db: SQLiteDatabase, link: InventoryExpenseReconciliation.Link) {
        db.insertOrThrow("inventory_expense_links",null,ContentValues().apply {
            put("uuid",link.id); put("movement_id",link.movementId); put("expense_id",link.expense.id)
            put("jobsite_id",link.expense.job); put("expense_cents",link.expense.cents); put("expense_date",link.expense.date)
            put("cents",link.cents); put("created_at",link.createdAt); put("reason",link.reason)
            put("voided_at",link.voidedAt); put("void_reason",link.voidReason)
        })
    }

    private fun consumptionFact(movementId: String): InventoryExpenseReconciliation.Consumption {
        val row = findMovementByGe360(movementId) ?: error("Consumo non disponibile")
        require(row.type == MaterialStockMovement.TYPE_CONSUME && row.quantity < 0 && row.valueCents > 0 &&
            findMovementByGe360(InventoryMovementPolicy.reversalMovementId(movementId)) == null) {
            "Consumo non valorizzato o stornato"
        }
        return InventoryExpenseReconciliation.Consumption(row.ge360Id,row.jobsiteId,row.valueCents)
    }

    fun reconcileExpense(link: InventoryExpenseReconciliation.Link) = writableDatabase.atomicWrite {
        InventoryExpenseReconciliation.validate(link,consumptionFact(link.movementId),expenseLinks())
        insertExpenseLink(writableDatabase,link)
    }

    fun voidExpenseLink(id: String, reason: String) = writableDatabase.atomicWrite {
        require(reason.trim().length >= 8)
        val old = expenseLinks().single { it.id == id && it.active }
        requireSingleUpdate(writableDatabase.update("inventory_expense_links",ContentValues().apply {
            put("voided_at",maxOf(System.currentTimeMillis(),old.createdAt)); put("void_reason",reason.trim())
        },"uuid=? AND voided_at=0",arrayOf(id)))
    }

    private fun linkJson(x: InventoryExpenseReconciliation.Link) = JSONObject()
        .put("uuid",x.id).put("movementId",x.movementId).put("expenseId",x.expense.id)
        .put("jobsiteId",x.expense.job).put("expenseCents",x.expense.cents).put("expenseDate",x.expense.date)
        .put("cents",x.cents).put("createdAt",x.createdAt).put("reason",x.reason)
        .put("voidedAt",x.voidedAt).put("voidReason",x.voidReason)

    private fun linkFromJson(x: JSONObject) = InventoryExpenseReconciliation.Link(
        x.getString("uuid"),x.getString("movementId"),
        InventoryExpenseReconciliation.Expense(x.getString("expenseId"),x.getString("jobsiteId"),
            x.getLong("expenseCents"),x.getString("expenseDate")),
        x.getLong("cents"),x.getLong("createdAt"),x.getString("reason"),
        x.optLong("voidedAt",0),x.optString("voidReason"))

    private fun setCompleteness(db: SQLiteDatabase, complete: Boolean) {
        requireSingleUpdate(db.update("inventory_provenance",ContentValues().apply {
            put("complete",if(complete) 1 else 0)
        },"id=1",null))
    }

    private fun balancesAgree(db: SQLiteDatabase): Boolean {
        val totals = mutableMapOf<String,java.math.BigDecimal>()
        db.rawQuery("SELECT material_ge360_id,quantity FROM material_movements",null).use { c ->
            while(c.moveToNext()) {
                val id=c.getString(0)
                val value=InventoryMovementPolicy.quantity(c.getDouble(1))
                totals[id]=(totals[id] ?: java.math.BigDecimal.ZERO).add(value)
            }
        }
        db.rawQuery("SELECT ge360_id,stock_qty FROM materials",null).use { c ->
            while(c.moveToNext()) {
                val quantity=totals.remove(c.getString(0)) ?: java.math.BigDecimal.ZERO
                if(quantity.subtract(InventoryMovementPolicy.quantity(c.getDouble(1))).abs() >
                    java.math.BigDecimal("0.0000001")) return false
            }
        }
        return totals.isEmpty()
    }


    fun ensureCatalogMirror(catalog: List<CatalogResource>): Int = writableDatabase.atomicWrite {
        var created = 0
        catalog.asSequence()
            .filter { it.kind == ResourceKind.MATERIAL && it.active }
            .forEach { resource ->
                if (findByCatalogGe360(resource.ge360Id) == null) {
                    save(
                        MaterialStockItem(
                            catalogGe360Id = resource.ge360Id,
                            name = resource.name,
                            category = resource.category,
                            unit = resource.unit,
                            packageUnit = resource.unit,
                            note = resource.note
                        )
                    )
                    created++
                }
            }
        created
    }

    fun list(query: String = "", lowOnly: Boolean = false): List<MaterialStockItem> {
        val where = mutableListOf("active=1")
        val args = mutableListOf<String>()
        if (query.isNotBlank()) {
            val like = "%${query.trim()}%"
            where += "(name LIKE ? OR category LIKE ? OR brand LIKE ? OR supplier LIKE ? OR location LIKE ? OR barcode LIKE ? OR note LIKE ?)"
            repeat(7) { args += like }
        }
        if (lowOnly) where += "min_qty > 0 AND stock_qty <= min_qty"
        val out = mutableListOf<MaterialStockItem>()
        readableDatabase.query(
            "materials",
            null,
            where.joinToString(" AND "),
            args.toTypedArray(),
            null,
            null,
            "CASE WHEN min_qty > 0 AND stock_qty <= min_qty THEN 0 ELSE 1 END, category COLLATE NOCASE, name COLLATE NOCASE"
        ).use { c -> while (c.moveToNext()) out += materialFromCursor(c) }
        return out
    }

    fun save(item: MaterialStockItem): Long = writableDatabase.atomicWrite {
        require(item.name.isNotBlank() && item.unit.isNotBlank())
        require(listOf(item.stockQty,item.avgUnitCost,item.packageSize,item.minQty,item.targetQty).all { it.isFinite() && it >= 0.0 })
        val previous = if (item.id > 0) findOne("id=?",arrayOf(item.id.toString())) ?: error("Materiale non disponibile") else null
        require(previous == null || (previous.ge360Id == item.ge360Id && previous.updatedAt == item.updatedAt)) {
            "Materiale cambiato: riapri la scheda"
        }
        if (previous != null) {
            require(previous.stockQty == item.stockQty) { "Usa un movimento di rettifica per cambiare la giacenza" }
            require(previous.unit == item.unit || (previous.stockQty == 0.0 && allMovementHistory(previous.ge360Id).isEmpty())) {
                "Unità storica non modificabile"
            }
            require(previous.avgUnitCost == item.avgUnitCost || previous.stockQty == 0.0) {
                "Costo medio con giacenza: usa carichi valorizzati, non la scheda"
            }
        } else require(item.stockQty == 0.0) { "Registra una giacenza iniziale tramite carico" }
        persistMaterial(item)
    }

    private fun persistMaterial(item: MaterialStockItem, imported: Boolean = false): Long {
        if (item.ge360Id.isBlank()) item.ge360Id = UUID.randomUUID().toString()
        if (!imported) item.updatedAt = maxOf(System.currentTimeMillis(),item.updatedAt+1)
        val values = ContentValues().apply {
            put("ge360_id", item.ge360Id)
            put("catalog_ge360_id", item.catalogGe360Id)
            put("name", item.name.trim())
            put("category", item.category.trim().ifBlank { "Altro" })
            put("unit", item.unit.trim().ifBlank { "pz" })
            put("brand", item.brand.trim())
            put("supplier", item.supplier.trim())
            put("package_size", item.packageSize.coerceAtLeast(0.0))
            put("package_unit", item.packageUnit.trim())
            put("stock_qty", item.stockQty)
            put("min_qty", item.minQty.coerceAtLeast(0.0))
            put("target_qty", item.targetQty.coerceAtLeast(0.0))
            put("avg_unit_cost", item.avgUnitCost.coerceAtLeast(0.0))
            put("location", item.location.trim())
            put("barcode", item.barcode.trim())
            put("note", item.note.trim())
            put("active", if (item.active) 1 else 0)
            put("updated_at", item.updatedAt)
        }
        return if (item.id > 0) {
            requireSingleUpdate(writableDatabase.update("materials", values, "id=?", arrayOf(item.id.toString())))
            item.id
        } else {
            writableDatabase.insertOrThrow("materials", null, values).also { item.id = it }
        }
    }

    fun deactivate(id: Long) = writableDatabase.atomicWrite {
        val current = findOne("id=?",arrayOf(id.toString())) ?: error("Materiale non disponibile")
        require(current.stockQty == 0.0) { "Materiale con giacenza: verifica prima di disattivare" }
        requireSingleUpdate(writableDatabase.update(
            "materials",
            ContentValues().apply {
                put("active", 0)
                put("updated_at", System.currentTimeMillis())
            },
            "id=?",
            arrayOf(id.toString())
        ))
    }

    fun findByGe360(id: String): MaterialStockItem? = findOne("ge360_id=?", arrayOf(id))

    fun findByCatalogGe360(id: String): MaterialStockItem? {
        if (id.isBlank()) return null
        return findOne("catalog_ge360_id=?", arrayOf(id))
    }

    fun findByName(name: String, unit: String = ""): MaterialStockItem? {
        if (name.isBlank()) return null
        val selection = if (unit.isBlank()) "active=1 AND name=? COLLATE NOCASE" else "active=1 AND name=? COLLATE NOCASE AND unit=? COLLATE NOCASE"
        val args = if (unit.isBlank()) arrayOf(name.trim()) else arrayOf(name.trim(), unit.trim())
        return findOne(selection, args)
    }

    /**
     * Registra un movimento e aggiorna la giacenza nella stessa transazione.
     * La quantità ricevuta è sempre assoluta; il segno viene deciso dal tipo.
     */
    fun recordMovement(
        item: MaterialStockItem,
        type: String,
        quantity: Double,
        unitCost: Double = 0.0,
        jobsiteId: String = "",
        jobsiteCode: String = "",
        jobsiteTitle: String = "",
        note: String = "",
        requestId: String = ""
    ): MaterialStockMovement = writableDatabase.atomicWrite {
        recordMovementLocked(item,type,quantity,unitCost,jobsiteId,jobsiteCode,jobsiteTitle,note,requestId,null)
    }

    private fun recordMovementLocked(
        item: MaterialStockItem, type: String, quantity: Double, unitCost: Double,
        jobsiteId: String, jobsiteCode: String, jobsiteTitle: String, note: String,
        requestId: String, reversal: MaterialStockMovement?
    ): MaterialStockMovement {
        require(item.ge360Id.isNotBlank() && quantity.isFinite() && quantity > 0 &&
            unitCost.isFinite() && unitCost >= 0 && type in MaterialStockMovement.TYPES)
        val current = findByGe360(item.ge360Id) ?: error("Materiale non trovato")
        require(current.active && current.unit == item.unit) { "Materiale disattivato o unità cambiata" }
        require(type != MaterialStockMovement.TYPE_CONSUME || jobsiteId.isNotBlank()) { "Seleziona il cantiere del consumo" }
        require(type !in listOf(MaterialStockMovement.TYPE_ADJUST_PLUS,MaterialStockMovement.TYPE_ADJUST_MINUS,
            MaterialStockMovement.TYPE_RETURN) || note.trim().length >= 8) { "Indica il motivo della rettifica o del reso" }
        require(requestId.isBlank() || (type == MaterialStockMovement.TYPE_CONSUME && reversal == null))
        val signed = if (type in listOf(MaterialStockMovement.TYPE_CONSUME,MaterialStockMovement.TYPE_ADJUST_MINUS)) -quantity else quantity
        val id = when {
            reversal != null -> InventoryMovementPolicy.reversalMovementId(reversal.ge360Id)
            requestId.isNotBlank() -> InventoryMovementPolicy.requestMovementId(requestId)
            else -> UUID.randomUUID().toString()
        }
        findMovementByGe360(id)?.let { previous ->
            require(previous.materialGe360Id == current.ge360Id && previous.type == type &&
                previous.quantity == signed && previous.unit == current.unit && previous.jobsiteId == jobsiteId &&
                previous.requestId == requestId && previous.reversesId == reversal?.ge360Id.orEmpty()) {
                "Operazione già registrata con dati differenti"
            }
            require(requestId.isBlank() || findMovementByGe360(InventoryMovementPolicy.reversalMovementId(previous.ge360Id)) == null) {
                "Prelievo già stornato: occorre una nuova richiesta"
            }
            return previous
        }
        val newStock = InventoryMovementPolicy.stockAfter(current.stockQty,signed)
        // Outgoing cost is the current weighted average, not an edited dialog price.
        // Incoming corrections without an explicit rate use the current rate.
        val rate = reversal?.unitCost ?: if (signed < 0) current.avgUnitCost
            else if (unitCost > 0) unitCost else current.avgUnitCost
        val value = reversal?.valueCents ?: if (rate > 0) InventoryMovementPolicy.valueCents(signed,rate) else -1L
        val now = maxOf(System.currentTimeMillis(),current.updatedAt+1)
        val movement = MaterialStockMovement(ge360Id=id,materialGe360Id=current.ge360Id,
            materialName=current.name,type=type,quantity=signed,unit=current.unit,unitCost=rate,
            jobsiteId=jobsiteId,jobsiteCode=jobsiteCode,jobsiteTitle=jobsiteTitle,note=note.trim(),
            createdAt=now,valueCents=value,requestId=requestId,reversesId=reversal?.ge360Id.orEmpty())
        val avgCost = if (signed > 0) InventoryMovementPolicy.average(current.stockQty,current.avgUnitCost,signed,rate)
            else current.avgUnitCost
        val db=writableDatabase
        requireSingleUpdate(db.update("materials",ContentValues().apply {
            put("stock_qty",newStock); put("avg_unit_cost",avgCost); put("updated_at",now)
        },"ge360_id=? AND updated_at=?",arrayOf(current.ge360Id,current.updatedAt.toString())))
        movement.id=db.insertOrThrow("material_movements",null,movementValues(movement))
        return movement
    }

    /** Full return of a recorded consumption, linked and never deleting the original.
     * Legacy unknown costs cannot be silently revalued. */
    fun reverseConsumption(id: String, reason: String): MaterialStockMovement = writableDatabase.atomicWrite {
        require(reason.trim().length >= 8)
        val original = findMovementByGe360(id) ?: error("Consumo non disponibile")
        require(original.type == MaterialStockMovement.TYPE_CONSUME && original.quantity < 0 &&
            original.valueCents >= 0 && original.reversesId.isBlank()) { "Consumo storico non valorizzato o non stornabile" }
        require(expenseLinks().none { it.active && it.movementId == id }) {
            "Annulla prima la riconciliazione con Spese"
        }
        val material = findByGe360(original.materialGe360Id) ?: error("Materiale assente")
        recordMovementLocked(material,MaterialStockMovement.TYPE_RETURN,-original.quantity,original.unitCost,
            original.jobsiteId,original.jobsiteCode,original.jobsiteTitle,reason,"",original)
    }

    fun requestMovement(requestId: String): MaterialStockMovement? =
        findMovementByGe360(InventoryMovementPolicy.requestMovementId(requestId))

    fun movements(materialGe360Id: String = "", limit: Int = 200): List<MaterialStockMovement> {
        val where = if (materialGe360Id.isBlank()) null else "material_ge360_id=?"
        val args = if (materialGe360Id.isBlank()) null else arrayOf(materialGe360Id)
        val out = mutableListOf<MaterialStockMovement>()
        readableDatabase.query(
            "material_movements",
            null,
            where,
            args,
            null,
            null,
            "created_at DESC",
            limit.coerceIn(1, 1000).toString()
        ).use { c -> while (c.moveToNext()) out += movementFromCursor(c) }
        return out
    }

    /**
     * Complete local ledger, not the paginated UX list.
     * Used for full backups and for consumption comparisons with completeHistory=true.
     */
    fun allMovementHistory(
        materialGe360Id: String = "",
        jobsiteGe360Id: String? = null
    ): List<MaterialStockMovement> {
        val filters = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (materialGe360Id.isNotBlank()) {
            filters += "material_ge360_id=?"
            args += materialGe360Id
        }
        if (!jobsiteGe360Id.isNullOrBlank()) {
            filters += "jobsite_id=?"
            args += jobsiteGe360Id
        }
        val result = mutableListOf<MaterialStockMovement>()
        readableDatabase.query(
            "material_movements", null,
            filters.takeIf { it.isNotEmpty() }?.joinToString(" AND "),
            args.takeIf { it.isNotEmpty() }?.toTypedArray(),
            null, null, "created_at ASC, id ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) result += movementFromCursor(cursor)
        }
        return result
    }

    fun summary(): MaterialInventorySummary {
        val materials = list()
        val movementCount = readableDatabase.rawQuery("SELECT COUNT(*) FROM material_movements", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        return MaterialInventorySummary(
            activeMaterials = materials.size,
            lowStock = materials.count { it.isLow },
            unitsInStock = materials.sumOf { it.stockQty.coerceAtLeast(0.0) },
            inventoryValue = materials.sumOf { it.inventoryValue },
            movements = movementCount
        )
    }

    /** Full history is required for backup, never silently truncate this export. */
    fun exportJson(): String = writableDatabase.atomicWrite {
        val root = JSONObject()
            .put("schema", SCHEMA)
            .put("exportedAt", System.currentTimeMillis())
            .put("completeMovementHistory", hasCompleteMovementHistory())
            .put("materials", JSONArray().apply { allMaterials().forEach { put(materialToJson(it)) } })
            .put("movements", JSONArray().apply { allMovementHistory().forEach { put(movementToJson(it)) } })
            .put("expenseLinks",JSONArray().apply { expenseLinks().forEach { put(linkJson(it)) } })
        root.toString(2)
    }

    /**
     * Bounded view for Data Hub. Full backup stays unchanged.
     * If more events exist than are included, no client may treat the snapshot
     * as a complete accounting history or calculate a confirmed variance.
     */
    fun exportSyncJson(limit: Int = 500): String = writableDatabase.atomicWrite {
        val bounded = limit.coerceIn(1, 1000)
        val total = readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM material_movements", null
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        JSONObject()
            .put("schema", SCHEMA)
            .put("exportedAt", System.currentTimeMillis())
            .put("completeMovementHistory", hasCompleteMovementHistory() && total <= bounded)
            .put("expenseLinksIncluded", false)
            .put("totalMovementCount", total)
            .put("syncedMovementCount", minOf(total, bounded.toLong()))
            .put("materials", JSONArray().apply {
                allMaterials().forEach { put(materialToJson(it)) }
            })
            .put("movements", JSONArray().apply {
                movements(limit = bounded).forEach { put(movementToJson(it)) }
            })
            .toString(2)
    }

    fun importJson(json: String, replaceAll: Boolean): Int {
        val root = JSONObject(json)
        require(root.optString("schema") == SCHEMA) { "Formato Materiali 2.0 non riconosciuto" }
        val sourceHistoryComplete = root.optBoolean("completeMovementHistory", false)
        val materialRows = root.getJSONArray("materials")
        val movementRows = root.getJSONArray("movements")
        require((0 until materialRows.length()).map { materialRows.getJSONObject(it).getString("ge360Id") }.distinct().size == materialRows.length())
        require((0 until movementRows.length()).map { movementRows.getJSONObject(it).getString("ge360Id") }.distinct().size == movementRows.length())
        var count = 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            val hadCompleteHistory = hasCompleteMovementHistory()
            val existingMaterials = allMaterials().map { it.ge360Id }.toSet()
            if (replaceAll) {
                db.delete("inventory_expense_links",null,null)
                db.delete("material_movements", null, null)
                db.delete("materials", null, null)
            }
            materialRows.let { rows ->
                for (i in 0 until rows.length()) {
                    val item = materialFromJson(rows.getJSONObject(i))
                    require(item.ge360Id.isNotBlank() && item.name.isNotBlank() &&
                        item.stockQty.isFinite() && item.stockQty >= 0 &&
                        item.avgUnitCost.isFinite() && item.avgUnitCost >= 0) {
                        "Anagrafica materiale non valida nel backup"
                    }
                    val existing = findByGe360(item.ge360Id)
                    if (existing == null) {
                        persistMaterial(item, imported=true)
                        count++
                    } else {
                        // In merge mode, never overwrite real stock or a more recent catalog.
                        // Timestamp is not a business value and save() refreshes it.
                        require(existing.copy(id = 0, updatedAt = 0) ==
                            item.copy(id = 0, updatedAt = 0)) {
                            "Materiale con UUID già presente e dati divergenti: ripristino annullato"
                        }
                    }
                }
            }
            movementRows.let { rows ->
                for (i in 0 until rows.length()) {
                    val movement = movementFromJson(rows.getJSONObject(i))
                    require(movement.ge360Id.isNotBlank() && movement.materialGe360Id.isNotBlank() &&
                        movement.type in MaterialStockMovement.TYPES &&
                        movement.quantity.isFinite() && movement.quantity != 0.0 &&
                        movement.unitCost.isFinite() && movement.unitCost >= 0.0 &&
                        findByGe360(movement.materialGe360Id) != null) {
                        "Movimento materiale non valido o senza anagrafica"
                    }
                    val existing = findMovementByGe360(movement.ge360Id)
                    if (existing == null) {
                        require(replaceAll || movement.materialGe360Id !in existingMaterials) {
                            "Nuovi movimenti per materiale già presente: merge non sicuro"
                        }
                        db.insertOrThrow("material_movements", null, movementValues(movement))
                        count++
                    } else {
                        require(existing.copy(id = 0) == movement.copy(id = 0)) {
                            "Movimento con UUID già presente e dati divergenti: ripristino annullato"
                        }
                    }
                }
            }
            val rows = allMovementHistory()
            val byId = rows.associateBy { it.ge360Id }
            rows.forEach { row ->
                require(row.valueCents >= -1L)
                if (row.valueCents >= 0) {
                    require(row.valueCents == InventoryMovementPolicy.valueCents(row.quantity,row.unitCost) &&
                        ((row.quantity < 0) == (row.type in listOf(MaterialStockMovement.TYPE_CONSUME,MaterialStockMovement.TYPE_ADJUST_MINUS)))) {
                        "Valore o segno movimento non coerente"
                    }
                }
                if (row.requestId.isNotBlank()) require(row.type == MaterialStockMovement.TYPE_CONSUME &&
                    row.ge360Id == InventoryMovementPolicy.requestMovementId(row.requestId))
                if (row.reversesId.isNotBlank()) {
                    val original = byId[row.reversesId] ?: error("Consumo originale assente")
                    require(original.type == MaterialStockMovement.TYPE_CONSUME && row.type == MaterialStockMovement.TYPE_RETURN &&
                        row.materialGe360Id == original.materialGe360Id && row.unit == original.unit &&
                        row.jobsiteId == original.jobsiteId && row.quantity == -original.quantity &&
                        row.valueCents == original.valueCents && original.valueCents >= 0 &&
                        row.unitCost == original.unitCost && row.ge360Id == InventoryMovementPolicy.reversalMovementId(original.ge360Id))
                }
            }
            val incomingLinks = root.optJSONArray("expenseLinks")
            if (incomingLinks != null) {
                for (i in 0 until incomingLinks.length()) {
                    val link = linkFromJson(incomingLinks.getJSONObject(i))
                    val old = expenseLinks().singleOrNull { it.id == link.id }
                    require(byId[link.movementId]?.let { it.type == MaterialStockMovement.TYPE_CONSUME &&
                        it.jobsiteId == link.expense.job && it.valueCents >= link.cents } == true)
                    if (old != null) require(old == link) { "Riconciliazione Spese divergente" }
                    else insertExpenseLink(db,link)
                }
            }
            val acceptedLinks = mutableListOf<InventoryExpenseReconciliation.Link>()
            expenseLinks().filter { it.active }.forEach { link ->
                InventoryExpenseReconciliation.validate(link,consumptionFact(link.movementId),acceptedLinks)
                acceptedLinks += link
            }
            val complete = (if(replaceAll) sourceHistoryComplete else hadCompleteHistory && sourceHistoryComplete) &&
                runCatching { balancesAgree(db) }.getOrDefault(false)
            setCompleteness(db,complete)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return count
    }

    private fun allMaterials(): List<MaterialStockItem> {
        val out = mutableListOf<MaterialStockItem>()
        readableDatabase.query("materials", null, null, null, null, null, "name COLLATE NOCASE").use { c ->
            while (c.moveToNext()) out += materialFromCursor(c)
        }
        return out
    }

    private fun findOne(selection: String, args: Array<String>): MaterialStockItem? {
        readableDatabase.query("materials", null, selection, args, null, null, null, "1").use { c ->
            return if (c.moveToFirst()) materialFromCursor(c) else null
        }
    }

    private fun findMovementByGe360(ge360Id: String): MaterialStockMovement? {
        if (ge360Id.isBlank()) return null
        return readableDatabase.query(
            "material_movements", null, "ge360_id=?", arrayOf(ge360Id),
            null, null, null, "1"
        ).use { c -> if (c.moveToFirst()) movementFromCursor(c) else null }
    }

    private fun movementExists(ge360Id: String): Boolean {
        if (ge360Id.isBlank()) return false
        readableDatabase.rawQuery(
            "SELECT 1 FROM material_movements WHERE ge360_id=? LIMIT 1",
            arrayOf(ge360Id)
        ).use { return it.moveToFirst() }
    }

    private fun materialFromCursor(c: Cursor) = MaterialStockItem(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
        catalogGe360Id = c.getString(c.getColumnIndexOrThrow("catalog_ge360_id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        category = c.getString(c.getColumnIndexOrThrow("category")),
        unit = c.getString(c.getColumnIndexOrThrow("unit")),
        brand = c.getString(c.getColumnIndexOrThrow("brand")),
        supplier = c.getString(c.getColumnIndexOrThrow("supplier")),
        packageSize = c.getDouble(c.getColumnIndexOrThrow("package_size")),
        packageUnit = c.getString(c.getColumnIndexOrThrow("package_unit")),
        stockQty = c.getDouble(c.getColumnIndexOrThrow("stock_qty")),
        minQty = c.getDouble(c.getColumnIndexOrThrow("min_qty")),
        targetQty = c.getDouble(c.getColumnIndexOrThrow("target_qty")),
        avgUnitCost = c.getDouble(c.getColumnIndexOrThrow("avg_unit_cost")),
        location = c.getString(c.getColumnIndexOrThrow("location")),
        barcode = c.getString(c.getColumnIndexOrThrow("barcode")),
        note = c.getString(c.getColumnIndexOrThrow("note")),
        active = c.getInt(c.getColumnIndexOrThrow("active")) == 1,
        updatedAt = c.getLong(c.getColumnIndexOrThrow("updated_at"))
    )

    private fun movementFromCursor(c: Cursor) = MaterialStockMovement(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        ge360Id = c.getString(c.getColumnIndexOrThrow("ge360_id")),
        materialGe360Id = c.getString(c.getColumnIndexOrThrow("material_ge360_id")),
        materialName = c.getString(c.getColumnIndexOrThrow("material_name")),
        type = c.getString(c.getColumnIndexOrThrow("type")),
        quantity = c.getDouble(c.getColumnIndexOrThrow("quantity")),
        unit = c.getString(c.getColumnIndexOrThrow("unit")),
        unitCost = c.getDouble(c.getColumnIndexOrThrow("unit_cost")),
        jobsiteId = c.getString(c.getColumnIndexOrThrow("jobsite_id")),
        jobsiteCode = c.getString(c.getColumnIndexOrThrow("jobsite_code")),
        jobsiteTitle = c.getString(c.getColumnIndexOrThrow("jobsite_title")),
        note = c.getString(c.getColumnIndexOrThrow("note")),
        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at")),
        valueCents = c.getLong(c.getColumnIndexOrThrow("value_cents")),
        requestId = c.getString(c.getColumnIndexOrThrow("request_id")),
        reversesId = c.getString(c.getColumnIndexOrThrow("reverses_id"))
    )

    private fun movementValues(x: MaterialStockMovement) = ContentValues().apply {
        put("ge360_id", x.ge360Id)
        put("material_ge360_id", x.materialGe360Id)
        put("material_name", x.materialName)
        put("type", x.type)
        put("quantity", x.quantity)
        put("unit", x.unit)
        put("unit_cost", x.unitCost)
        put("jobsite_id", x.jobsiteId)
        put("jobsite_code", x.jobsiteCode)
        put("jobsite_title", x.jobsiteTitle)
        put("note", x.note)
        put("created_at", x.createdAt)
        put("value_cents",x.valueCents); put("request_id",x.requestId); put("reverses_id",x.reversesId)
    }

    private fun materialToJson(x: MaterialStockItem) = JSONObject()
        .put("ge360Id", x.ge360Id)
        .put("catalogGe360Id", x.catalogGe360Id)
        .put("name", x.name)
        .put("category", x.category)
        .put("unit", x.unit)
        .put("brand", x.brand)
        .put("supplier", x.supplier)
        .put("packageSize", x.packageSize)
        .put("packageUnit", x.packageUnit)
        .put("stockQty", x.stockQty)
        .put("minQty", x.minQty)
        .put("targetQty", x.targetQty)
        .put("avgUnitCost", x.avgUnitCost)
        .put("location", x.location)
        .put("barcode", x.barcode)
        .put("note", x.note)
        .put("active", x.active)
        .put("updatedAt", x.updatedAt)

    private fun movementToJson(x: MaterialStockMovement) = JSONObject()
        .put("ge360Id", x.ge360Id)
        .put("materialGe360Id", x.materialGe360Id)
        .put("materialName", x.materialName)
        .put("type", x.type)
        .put("quantity", x.quantity)
        .put("unit", x.unit)
        .put("unitCost", x.unitCost)
        .put("jobsiteId", x.jobsiteId)
        .put("jobsiteCode", x.jobsiteCode)
        .put("jobsiteTitle", x.jobsiteTitle)
        .put("note", x.note)
        .put("createdAt", x.createdAt)
        .put("valueCents",x.valueCents).put("requestId",x.requestId).put("reversesId",x.reversesId)

    private fun materialFromJson(o: JSONObject) = MaterialStockItem(
        ge360Id = o.optString("ge360Id", UUID.randomUUID().toString()),
        catalogGe360Id = o.optString("catalogGe360Id"),
        name = o.optString("name"),
        category = o.optString("category", "Altro"),
        unit = o.optString("unit", "pz"),
        brand = o.optString("brand"),
        supplier = o.optString("supplier"),
        packageSize = o.optDouble("packageSize", 1.0),
        packageUnit = o.optString("packageUnit"),
        stockQty = o.optDouble("stockQty", 0.0),
        minQty = o.optDouble("minQty", 0.0),
        targetQty = o.optDouble("targetQty", 0.0),
        avgUnitCost = o.optDouble("avgUnitCost", 0.0),
        location = o.optString("location"),
        barcode = o.optString("barcode"),
        note = o.optString("note"),
        active = o.optBoolean("active", true),
        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
    )

    private fun movementFromJson(o: JSONObject) = MaterialStockMovement(
        ge360Id = o.optString("ge360Id", UUID.randomUUID().toString()),
        materialGe360Id = o.optString("materialGe360Id"),
        materialName = o.optString("materialName"),
        type = o.optString("type", MaterialStockMovement.TYPE_LOAD),
        quantity = o.optDouble("quantity", 0.0),
        unit = o.optString("unit", "pz"),
        unitCost = o.optDouble("unitCost", 0.0),
        jobsiteId = o.optString("jobsiteId"),
        jobsiteCode = o.optString("jobsiteCode"),
        jobsiteTitle = o.optString("jobsiteTitle"),
        note = o.optString("note"),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        valueCents = if (o.has("valueCents")) o.getLong("valueCents") else -1L,
        requestId = o.optString("requestId"), reversesId = o.optString("reversesId")
    )

    private fun clean(value: Double): String = if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(value)

    companion object {
        const val SCHEMA = "ge360.materials.v2"
        private const val DB_NAME = "ge360_materials_v2.db"
        private const val DB_VERSION = 2
    }
}
