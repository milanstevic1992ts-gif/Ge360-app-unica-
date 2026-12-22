package it.edilmilan.ge360.preventivi

import java.util.UUID

/** Cart presentation and safe, explicit operations. No persistence or pricing logic here. */
internal object EstimateCart {
    fun roomLabel(room: String): String = room.trim().ifBlank { "Senza ambiente" }

    fun rooms(items: List<EstimateItem>): List<String> =
        items.map { it.room.trim() }.distinct().sortedWith(compareBy<String> { it.isNotBlank() }.thenBy {
            QuickEstimateInput.normalized(it)
        })

    fun visible(items: List<EstimateItem>, room: String?): List<EstimateItem> =
        if (room == null) items.toList() else items.filter { it.room.trim() == room }

    private fun hasSourceMarker(item: EstimateItem): Boolean =
        item.internalNote.contains("GE360_", ignoreCase = true) ||
            item.description.contains("[METRATURA COPIATA DA RIVERIFICARE]", ignoreCase = true) ||
            item.internalNote.contains("Copia informativa: la metratura", ignoreCase = true)

    private fun isLinkedCode(code: String): Boolean =
        code.startsWith("ROOM/", ignoreCase = true) || code.startsWith("ROOM-MANUAL/", ignoreCase = true)

    fun isStandaloneTechnical(item: EstimateItem): Boolean =
        !hasSourceMarker(item) && !isLinkedCode(item.priceListCode) &&
            (item.priceListCode.startsWith("CAP-") || item.priceListCode.startsWith("BAGNO-"))

    fun canOrganize(item: EstimateItem, activePriceCodes: Set<String>, measured: Boolean): Boolean =
        !measured && !hasSourceMarker(item) && !isLinkedCode(item.priceListCode) &&
            !isStandaloneTechnical(item) &&
            (item.priceListCode.isBlank() || item.priceListCode in activePriceCodes || RoomLump.isLump(item))

    fun duplicate(item: EstimateItem, activePriceCodes: Set<String>, measured: Boolean): EstimateItem? =
        if (!canOrganize(item, activePriceCodes, measured)) null
        else item.copy(id = 0, ge360Id = UUID.randomUUID().toString(), estimateId = 0, total = 0.0)

    /** Move by stable UUID, not filtered adapter position. Never rewrites item contents. */
    fun move(items: MutableList<EstimateItem>, id: String, delta: Int): Boolean {
        if (id.isBlank() || delta !in listOf(-1, 1)) return false
        val from = items.indexOfFirst { it.ge360Id == id }
        val to = from + delta
        if (from !in items.indices || to !in items.indices) return false
        val item = items.removeAt(from)
        items.add(to, item)
        return true
    }
}
