package it.edilmilan.ge360.preventivi

/** Deliberately separate from EstimateRecord: this projection cannot be persisted. */
internal data class EstimateArchiveRow(
    val localId: Long, val uuid: String, val number: String, val clientName: String,
    val jobsiteCode: String, val jobsiteTitle: String, val title: String, val workType: String,
    val status: String, val total: Double
)

internal object SmartEstimateArchive {
    fun filter(rows: List<EstimateArchiveRow>, query: String, status: String): List<EstimateArchiveRow> {
        val words = QuickEstimateInput.words(query)
        return rows.filter { row ->
            val text = QuickEstimateInput.normalized(listOf(row.number, row.clientName, row.jobsiteCode,
                row.jobsiteTitle, row.title, row.workType).joinToString(" "))
            (status == "Tutti" || row.status == status) && words.all { it in text }
        }
    }
}
