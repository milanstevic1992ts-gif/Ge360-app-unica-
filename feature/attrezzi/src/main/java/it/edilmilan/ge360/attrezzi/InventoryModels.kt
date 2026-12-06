package it.edilmilan.ge360.attrezzi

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
