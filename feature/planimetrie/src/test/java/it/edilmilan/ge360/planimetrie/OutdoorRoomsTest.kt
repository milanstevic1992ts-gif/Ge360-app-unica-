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
}
