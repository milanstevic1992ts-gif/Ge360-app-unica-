package it.edilmilan.ge360.sync

import org.junit.Assert.*
import org.junit.Test

class PullSafetyTest {
    @Test fun cleanBaselineAndAdvancedRemoteAllowed() {
        assertTrue(PullSafety.eligible(2, 3, "local", "local", "old", "new", false))
    }
    @Test fun dirtyLocalBlocked() {
        assertFalse(PullSafety.eligible(2, 3, "local", "edit", "old", "new", false))
    }
    @Test fun missingBaselineBlocked() {
        assertFalse(PullSafety.eligible(0, 3, null, "local", null, "new", false))
    }
    @Test fun pendingIntentBlocked() {
        assertFalse(PullSafety.eligible(2, 3, "local", "local", "old", "new", true))
    }
    @Test fun equalOrRegressiveRevisionBlocked() {
        assertFalse(PullSafety.eligible(3, 3, "local", "local", "old", "new", false))
        assertFalse(PullSafety.eligible(3, 2, "local", "local", "old", "new", false))
    }
    @Test fun recoveryNeverOverwritesThirdState() {
        assertEquals(PullSafety.Recovery.NOT_APPLIED, PullSafety.recover("before", "before", "after"))
        assertEquals(PullSafety.Recovery.APPLIED, PullSafety.recover("after", "before", "after"))
        assertEquals(PullSafety.Recovery.BLOCKED, PullSafety.recover("edit", "before", "after"))
    }
}
