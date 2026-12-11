package it.edilmilan.ge360.preventivi

/** Transient editor state only. Persist through the existing EstimateItem contract.
 * Never reinterpret a rate as a lump sum or a lump sum as a rate.
 */
internal class SmartEstimateMode(item: EstimateItem, initialPrice: String) {
    var body: Boolean = SmartPricing.body(item)
        private set
    private var bodyPrice = if (body) initialPrice else ""
    private var measurePrice = if (body) "" else initialPrice

    fun switchTo(nextBody: Boolean, currentPrice: String): String {
        if (body == nextBody) return currentPrice
        if (body) bodyPrice = currentPrice else measurePrice = currentPrice
        body = nextBody
        return if (body) bodyPrice else measurePrice
    }
}
