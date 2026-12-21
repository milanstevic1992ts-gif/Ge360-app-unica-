package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.preventivi.SurfaceWorkRules.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceWorkRulesTest {
    @Test fun wallsNeverGetScreedAndCeilingNeverGetsTiles() {
        assertFalse(SurfaceWorkRules.fits("CAP-06", "Massetti e sottofondi", setOf(Kind.WALLS)))
        assertFalse(SurfaceWorkRules.fits("PAV-AUT-001", "Autolivellante", setOf(Kind.WALLS, Kind.CEILING)))
        assertFalse(SurfaceWorkRules.fits("CAP-14", "Posa di piastrelle", setOf(Kind.CEILING)))
        assertTrue(SurfaceWorkRules.fits("CAP-14", "Posa di piastrelle", setOf(Kind.WALLS)))
        assertTrue(SurfaceWorkRules.fits("CAP-34", "Controsoffitto bagno", setOf(Kind.CEILING)))
        assertFalse(SurfaceWorkRules.fits("CAP-18", "Posa battiscopa", setOf(Kind.FLOOR)))
    }

    @Test fun servicesFitAnywhereAndAreLumpSum() {
        listOf("CAP-01", "CAP-03", "CAP-42").forEach {
            assertTrue(SurfaceWorkRules.isService(it))
            assertTrue(SurfaceWorkRules.fits(it, "", setOf(Kind.CEILING)))
        }
        assertEquals(Kind.SERVICE, SurfaceWorkRules.groupFor("CAP-42", "", setOf(Kind.FLOOR, Kind.WALLS)))
    }

    @Test fun mixedSelectionSplitsRefsAndGroups() {
        val refs = listOf(SurveyEstimateContract.SURFACE_FLOOR, SurveyEstimateContract.SURFACE_SINGLE_WALL,
            SurveyEstimateContract.SURFACE_CEILING)
        assertEquals(listOf(SurveyEstimateContract.SURFACE_FLOOR, SurveyEstimateContract.SURFACE_SINGLE_WALL),
            SurfaceWorkRules.refsFor("CAP-14", "Posa di piastrelle", refs) { it })
        assertEquals(listOf(SurveyEstimateContract.SURFACE_SINGLE_WALL, SurveyEstimateContract.SURFACE_CEILING),
            SurfaceWorkRules.refsFor("CAP-09", "Pitturazione", refs) { it })
        val sel = setOf(Kind.WALLS, Kind.CEILING)
        assertEquals(Kind.WALLS, SurfaceWorkRules.groupFor("CAP-14", "Posa di piastrelle", sel))
        assertEquals(Kind.CEILING, SurfaceWorkRules.groupFor("CAP-34", "Controsoffitto bagno", sel))
    }

    @Test fun unknownWorksByTitleOrAnywhere() {
        assertEquals(setOf(Kind.FLOOR), SurfaceWorkRules.allowed("X-1", "Massetto alleggerito"))
        assertEquals(null, SurfaceWorkRules.allowed("X-2", "Lavoro strano"))
        assertTrue(SurfaceWorkRules.fits("X-2", "Lavoro strano", setOf(Kind.CEILING)))
        assertTrue(StandardWorkCatalog.entries.all { SurfaceWorkRules.allowed(it.code, it.title) != null })
    }
}
