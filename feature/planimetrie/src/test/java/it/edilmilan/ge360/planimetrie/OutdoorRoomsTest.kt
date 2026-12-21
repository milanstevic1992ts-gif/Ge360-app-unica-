package it.edilmilan.ge360.planimetrie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutdoorRoomsTest {
    @Test fun terracesAndBalconiesAreOutdoor() {
        assertTrue(OutdoorRooms.isOutdoor("Balcone/Terrazzo"))
        assertTrue(OutdoorRooms.isOutdoor("Altro", "Terrazza grande"))
        assertFalse(OutdoorRooms.isOutdoor("Bagno", "Bagno"))
    }

    @Test fun noCeilingAndNoFourWallsOutside() {
        assertNotNull(OutdoorRooms.refusal("SOFFITTO"))
        assertNotNull(OutdoorRooms.refusal("PARETI"))
        assertEquals(null, OutdoorRooms.refusal("PARETE_SINGOLA_LORDA"))
        assertEquals(null, OutdoorRooms.refusal("PAVIMENTO"))
        assertEquals(null, OutdoorRooms.refusal("BATTISCOPA"))
    }

    @Test fun openSidesAreMarkedAndKeepTheRestOfTheNote() {
        val note = "Ringhiera nuova\n[GE360_OPENINGS][]"
        val open = OutdoorRooms.withOpen(note, true)
        assertTrue(OutdoorRooms.isOpen(open))
        assertTrue(open.endsWith(note))
        assertEquals(note, OutdoorRooms.withOpen(open, false))
        assertEquals(open, OutdoorRooms.withOpen(open, true))
    }

    @Test fun skirtingOnlyAlongWallsAndOpenEdges() {
        assertEquals(6.5, OutdoorRooms.skirtingLength(listOf(4.0 to false, 2.5 to false, 4.0 to true, 2.5 to true)), 0.0)
        assertEquals(setOf(1, 3), OutdoorRooms.openEdges(listOf("", "[LATO_APERTO]", "x", "[LATO_APERTO]\nx")))
    }
}
