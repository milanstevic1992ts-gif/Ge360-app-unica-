package it.edilmilan.ge360.preventivi

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Preventivo veloce (Figma "PV·1" e "PV·2"): si spuntano piu' lavorazioni, poi
 * in una sola pagina si mettono quantita' e prezzi di tutte e si aggiungono insieme.
 * Regole pure con i loro test ([MultiWorkCartTest]).
 */
object MultiWorkCart {
    /** Una lavorazione spuntata, con da dove viene il prezzo proposto. */
    data class Picked(val key: String, val item: EstimateItem, val source: String)

    fun isLump(item: EstimateItem): Boolean = item.priceMode == "body" || item.unit in listOf("corpo", "forfait")

    /** Totale riga come lo calcola il preventivo (stesso motore, stessi arrotondamenti). */
    fun lineTotal(item: EstimateItem): Double = calculateItemTotal(item.copy(included = true, optional = false), 2)

    fun total(items: List<EstimateItem>): Double =
        items.fold(BigDecimal.ZERO) { acc, it -> acc + BigDecimal.valueOf(lineTotal(it)) }
            .setScale(2, RoundingMode.HALF_UP).toDouble()

    /**
     * Cosa manca prima di aggiungere: una lavorazione a misura senza quantita'.
     * Il prezzo a zero e' permesso ("prezzo da mettere"): il preventivo lo segnala
     * e non si puo' accettare finche' non c'e'.
     */
    fun problems(items: List<EstimateItem>): List<String> =
        items.filter { !isLump(it) && it.quantity <= 0.0 }.map { "${it.name}: scrivi la quantità" }

    fun withoutPrice(items: List<EstimateItem>): Int = items.count { it.unitPrice <= 0.0 }

    /** Gli ambienti in cui questa lavorazione c'e' gia', anche dentro un ambiente a corpo. */
    fun presentIn(items: List<EstimateItem>, code: String): List<String> = if (code.isBlank()) emptyList()
        else items.filter { item -> RoomLump.parts(item).any { it.priceListCode == code } }
            .map { EstimateCart.roomLabel(it.room) }.distinct()

    /** Aggiunge o toglie dalla selezione mantenendo l'ordine dei tocchi. */
    fun <T> toggle(selection: LinkedHashMap<String, T>, key: String, value: () -> T): Boolean =
        if (selection.remove(key) != null) false else { selection[key] = value(); true }
}

/**
 * "Prezzo concordato" all'accettazione: se il cliente ha accettato un prezzo
 * diverso dal totale, la differenza va nell'arrotondamento del preventivo, cosi'
 * le voci restano quelle e il totale e' esattamente quello concordato.
 */
object AgreedPrice {
    /** L'arrotondamento che porta il totale a [agreed]; null se il prezzo non si puo' ottenere. */
    fun roundingFor(record: EstimateRecord, agreed: Double): Double? {
        if (!agreed.isFinite() || agreed < 0.0) return null
        val trial = record.copy(items = record.items.map { it.copy() }.toMutableList(), rounding = 0.0)
        recalculateEstimate(trial)
        val rounding = BigDecimal.valueOf(agreed).subtract(BigDecimal.valueOf(trial.finalTotal))
            .setScale(2, RoundingMode.HALF_UP).toDouble()
        trial.rounding = rounding
        recalculateEstimate(trial)
        return rounding.takeIf { kotlin.math.abs(trial.finalTotal - agreed) < 0.005 }
    }
}
