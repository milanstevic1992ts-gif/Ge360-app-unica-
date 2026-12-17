package it.edilmilan.ge360.preventivi

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Un prodotto usato in una lavorazione, con la quantita' reale consumata. */
data class ProductUse(val product: String, val quantity: Double, val unit: String) {
    fun valid(): Boolean = product.isNotBlank() && unit.isNotBlank() && quantity.isFinite() && quantity >= 0.0

    fun toJson(): JSONObject = JSONObject()
        .put("product", product)
        .put("quantity", quantity)
        .put("unit", unit)

    companion object {
        fun fromJson(o: JSONObject) = ProductUse(
            product = o.getString("product"),
            quantity = o.getDouble("quantity"),
            unit = o.getString("unit")
        )
    }
}

/**
 * Evento di consumo: una riga per lavorazione eseguita in un cantiere.
 * L'app registra cio' che e' successo; il server aggrega e rimanda i riepiloghi.
 */
data class WorkConsumptionEvent(
    val id: String = UUID.randomUUID().toString(),
    val jobsiteId: String,
    val workCode: String,
    val workName: String,
    val quantity: Double,
    val unit: String,
    val products: List<ProductUse>,
    val recordedAt: Long = System.currentTimeMillis()
) {
    fun valid(): Boolean = jobsiteId.isNotBlank() && workCode.isNotBlank() &&
        quantity.isFinite() && quantity > 0.0 && unit.isNotBlank() && products.all { it.valid() }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("jobsiteId", jobsiteId)
        .put("workCode", workCode)
        .put("workName", workName)
        .put("quantity", quantity)
        .put("unit", unit)
        .put("products", JSONArray(products.map { it.toJson() }))
        .put("recordedAt", recordedAt)

    companion object {
        fun fromJson(o: JSONObject): WorkConsumptionEvent {
            val array = o.getJSONArray("products")
            return WorkConsumptionEvent(
                id = o.getString("id"),
                jobsiteId = o.getString("jobsiteId"),
                workCode = o.getString("workCode"),
                workName = o.getString("workName"),
                quantity = o.getDouble("quantity"),
                unit = o.getString("unit"),
                products = (0 until array.length()).map { ProductUse.fromJson(array.getJSONObject(it)) },
                recordedAt = o.getLong("recordedAt")
            )
        }

        fun listToJson(events: List<WorkConsumptionEvent>): String =
            JSONArray(events.map { it.toJson() }).toString()

        /** Le righe non leggibili vengono scartate, senza bloccare le altre. */
        fun listFromJson(json: String): List<WorkConsumptionEvent> = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                runCatching { fromJson(array.getJSONObject(index)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * Resa media per unita' di lavoro: quanto prodotto si consuma in media per m² (o ml).
 * Il calcolo e' volutamente semplice: una divisione e una media, cosi' gli agenti
 * locali possono ricordarne il risultato senza fare conti.
 */
object YieldSummary {
    fun averageYield(events: List<WorkConsumptionEvent>, workCode: String, product: String): Double? {
        val samples = events
            .filter { it.workCode == workCode && it.valid() }
            .mapNotNull { event ->
                event.products.firstOrNull { it.product == product }?.let { it.quantity / event.quantity }
            }
        return if (samples.isEmpty()) null else samples.average()
    }
}
