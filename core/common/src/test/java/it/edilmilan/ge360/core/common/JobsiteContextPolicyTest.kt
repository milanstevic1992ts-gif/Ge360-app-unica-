package it.edilmilan.ge360.core.common
import org.junit.Assert.*
import org.junit.Test

class JobsiteContextPolicyTest {
    @Test fun explicitUuidNeverFallsBackToConflictingLocalId() {
        assertEquals("correct", JobsiteContextPolicy.resolve("uuid", 42, { "correct" }, { "wrong" }))
        assertNull(JobsiteContextPolicy.resolve("missing", 42, { null }, { "wrong" }))
        assertEquals("legacy", JobsiteContextPolicy.resolve("", 42, { null }, { "legacy" }))
        assertNull(JobsiteContextPolicy.resolve("", 0, { "wrong" }, { "wrong" }))
    }
    @Test fun dailyPriorityDoesNotDropUnknownStatus() {
        val states = listOf("Archiviato", "Sospeso", "In corso", "Importato", "Programmato")
        assertEquals(listOf("In corso", "Programmato", "Sospeso", "Importato", "Archiviato"),
            states.sortedBy(JobsiteContextPolicy::priority))
        assertTrue(JobsiteContextPolicy.hasRequest("uuid", 0))
        assertTrue(JobsiteContextPolicy.hasRequest("", 1))
        assertFalse(JobsiteContextPolicy.hasRequest("", 0))
    }
}
