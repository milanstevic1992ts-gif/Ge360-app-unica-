package it.edilmilan.ge360.preventivi

import java.util.UUID
import java.nio.charset.StandardCharsets

internal data class SavedWorkPrice(
    val item: EstimateItem, val status: String, val at: Long
)

/** Read-only suggestions. No history is inferred from unsaved changes. */
internal class SmartPricing(samples: List<SavedWorkPrice>) {
    private val rows = samples.filter { eligible(it) }.sortedByDescending { it.at }
    private val byKey = rows.groupBy { key(it.item) }

    fun latest(item: EstimateItem): SavedWorkPrice? = byKey[key(item)]?.firstOrNull()

    fun customWorks(): Map<String, SavedWorkPrice> = rows.asSequence()
        .filter { it.item.priceListCode.isBlank() }
        .distinctBy { key(it.item) }.take(100)
        .associateBy { "HIST-" + UUID.nameUUIDFromBytes(key(it.item).toByteArray(StandardCharsets.UTF_8)) }

    companion object {
        val statuses = setOf(EstimateStatuses.DRAFT, EstimateStatuses.REVIEW, EstimateStatuses.READY,
            EstimateStatuses.SENT, EstimateStatuses.ACCEPTED, EstimateStatuses.IN_PROGRESS, EstimateStatuses.COMPLETED)
        private fun text(s: String) = QuickEstimateInput.normalized(s).trim().replace(Regex("\\s+"), " ")
        fun body(item: EstimateItem) = item.priceMode == "body" || item.unit in listOf("corpo", "forfait")
        /** Exact name, description, unit and billing mode; no fuzzy cross-scope prices. */
        fun key(item: EstimateItem): String = listOf(item.priceListCode.trim(), text(item.name),
            text(item.description), text(item.unit), if (body(item)) "body" else "unit")
            .joinToString("") { "${it.length}:$it" }

        fun eligible(sample: SavedWorkPrice): Boolean {
            val item = sample.item
            return sample.status in statuses && item.included && !item.optional &&
                item.unitPrice.isFinite() && item.unitPrice > 0 && item.name.isNotBlank() &&
                item.quantity.isFinite() && (body(item) || item.quantity > 0) &&
                item.category != "Prezzo ambiente" && !RoomLump.isLump(item) &&
                !item.priceListCode.startsWith("ROOM") && !item.priceListCode.startsWith("BAGNO-") &&
                !item.internalNote.contains("GE360_", ignoreCase = true) &&
                !item.internalNote.contains("Copia informativa: la metratura", ignoreCase = true) &&
                !item.description.contains("[METRATURA COPIATA DA RIVERIFICARE]", ignoreCase = true)
        }

        /** Explicit relationships, never inserts or prices work automatically. */
        fun relatedCodes(items: List<EstimateItem>): Set<String> {
            val present = items.filter { it.included && !it.optional }.map { it.priceListCode }.toSet()
            val out = mutableSetOf<String>()
            if (present.any { it in setOf("PAV-SPC-001", "CAP-13") })
                out += setOf("BAT-001", "PAV-AUT-001", "CAP-19")
            if (present.any { it in setOf("PAV-PIA-001", "CAP-14", "CAP-15", "CAP-16") })
                out += setOf("PAV-AUT-001", "BAT-001")
            if (present.any { it in setOf("CAR-CON-001", "CAR-MUR-001", "CAP-11", "CAP-34") })
                out += setOf("CAP-08", "PIT-BIA-001")
            if (present.any { it in setOf("BAG-PIC-001", "BAG-GRA-001", "BAG-STD-001", "CAP-32") })
                out += setOf("CAP-03", "CAP-21")
            return out - items.map { it.priceListCode }.toSet()
        }
    }
}
