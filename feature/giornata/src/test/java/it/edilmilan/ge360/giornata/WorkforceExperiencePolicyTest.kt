package it.edilmilan.ge360.giornata
import org.junit.Assert.*
import org.junit.Test

class WorkforceExperiencePolicyTest {
    @Test fun siteAndPersonFiltersUseExactIds() {
        assertTrue(WorkforceExperiencePolicy.matches("p", "p", "s", null, listOf("s", "other")))
        assertTrue(WorkforceExperiencePolicy.matches("", "p", "s", "s", emptyList()))
        assertFalse(WorkforceExperiencePolicy.matches("p", "other", "s", "s", emptyList()))
        assertFalse(WorkforceExperiencePolicy.matches("", "p", "s", null, listOf("other")))
        assertFalse(WorkforceExperiencePolicy.matches("", "p", "s", null, emptyList()))
        assertTrue(WorkforceExperiencePolicy.matches("", null, "", null, emptyList()))
    }
    @Test fun distinguishesOnlyDocumentedCompensationTypes() {
        assertEquals("Settimanale", WorkforceExperiencePolicy.compensationLabel(CompensationMode.WEEKLY, ""))
        assertEquals("Cottimo al m²", WorkforceExperiencePolicy.compensationLabel(CompensationMode.PIECEWORK, "GE360_WORKFORCE_QTY_V1|20|1500|Posa"))
        assertEquals("A corpo", WorkforceExperiencePolicy.compensationLabel(CompensationMode.PIECEWORK, "A corpo · Bagno"))
        assertEquals("A cottimo / prestazione", WorkforceExperiencePolicy.compensationLabel(CompensationMode.PIECEWORK, "Vecchio accordo"))
    }
}
