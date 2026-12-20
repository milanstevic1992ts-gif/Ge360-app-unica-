package it.edilmilan.ge360.preventivi

import java.text.NumberFormat
import java.util.Locale

/** Le tre scelte del flusso Preventivi semplice. */
enum class SimplePriceMode { MEASURED, MEASURED_TO_DEFINE, LUMP_SUM }

/**
 * Regole del flusso Preventivi semplice.
 *
 * Non introduce colonne nuove: ogni scelta e' salvata nel modello esistente di
 * [EstimateItem]. Una voce "prezzo da definire" e' una voce a misura con prezzo
 * unitario zero che porta [TO_DEFINE_MARKER] nelle note interne (il cliente non le
 * vede mai). Finche' ne esiste una, il preventivo puo' restare solo in Bozza o
 * Da controllare: il prezzo va messo prima dell'invio.
 */
object SimpleEstimatePricing {
    const val TO_DEFINE_MARKER = "[PREZZO DA DEFINIRE]"
    const val MAX_VALUE = 10_000_000.0
    val MEASURE_UNITS = listOf("m²", "ml", "cad.")
    val OPEN_STATES = setOf(EstimateStatuses.DRAFT, EstimateStatuses.REVIEW)
    private val LUMP_UNITS = setOf("corpo", "forfait")

    fun isLump(item: EstimateItem): Boolean = item.priceMode == "body" || item.unit in LUMP_UNITS

    /** Il segno vale solo finche' manca il prezzo: se l'editor completo lo mette, la voce si sblocca. */
    fun isToDefine(item: EstimateItem): Boolean =
        item.included && !item.optional && (item.unitPrice <= 0.0 || (!isLump(item) && item.quantity <= 0.0)) &&
            item.internalNote.contains(TO_DEFINE_MARKER)

    fun pendingItems(record: EstimateRecord): List<EstimateItem> = record.items.filter(::isToDefine)

    /** Bozza e Da controllare sono sempre permessi; gli altri stati solo senza prezzi da definire. */
    fun mayUseStatus(record: EstimateRecord, status: String): Boolean =
        status in OPEN_STATES || pendingItems(record).isEmpty()

    fun modeOf(item: EstimateItem): SimplePriceMode = when {
        isLump(item) -> SimplePriceMode.LUMP_SUM
        isToDefine(item) && item.quantity > 0 && item.unitPrice <= 0 -> SimplePriceMode.MEASURED_TO_DEFINE
        else -> SimplePriceMode.MEASURED
    }

    /** L'unita' per una voce a misura: quella indicata, o m² quando il catalogo dice "a corpo". */
    fun measureUnit(unit: String): String =
        unit.trim().takeIf { it.isNotEmpty() && it !in LUMP_UNITS } ?: "m²"

    fun unitName(unit: String): String = when (unit) {
        "m²" -> "Metri quadri"
        "ml" -> "Metri lineari"
        "cad." -> "Pezzi"
        else -> unit
    }

    fun unitPriceLabel(unit: String): String = when (unit) {
        "m²" -> "Prezzo al m²"
        "ml" -> "Prezzo al metro"
        "cad." -> "Prezzo al pezzo"
        else -> "Prezzo per $unit"
    }

    /** Il motivo per cui i valori non vanno bene, oppure null se si puo' salvare. */
    fun problem(mode: SimplePriceMode, quantity: Double?, price: Double?): String? {
        fun valid(v: Double?) = v != null && v.isFinite() && v > 0.0 && v <= MAX_VALUE
        return when (mode) {
            SimplePriceMode.MEASURED -> when {
                !valid(quantity) -> "Inserisci la quantità"
                !valid(price) -> "Inserisci il prezzo, oppure scegli «senza prezzo»"
                else -> null
            }
            SimplePriceMode.MEASURED_TO_DEFINE -> if (!valid(quantity)) "Inserisci la quantità" else null
            SimplePriceMode.LUMP_SUM -> if (!valid(price)) "Inserisci il prezzo a corpo" else null
        }
    }

    /**
     * Scrive la scelta sulla voce. Non tocca identita', nome, descrizione, sezione
     * o ambiente; le note interne dell'utente restano.
     */
    fun apply(item: EstimateItem, mode: SimplePriceMode, quantity: Double?, unit: String, price: Double?) {
        problem(mode, quantity, price)?.let { throw IllegalArgumentException(it) }
        when (mode) {
            SimplePriceMode.MEASURED -> {
                item.priceMode = "unit"; item.unit = measureUnit(unit)
                item.quantity = quantity!!; item.unitPrice = price!!
            }
            SimplePriceMode.MEASURED_TO_DEFINE -> {
                item.priceMode = "unit"; item.unit = measureUnit(unit)
                item.quantity = quantity!!; item.unitPrice = 0.0
            }
            SimplePriceMode.LUMP_SUM -> {
                item.priceMode = "body"; item.unit = "corpo"
                item.quantity = 1.0; item.unitPrice = price!!
            }
        }
        item.included = true
        item.optional = false
        item.internalNote = withMarker(item.internalNote, mode == SimplePriceMode.MEASURED_TO_DEFINE)
        item.total = calculateItemTotal(item)
    }

    /** Solo i campi vuoti sono rinviabili. Un numero errato resta un errore. */
    fun applyDraft(item: EstimateItem, mode: SimplePriceMode, rawQuantity: String, unit: String, rawPrice: String) {
        fun optional(raw: String, field: String): Double? {
            if (raw.isBlank()) return null
            return parseNumber(raw)?.takeIf { it > 0 }
                ?: throw IllegalArgumentException("$field non valido. Correggi o lascia vuoto.")
        }
        val lump = mode == SimplePriceMode.LUMP_SUM
        val q = if (lump) 1.0 else optional(rawQuantity, "Valore quantità")
        val price = if (mode == SimplePriceMode.MEASURED_TO_DEFINE) null else optional(rawPrice, "Prezzo")
        if (q != null && price != null) return apply(item, mode, q, unit, price)
        item.unit = if (lump) "corpo" else measureUnit(unit)
        item.priceMode = if (lump) "body" else "unit"
        item.quantity = q ?: 0.0
        item.unitPrice = price ?: 0.0
        item.included = true
        item.optional = false
        item.internalNote = withMarker(item.internalNote, true)
        item.total = 0.0
    }

    fun pendingLabel(item: EstimateItem): String = when {
        isLump(item) -> "A corpo · prezzo da definire"
        item.quantity <= 0 && item.unitPrice <= 0 -> "Quantità e prezzo da definire"
        item.quantity <= 0 -> "${money(item.unitPrice)}/${item.unit} · quantità da definire"
        else -> "${quantity(item.quantity)} ${item.unit} · prezzo da definire"
    }

    internal fun withMarker(note: String, on: Boolean): String {
        val clean = note.replace(TO_DEFINE_MARKER, "").trim()
        return if (on) listOf(TO_DEFINE_MARKER, clean).filter { it.isNotEmpty() }.joinToString("\n") else clean
    }

    /** La riga breve mostrata nell'app, es. "24 m² × 28,00 € = 672,00 €". */
    fun lineLabel(item: EstimateItem): String = if (isToDefine(item)) pendingLabel(item) else when (modeOf(item)) {
        SimplePriceMode.MEASURED ->
            "${quantity(item.quantity)} ${item.unit} × ${money(item.unitPrice)} = ${money(calculateItemTotal(item))}"
        SimplePriceMode.MEASURED_TO_DEFINE -> "${quantity(item.quantity)} ${item.unit} · prezzo da definire"
        SimplePriceMode.LUMP_SUM -> "A corpo · ${money(item.unitPrice)}"
    }

    /**
     * Il flusso semplice modifica solo voci che sa leggere per intero. Le voci
     * legate a rilievi, ambienti, configuratori bagno o opzioni restano
     * all'editor completo.
     */
    fun simpleEditable(item: EstimateItem): Boolean =
        item.included && !item.optional &&
            !item.internalNote.contains("GE360_", ignoreCase = true) &&
            !item.internalNote.contains("Copia informativa: la metratura", ignoreCase = true) &&
            !item.description.contains("[METRATURA COPIATA DA RIVERIFICARE]", ignoreCase = true) &&
            !item.priceListCode.startsWith("ROOM", ignoreCase = true) &&
            !item.priceListCode.startsWith("BAGNO-") &&
            item.category != "Prezzo ambiente" &&
            item.quantity.isFinite() && item.unitPrice.isFinite()

    fun simpleEditable(record: EstimateRecord): Boolean =
        record.calculationVersion == 2 && record.surchargeType == "none" &&
            record.items.all { simpleEditable(it) }

    /** Accetta "24", "24,5", "1.250,00", "28 €". Null se vuoto o non valido. */
    fun parseNumber(text: String): Double? {
        val s = text.trim().replace(" ", "").replace("\u00A0", "")
            .removeSuffix("€").removeSuffix("m²").trim()
        if (s.isEmpty()) return null
        val normalized = if (s.contains(',')) s.replace(".", "").replace(',', '.') else s
        return normalized.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_VALUE }
    }

    /** Valore da precompilare in un campo: "24", "24,5", "28,00". */
    fun inputText(value: Double, decimals: Boolean): String = when {
        value <= 0.0 || !value.isFinite() -> ""
        decimals -> String.format(Locale.ITALY, "%.2f", value)
        value % 1.0 == 0.0 -> value.toLong().toString()
        else -> String.format(Locale.ITALY, "%.2f", value).trimEnd('0').trimEnd(',')
    }

    fun quantity(value: Double): String = inputText(value, decimals = false).ifEmpty { "0" }

    fun money(value: Double): String = NumberFormat.getCurrencyInstance(Locale.ITALY).format(value)
}
