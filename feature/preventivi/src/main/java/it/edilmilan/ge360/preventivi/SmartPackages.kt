package it.edilmilan.ge360.preventivi

import java.util.UUID

internal data class WorkPackage(val id: String, val name: String, val codes: List<String>)
internal data class PackageWork(val item: EstimateItem, val listPrice: Double?)
internal data class PackageSelection(val work: PackageWork, val quantity: String, val price: String)

/** Templates contain only references, not amounts, identities or project data. */
internal object SmartPackages {
    val builtIn = listOf(
        // Il bagno non e' piu' un pacchetto: si fa con il modello unico a corpo (BathroomTemplate).
        WorkPackage("kitchen", "Ristrutturazione cucina", listOf("CAP-01","CAP-02","CAP-03","CAP-05","CAP-04","PAV-PIA-001","BAT-001","CAP-08","PIT-BIA-001","CAP-42")),
        WorkPackage("home", "Ristrutturazione appartamento", listOf("CAP-01","CAP-02","CAP-03","CAP-04","CAP-05","CAP-06","CAP-08","PIT-BIA-001","CAP-42")),
        WorkPackage("paint", "Tinteggiatura e rasature", listOf("CAP-01","RAS-RETE-001","CAP-08","PIT-BIA-001","CAP-42")),
        WorkPackage("spc", "Pavimento SPC / LVT", listOf("CAP-02","CAP-03","PAV-AUT-001","PAV-SPC-001","BAT-001","CAP-19","CAP-42")),
        WorkPackage("tiles", "Pavimenti e rivestimenti", listOf("CAP-02","CAP-03","PAV-AUT-001","PAV-PIA-001","BAT-001","CAP-42")),
        WorkPackage("drywall", "Controsoffitto in cartongesso", listOf("CAP-01","CAR-CON-001","CAP-08","PIT-BIA-001","CAP-42")),
        WorkPackage("terrace", "Terrazzo e balcone", listOf("CAP-01","CAP-02","CAP-03","CAP-06","CAP-20","PAV-PIA-001","CAP-41","CAP-42")),
        WorkPackage("demo", "Demolizioni e smaltimento", listOf("CAP-01","CAP-02","CAP-03","CAP-40","CAP-42"))
    )

    // These are alternative descriptions/price-list rows for the same scope.
    private val equivalent = listOf(
        setOf("CAP-09","PIT-BIA-001","PIT-LAV-001"),
        setOf("CAP-07","RAS-RETE-001"),
        setOf("CAP-13","PAV-SPC-001"),
        setOf("CAP-14","PAV-PIA-001"),
        setOf("CAP-18","BAT-001"),
        setOf("CAP-20","IMP-NAN-001"),
        setOf("CAP-11","CAR-CON-001","CAR-MUR-001","CAP-34"),
        setOf("CAP-05","TRAC-500","TRAC-900","TRAC-1500")
    )
    private val bundledCodes = setOf("BAG-PIC-001","BAG-GRA-001","BAG-STD-001","CAP-32","CAP-35","CAP-36")
    fun catalog(prices: List<PriceEntry>, technical: List<StandardWorkEntry>): Map<String, PackageWork> {
        val works = linkedMapOf<String, PackageWork>()
        technical.filter { it.code !in bundledCodes }.forEach {
            works[it.code] = PackageWork(it.toEstimateItem(), null)
        }
        prices.filter { it.active && it.code.isNotBlank() && it.code !in bundledCodes &&
            !it.code.startsWith("ROOM") && !it.code.startsWith("BAGNO-") }.forEach { p ->
            val t = works[p.code]?.item
            val row = t?.copy(name = p.name, category = p.category, unit = p.unit, priceMode = p.priceMode)
                ?: EstimateItem(priceListCode = p.code, name = p.name, category = p.category, unit = p.unit, priceMode = p.priceMode)
            row.description = WorkDescriptions.forItem(p.code, p.name, row.description)
            works[p.code] = PackageWork(row, p.suggestedPrice?.takeIf { it.isFinite() && it >= 0.0 })
        }
        return works
    }

    private fun scope(code: String): String = if (code.startsWith("ROOM/")) code.substringAfterLast('/') else code
    fun conflicts(a: EstimateItem, b: EstimateItem): Boolean {
        val x = scope(a.priceListCode)
        val y = scope(b.priceListCode)
        return (x.isNotBlank() && x == y) || equivalent.any { x in it && y in it } ||
            (a.name.isNotBlank() && QuickEstimateInput.normalized(a.name.trim()) == QuickEstimateInput.normalized(b.name.trim()))
    }

    fun hasBundledWork(items: List<EstimateItem>): Boolean =
        items.any { it.included && !it.optional && (it.priceListCode in bundledCodes ||
            it.category == "Prezzo ambiente" || RoomLump.isLump(it) || it.priceListCode.startsWith("BAGNO-")) }

    /** Reject all if any selected row is invalid or conflicts, never partially append. */
    fun build(selections: List<PackageSelection>, existing: List<EstimateItem>): List<EstimateItem> {
        require(selections.isNotEmpty()) { "Seleziona almeno una lavorazione" }
        val added = mutableListOf<EstimateItem>()
        for (selection in selections) {
            val template = selection.work.item
            require(template.priceListCode.isNotBlank() && template.priceListCode !in bundledCodes)
            val body = SmartPricing.body(template)
            val quantity = if (body) 1.0 else QuickEstimateInput.number(selection.quantity)
            val price = QuickEstimateInput.number(selection.price)
            require(quantity != null && quantity > 0.0 && price != null) {
                "Inserisci quantità positiva e prezzo valido: ${template.name}"
            }
            require((existing + added).none { conflicts(it, template) }) {
                "Possibile doppione: ${template.name}. Verifica le voci già presenti."
            }
            added += template.copy(id = 0, estimateId = 0, ge360Id = UUID.randomUUID().toString(),
                quantity = quantity, unitPrice = price, total = 0.0, included = true, optional = false,
                room = template.room.trim(), internalNote = "")
        }
        return added
    }
}
