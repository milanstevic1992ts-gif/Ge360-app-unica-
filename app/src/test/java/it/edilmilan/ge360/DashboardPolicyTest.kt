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
        val defaults = DashboardPolicy.defaults
        val extra = DashboardPolicy.Shortcut.NOTE
        assertFalse(extra in defaults)
        assertEquals(defaults, DashboardPolicy.toggle(defaults, extra, true))
        val removed = DashboardPolicy.toggle(defaults, defaults.first(), false)
        assertEquals(defaults.drop(1) + extra, DashboardPolicy.toggle(removed, extra, true))
    }
    @Test fun secondaryPanelsDoNotAffectRequiredPriorities() {
        val layout = DashboardPolicy.Layout()
        assertTrue(layout.showTeam)
        assertFalse(layout.showJarvis)
        assertFalse(layout.showOrganization)
        assertEquals(4, layout.shortcuts.size)
        // Everyday gestures on site come first, without opening "Altro".
        assertEquals(listOf(DashboardPolicy.Shortcut.HOURS, DashboardPolicy.Shortcut.PHOTO,
            DashboardPolicy.Shortcut.EXPENSE, DashboardPolicy.Shortcut.SCAN), layout.shortcuts)
    }
}
