package it.edilmilan.ge360
import org.junit.Assert.*
import org.junit.Test

class DashboardPolicyTest {
    @Test fun defaultsAndInvalidPreferencesAreSafe() {
        assertEquals(DashboardPolicy.defaults, DashboardPolicy.parse(null))
        assertEquals(DashboardPolicy.defaults, DashboardPolicy.parse("unknown"))
        assertEquals(listOf(DashboardPolicy.Shortcut.NOTE, DashboardPolicy.Shortcut.PHOTO),
            DashboardPolicy.parse("NOTE,PHOTO,NOTE,unknown"))
        assertEquals(4, DashboardPolicy.parse("NOTE,PHOTO,SCAN,AGENDA,PERSONNEL").size)
    }
    @Test fun selectionKeepsOrderAndRejectsOverflow() {
        val defaults = DashboardPolicy.Shortcut.values().filterNot { it == DashboardPolicy.Shortcut.PHOTO }.take(DashboardPolicy.MAX_SHORTCUTS)
        assertEquals(defaults, DashboardPolicy.toggle(defaults, DashboardPolicy.Shortcut.PHOTO, true))
        val removed = DashboardPolicy.toggle(defaults, defaults.first(), false)
        assertEquals(defaults.drop(1) + DashboardPolicy.Shortcut.PHOTO,
            DashboardPolicy.toggle(removed, DashboardPolicy.Shortcut.PHOTO, true))
    }
    @Test fun secondaryPanelsDoNotAffectRequiredPriorities() {
        val layout = DashboardPolicy.Layout()
        assertTrue(layout.showTeam)
        assertFalse(layout.showJarvis)
        assertFalse(layout.showOrganization)
        assertEquals(listOf(DashboardPolicy.Shortcut.SURVEYS, DashboardPolicy.Shortcut.EXPENSES), layout.shortcuts)
    }
}
