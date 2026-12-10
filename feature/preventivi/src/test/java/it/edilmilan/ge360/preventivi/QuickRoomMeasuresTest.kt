package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class QuickRoomMeasuresTest {
    @Test fun rectangularRoomUsesGrossSurfaces() {
        val r = QuickRoomSurface.rectangle("Stanza", 4.0, 6.0, 2.7, "manuale")
        assertEquals(24.0, r.quantity(QuantityBasis.FLOOR)!!, 0.0)
        assertEquals(24.0, r.quantity(QuantityBasis.CEILING)!!, 0.0)
        assertEquals(54.0, r.quantity(QuantityBasis.WALLS)!!, 0.0)
        assertEquals(78.0, r.quantity(QuantityBasis.WALLS_CEILING)!!, 0.0)
        assertEquals(20.0, r.quantity(QuantityBasis.PERIMETER)!!, 0.0)
    }
    @Test fun missingHeightDoesNotInventWallArea() {
        val r = QuickRoomSurface.rectangle("Stanza", 4.0, 6.0, null, "")
        assertNull(r.quantity(QuantityBasis.WALLS))
        assertNull(r.quantity(QuantityBasis.WALLS_CEILING))
        assertNotNull(r.quantity(QuantityBasis.FLOOR))
        assertNull(QuickRoomSurface.rectangle("A", Double.NaN, 5.0, 3.0, "").floor)
    }
    @Test fun manualValuesOverrideOnlyValidSurfaces() {
        val room = EstimateRoom(name = "Bagno", length = 2.0, width = 3.0, height = 2.5)
        val r = QuickRoomSurface.fromStored(room, ManualRoomMeasures(true, floor = 5.4, walls = 21.0))
        assertEquals(5.4, r.floor!!, 0.0)
        assertEquals(6.0, r.ceiling!!, 0.0)
        assertEquals(21.0, r.walls!!, 0.0)
        assertEquals(10.0, r.perimeter!!, 0.0)
    }
    @Test fun compatibleUnitsAndSessionIsolation() {
        assertTrue(QuantityBasis.WALLS in QuickRoomMeasures.bases("m²", false))
        assertEquals(listOf(QuantityBasis.PERIMETER), QuickRoomMeasures.bases("ml", false))
        assertTrue(QuickRoomMeasures.bases("cad.", false).isEmpty())
        assertTrue(QuickRoomMeasures.bases("m²", true).isEmpty())
        val s = QuickRoomSession()
        assertTrue(s.add(QuickRoomSurface.rectangle("Camera", 3.0, 4.0, 3.0, "")))
        assertFalse(s.add(QuickRoomSurface.rectangle(" camera ", 3.0, 4.0, 3.0, "")))
        assertTrue(QuickRoomSession().rooms().isEmpty())
    }
    @Test fun packageQuantityKeepsSelectedRoom() {
        val work = PackageWork(EstimateItem(priceListCode = "PAV-SPC-001", room = "Camera", unit = "m²"), 21.0)
        assertEquals("Camera", SmartPackages.build(listOf(PackageSelection(work, "12", "21")), emptyList()).single().room)
    }
}
