package it.edilmilan.ge360.attrezzi

import org.json.JSONObject
import java.util.UUID

/** Native inventory backup mapping, independent of SQLite. */
internal object InventoryJsonCodec {
    fun materialToJson(x: MaterialStockItem) = JSONObject()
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

    fun movementToJson(x: MaterialStockMovement) = JSONObject()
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

    fun materialFromJson(o: JSONObject) = MaterialStockItem(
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

    fun movementFromJson(o: JSONObject) = MaterialStockMovement(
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

    fun linkJson(x: InventoryExpenseReconciliation.Link) = JSONObject()
        .put("uuid",x.id).put("movementId",x.movementId).put("expenseId",x.expense.id)
        .put("jobsiteId",x.expense.job).put("expenseCents",x.expense.cents).put("expenseDate",x.expense.date)
        .put("cents",x.cents).put("createdAt",x.createdAt).put("reason",x.reason)
        .put("voidedAt",x.voidedAt).put("voidReason",x.voidReason)

    fun linkFromJson(x: JSONObject) = InventoryExpenseReconciliation.Link(
        x.getString("uuid"),x.getString("movementId"),
        InventoryExpenseReconciliation.Expense(x.getString("expenseId"),x.getString("jobsiteId"),
            x.getLong("expenseCents"),x.getString("expenseDate")),
        x.getLong("cents"),x.getLong("createdAt"),x.getString("reason"),
        x.optLong("voidedAt",0),x.optString("voidReason"))
}
