package it.edilmilan.ge360.preventivi

/** The UI compares editable business data, not derived row amounts. */
internal object EstimateUxAudit {
    fun sameItems(a: List<EstimateItem>, b: List<EstimateItem>): Boolean =
        a.map { it.copy(total = 0.0) } == b.map { it.copy(total = 0.0) }

    fun sameAdjustments(a: EstimateRecord, b: EstimateRecord): Boolean =
        a.discountType == b.discountType && a.discountValue == b.discountValue &&
            a.surchargeType == b.surchargeType && a.surchargeValue == b.surchargeValue &&
            a.rounding == b.rounding

    fun hasCartEdits(a: EstimateRecord, b: EstimateRecord): Boolean =
        !sameItems(a.items, b.items) || !sameAdjustments(a, b)

    fun validTotals(r: EstimateRecord): Boolean =
        r.subtotal.isFinite() && r.finalTotal.isFinite() && r.items.all { it.total.isFinite() }

    /** New editor amounts must be explicit, finite and nonnegative. Legacy
     * historical figures are not rewritten by this validation. */
    fun validInput(quantity: Double, price: Double, body: Boolean): Boolean =
        quantity.isFinite() && price.isFinite() && price >= 0.0 && (body || quantity > 0.0)
}
