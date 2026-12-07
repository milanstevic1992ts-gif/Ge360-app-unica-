package it.edilmilan.ge360.centrocantiere

import org.junit.Assert.*
import org.junit.Test

class SmartJobsiteOverviewTest {
    private fun signal(name: String, level: JobsiteControlV12.Level) =
        JobsiteControlV12.Signal(name, "", "", level)

    @Test fun criticalFirstAndAllSignalsPreserved() {
        val ok = signal("OK", JobsiteControlV12.Level.OK)
        val warning = signal("Warning", JobsiteControlV12.Level.ATTENZIONE)
        val critical = signal("Critical", JobsiteControlV12.Level.CRITICO)
        val input = listOf(ok, warning, critical)
        assertEquals(listOf(critical, warning), SmartJobsiteOverview.visibleSignals(input, false))
        assertEquals(listOf(critical, warning, ok), SmartJobsiteOverview.visibleSignals(input, true))
        assertEquals(input.toSet(), SmartJobsiteOverview.visibleSignals(input, true).toSet())
    }

    @Test fun compactIsBoundedAndNeverInventsIssues() {
        val warnings = (1..5).map { signal(it.toString(), JobsiteControlV12.Level.ATTENZIONE) }
        assertEquals(3, SmartJobsiteOverview.visibleSignals(warnings, false).size)
        assertEquals(5, SmartJobsiteOverview.visibleSignals(warnings, true).size)
        assertTrue(SmartJobsiteOverview.visibleSignals(listOf(signal("OK", JobsiteControlV12.Level.OK)), false).isEmpty())
    }
}
