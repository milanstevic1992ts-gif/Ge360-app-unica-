package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.core.common.economy.EconomicEngine as Money
import org.json.JSONObject
import java.util.UUID

/** Una rettifica firmata in centesimi, separata dalle righe del preventivo. */
data class SiteExtra(
    val site: String, val quote: String, val work: String, val quantity: String, val unit: String,
    val price: Long, val removed: Boolean, val reason: String, val method: String,
    val id: String = UUID.randomUUID().toString(), val created: Long = System.currentTimeMillis(),
    val confirmed: Long = if (method == CHAT) 0 else created
) {
    init {
        require(listOf(site, quote, work, unit, id).all { it.isNotBlank() })
        require(method in methods && created > 0 && (confirmed > 0 || (confirmed == 0L && method == CHAT)))
        require(quantity.matches(Regex("""[0-9]{1,9}(\.[0-9]{1,6})?""")) && quantity.toBigDecimal().signum() > 0)
        require(price > 0)
    }
    val amount = Money.material(quantity.toBigDecimal(), price).also { require(it > 0) } * if (removed) -1 else 1
    fun json() = JSONObject().put("site",site).put("quote",quote).put("work",work)
        .put("quantity",quantity).put("unit",unit).put("price",price).put("removed",removed)
        .put("reason",reason).put("method",method).put("id",id).put("created",created).put("confirmed",confirmed)

    companion object {
        const val CHAT = "Lo chiedo su WhatsApp"
        val methods = listOf(CHAT, "Già detto a voce", "Firmato")
        fun parse(o: JSONObject) = SiteExtra(o.getString("site"), o.getString("quote"), o.getString("work"),
            o.getString("quantity"), o.getString("unit"), o.getLong("price"), o.getBoolean("removed"),
            o.getString("reason"), o.getString("method"), o.getString("id"), o.getLong("created"), o.getLong("confirmed"))
    }
}
