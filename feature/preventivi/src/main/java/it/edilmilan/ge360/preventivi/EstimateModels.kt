package it.edilmilan.ge360.preventivi

import java.util.Locale

object EstimateStatuses {
    const val DRAFT = "Bozza"
    const val REVIEW = "Da controllare"
    const val READY = "Pronto"
    const val SENT = "Inviato"
    const val ACCEPTED = "Accettato"
    const val REJECTED = "Rifiutato"
    const val EXPIRED = "Scaduto"
    const val IN_PROGRESS = "Lavoro iniziato"
    const val COMPLETED = "Completato"
    val ALL = listOf(DRAFT, REVIEW, READY, SENT, ACCEPTED, REJECTED, EXPIRED, IN_PROGRESS, COMPLETED)

    fun fromLegacy(value: String): String = when (value.lowercase(Locale.ROOT)) {
        "draft" -> DRAFT; "review" -> REVIEW; "ready" -> READY; "sent" -> SENT
        "accepted" -> ACCEPTED; "rejected" -> REJECTED; "expired" -> EXPIRED
        "in_progress" -> IN_PROGRESS; "completed" -> COMPLETED
        else -> value.ifBlank { DRAFT }
    }
}

data class PriceEntry(
    var id: Long = 0,
    var code: String = "",
    var name: String = "",
    var category: String = "Personalizzate",
    var unit: String = "corpo",
    var suggestedPrice: Double? = null,
    var priceMode: String = "unit",
    var active: Boolean = true,
    var updatedAt: Long = System.currentTimeMillis()
)

data class EstimateItem(
    var id: Long = 0,
    var ge360Id: String = "",
    var estimateId: Long = 0,
    var priceListCode: String = "",
    var section: String = "Resto della casa",
    var room: String = "",
    var category: String = "Personalizzate",
    var name: String = "Lavorazione",
    var description: String = "",
    var quantity: Double = 1.0,
    var unit: String = "corpo",
    var unitPrice: Double = 0.0,
    var priceMode: String = "unit",
    var included: Boolean = true,
    var optional: Boolean = false,
    var internalNote: String = "",
    var total: Double = 0.0
)

data class EstimateRecord(
    var id: Long = 0,
    var ge360Id: String = "",
    var legacyId: String = "",
    var number: String = "",
    var clientId: Long = 0,
    var clientGe360Id: String = "",
    var clientName: String = "",
    var jobsiteId: String = "",
    var jobsiteCode: String = "",
    var jobsiteTitle: String = "",
    var title: String = "",
    var workType: String = "",
    var status: String = EstimateStatuses.DRAFT,
    var documentType: String = "Provvisorio",
    var validityDays: Int = 30,
    var generalDescription: String = "",
    var materialsIncluded: String = "",
    var materialsClient: String = "",
    var exclusions: String = "",
    var finalNotes: String = "",
    var discountType: String = "none",
    var discountValue: Double = 0.0,
    var surchargeType: String = "none",
    var surchargeValue: Double = 0.0,
    var rounding: Double = 0.0,
    var subtotal: Double = 0.0,
    var finalTotal: Double = 0.0,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    var items: MutableList<EstimateItem> = mutableListOf(),
    var calculationVersion: Int = 2,
    // Dati facoltativi: restano vuoti nei preventivi creati prima della v9.
    var clientFirstName: String = "",
    var clientLastName: String = "",
    var workAddress: String = "",
    var workFloor: String = "",
    var surveyId: String = "",
    var surveyTitle: String = ""
)

data class EstimateTotals(val subtotal: Double, val discount: Double, val surcharge: Double, val rounding: Double, val finalTotal: Double)
