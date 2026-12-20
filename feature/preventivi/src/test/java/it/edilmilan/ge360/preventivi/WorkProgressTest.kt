package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WorkProgressTest {
    private fun item(id: String, room: String, name: String, included: Boolean = true) =
        EstimateItem(ge360Id = id, room = room, name = name, included = included)

    @Test fun tapTogglesDoneAndBack() {
        assertEquals(WorkProgress.DONE, WorkProgress.nextOnTap(WorkProgress.TODO))
        assertEquals(WorkProgress.DONE, WorkProgress.nextOnTap(WorkProgress.IN_PROGRESS))
        assertEquals(WorkProgress.TODO, WorkProgress.nextOnTap(WorkProgress.DONE))
    }

    @Test fun roomsCountOnlyIncludedItems() {
        val items = listOf(item("a", "Bagno", "Demolizione"), item("b", "Bagno", "Posa"),
            item("c", "Cucina", "Pittura"), item("d", "Cucina", "Opzione", included = false))
        val rooms = WorkProgress.rooms(items, mapOf("a" to WorkProgress.DONE))
        assertEquals(listOf("Bagno", "Cucina"), rooms.map { it.name })
        assertEquals(1, rooms[0].done)
        assertEquals(1, rooms[1].total)
        assertEquals(33, WorkProgress.percent(rooms))
    }

    @Test fun variantRemovingDoneWorkIsDetected() {
        val original = listOf(item("a", "Bagno", "Demolizione"), item("b", "Bagno", "Posa"))
        val variant = listOf(item("x", "Bagno", "Posa"), item("y", "Bagno", "Controsoffitto"))
        val removed = WorkProgress.removedButDone(original, mapOf("a" to WorkProgress.DONE, "b" to WorkProgress.DONE), variant)
        assertEquals(listOf("a"), removed.map { it.ge360Id })
    }

    @Test fun storeKeepsHistoryAndUndo() {
        val store = WorkProgressStore(RuntimeEnvironment.getApplication())
        try {
            assertEquals(WorkProgress.TODO, store.set("est", "a", WorkProgress.DONE, now = 1))
            assertEquals(WorkProgress.DONE, store.set("est", "a", WorkProgress.TODO, now = 2))
            assertEquals(WorkProgress.TODO, store.statuses("est")["a"])
            assertEquals(2, store.history("est").size)
            store.set("est", "a", WorkProgress.TODO, now = 3)
            assertEquals(2, store.history("est").size)
            assertTrue(runCatching { store.set("est", "a", "rotto") }.isFailure)
        } finally {
            store.close()
        }
    }
}
