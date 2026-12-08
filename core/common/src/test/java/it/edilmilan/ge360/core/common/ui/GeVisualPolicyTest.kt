package it.edilmilan.ge360.core.common.ui

import org.junit.Assert.*
import org.junit.Test

class GeVisualPolicyTest {
    @Test fun smallScreenAndLargeTextUseSingleColumn() {
        assertEquals(1, GeVisualPolicy.tileColumns(320, 1f))
        assertEquals(2, GeVisualPolicy.tileColumns(360, 1f))
        assertEquals(1, GeVisualPolicy.tileColumns(600, 1.5f))
        assertTrue(GeVisualPolicy.stackedHeader(360, 2f))
    }
    @Test fun navigationGrowsForLargeText() {
        assertEquals(72, GeVisualPolicy.navigationHeight(1f))
        assertEquals(92, GeVisualPolicy.navigationHeight(1.5f))
        assertEquals(108, GeVisualPolicy.navigationHeight(2f))
    }
    @Test fun motionOnlyForUserNavigationWithSystemEnabled() {
        assertTrue(GeVisualPolicy.animateNavigation(true,true))
        assertFalse(GeVisualPolicy.animateNavigation(true,false))
        assertFalse(GeVisualPolicy.animateNavigation(false,true))
    }
}
