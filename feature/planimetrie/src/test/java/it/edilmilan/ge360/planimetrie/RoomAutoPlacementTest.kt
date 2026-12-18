package it.edilmilan.ge360.planimetrie

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RoomAutoPlacementTest {
    private fun room(l: Double, w: Double, x: Double, y: Double) =
        FloorPlanRoom(length = l, width = w, drawX = x, drawY = y, drawWidth = l, drawHeight = w)

    /** Aggiunge gli ambienti uno alla volta, come fa l'app. */
    private fun build(sizes: List<Pair<Double, Double>>): List<FloorPlanRoom> {
        val rooms = mutableListOf<FloorPlanRoom>()
        sizes.forEach { (l, w) ->
            val (x, y) = RoomAutoPlacement.place(rooms, l, w)
            rooms += room(l, w, x, y)
        }
        return rooms
    }

    @Test fun firstRoomStartsAtOrigin() {
        assertEquals(0.0 to 0.0, RoomAutoPlacement.place(emptyList(), 4.0, 3.0))
    }

    @Test fun roomsSitSideBySideByRealLength() {
        val rooms = build(listOf(3.2 to 2.6, 2.1 to 1.8))
        assertEquals(3.2, rooms[1].drawX, 1e-9)
        assertEquals(0.0, rooms[1].drawY, 1e-9)
    }

    @Test fun differentSizesNeverOverlap() {
        val rooms = build(listOf(6.2 to 4.1, 3.2 to 2.6, 2.1 to 1.8, 4.0 to 3.5, 5.0 to 1.2, 12.0 to 5.0, 0.9 to 0.9))
        rooms.forEachIndexed { i, r ->
            val others = rooms.filterIndexed { j, _ -> j != i }
            assertFalse("ambiente $i sovrapposto",
                RoomAutoPlacement.overlapsAny(others, r.drawX, r.drawY, r.footprintWidth(), r.footprintHeight()))
        }
    }

    @Test fun wrapsBelowTallestRoomWhenRowIsFull() {
        val rooms = build(listOf(6.2 to 4.1, 2.5 to 2.0))
        assertEquals(6.2, rooms[1].drawX, 1e-9)
        val (x, y) = RoomAutoPlacement.place(rooms, 4.0, 3.5)
        assertEquals(0.0, x, 1e-9)
        assertEquals(4.1, y, 1e-9)
    }

    @Test fun avoidsRoomMovedByHand() {
        val all = listOf(room(4.0, 3.0, 0.0, 0.0), room(3.0, 3.0, 4.5, 0.0), room(2.0, 2.0, 7.5, 0.0))
        val (x, y) = RoomAutoPlacement.place(all, 1.0, 1.0)
        assertFalse(RoomAutoPlacement.overlapsAny(all, x, y, 1.0, 1.0))
    }
}
