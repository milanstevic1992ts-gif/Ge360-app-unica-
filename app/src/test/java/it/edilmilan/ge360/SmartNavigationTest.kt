package it.edilmilan.ge360

import org.junit.Assert.*
import org.junit.Test

class SmartNavigationTest {
    @Test fun estimateAndAccountsTabsStayInShell() {
        assertEquals(SmartNavigation.Route.JOBSITES, SmartNavigation.tabRoute(R.id.nav_cantieri))
        assertNull(SmartNavigation.tabRoute(R.id.nav_preventivi))
        assertNull(SmartNavigation.tabRoute(R.id.nav_conti))
        assertEquals(SmartNavigation.Route.FLOOR_PLANS, SmartNavigation.tabRoute(R.id.nav_rilievi))
        assertNull(SmartNavigation.tabRoute(R.id.nav_home))
        assertNull(SmartNavigation.tabRoute(R.id.nav_altro))
        assertNull(SmartNavigation.tabRoute(-1))
    }

    @Test fun quickActionsAreUniqueAndDoNotRouteToArchives() {
        val routes = SmartNavigation.quickActions.map { it.route }
        assertEquals(9, routes.size)
        assertEquals(routes.size, routes.toSet().size)
        assertEquals(SmartNavigation.Route.NEW_ESTIMATE, routes.first())
        assertFalse(routes.contains(SmartNavigation.Route.ESTIMATES))
        assertFalse(routes.contains(SmartNavigation.Route.JOBSITES))
        assertFalse(routes.contains(SmartNavigation.Route.FLOOR_PLANS))
        assertTrue(routes.contains(SmartNavigation.Route.NEW_INCOME))
        assertTrue(routes.contains(SmartNavigation.Route.NEW_EXPENSE))
    }
}
