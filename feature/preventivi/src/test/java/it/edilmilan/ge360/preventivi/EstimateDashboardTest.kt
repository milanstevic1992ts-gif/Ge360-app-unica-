package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateDashboardTest {
    private val day = 86_400_000L
    private val now = 1_800_000_000_000L

    private fun row(id: String, status: String, total: Double = 1000.0, daysAgo: Int = 0, pending: Int = 0) =
        EstimateDashboardRow(id, "PREV-$id", "Cliente $id", "Lavoro $id", "", status, total, now - daysAgo * day, pending)

    @Test fun countsTilesFromStatuses() {
        val summary = EstimateDashboard.summarize(listOf(
            row("a", EstimateStatuses.DRAFT, pending = 2),
            row("b", EstimateStatuses.REVIEW),
            row("c", EstimateStatuses.READY),
            row("d", EstimateStatuses.SENT, total = 8650.0, daysAgo = 10),
            row("e", EstimateStatuses.SENT, total = 3410.0, daysAgo = 2),
            row("f", EstimateStatuses.ACCEPTED, total = 4900.0),
            row("g", EstimateStatuses.IN_PROGRESS, total = 100.0),
            row("h", EstimateStatuses.REJECTED),
            row("i", EstimateStatuses.COMPLETED)
        ), now)
        assertEquals(3, summary.toFinish)
        assertEquals(1, summary.toFinishWithPrices)
        assertEquals(2, summary.waiting)
        assertEquals(12060.0, summary.waitingValue, 0.001)
        assertEquals(2, summary.accepted)
        assertEquals(5000.0, summary.acceptedValue, 0.001)
        assertEquals(1, summary.toCall)
    }

    @Test fun followUpsPutCallsAndMissingPricesFirst() {
        val summary = EstimateDashboard.summarize(listOf(
            row("draft", EstimateStatuses.DRAFT, daysAgo = 0),
            row("recent", EstimateStatuses.SENT, daysAgo = 1),
            row("prices", EstimateStatuses.DRAFT, daysAgo = 3, pending = 1),
            row("old", EstimateStatuses.SENT, daysAgo = 20),
            row("older", EstimateStatuses.SENT, daysAgo = 30),
            row("won", EstimateStatuses.ACCEPTED)
        ), now)
        assertEquals(listOf("older", "old", "prices", "draft", "recent"), summary.followUps.map { it.row.ge360Id })
        assertEquals(EstimateDashboard.Badge.CALL, summary.followUps.first().badge)
        assertEquals(EstimateDashboard.Badge.PRICES, summary.followUps[2].badge)
        assertEquals(30, EstimateDashboard.daysSince(summary.followUps.first().row.updatedAt, now))
    }

    @Test fun limitsTheListAndToleratesBrokenTotals() {
        val rows = (1..9).map { row("$it", EstimateStatuses.DRAFT, total = if (it == 1) Double.NaN else 10.0) } +
            row("x", EstimateStatuses.SENT, total = Double.POSITIVE_INFINITY)
        val summary = EstimateDashboard.summarize(rows, now, limit = 5)
        assertEquals(5, summary.followUps.size)
        assertEquals(0.0, summary.waitingValue, 0.0)
        assertEquals("Cliente non indicato", row("y", EstimateStatuses.DRAFT).copy(clientName = " ").displayClient())
        assertEquals("PREV-y", row("y", EstimateStatuses.DRAFT).copy(title = "", workType = "").displayWork())
    }
}
