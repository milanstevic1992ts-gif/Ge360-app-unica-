package it.edilmilan.ge360
import org.junit.Assert.*
import org.junit.Test

class UniversalSearchPolicyTest {
    @Test fun moduleSearchSupportsAliasesAccentsAndMultipleWords() {
        assertTrue(UniversalSearchPolicy.matches("ore squadra", "Squadra", "ore manodopera"))
        assertTrue(UniversalSearchPolicy.matches("attivita", "Attività"))
        assertFalse(UniversalSearchPolicy.matches("ore fatture", "Squadra", "ore"))
    }
    @Test fun blankAndShortQueriesDoNotOpenArchives() {
        assertFalse(UniversalSearchPolicy.shouldSearchRecords(""))
        assertFalse(UniversalSearchPolicy.shouldSearchRecords(" a "))
        assertFalse(UniversalSearchPolicy.shouldSearchRecords("%%"))
        assertTrue(UniversalSearchPolicy.shouldSearchRecords("via"))
    }
    @Test fun routesAreUniqueAndOnlySupportedJobsiteActionsCarryContext() {
        assertEquals(SmartNavigation.destinations.size, SmartNavigation.destinations.map { it.route }.distinct().size)
        assertEquals(SmartNavigation.jobsiteActions.size, SmartNavigation.jobsiteActions.map { it.route }.distinct().size)
        assertTrue(SmartNavigation.acceptsJobsite(SmartNavigation.Route.NEW_EXPENSE))
        assertTrue(SmartNavigation.acceptsJobsite(SmartNavigation.Route.JOBSITE_HUB))
        assertFalse(SmartNavigation.acceptsJobsite(SmartNavigation.Route.NEW_JOBSITE))
        assertFalse(SmartNavigation.acceptsJobsite(SmartNavigation.Route.NEW_FLOOR_PLAN))
    }
}
