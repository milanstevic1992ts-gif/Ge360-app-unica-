package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WorkConsumptionStoreTest {
    private fun event(id: String, at: Long) = WorkConsumptionEvent(
        id = id,
        jobsiteId = "cantiere-1",
        workCode = "POSA-PIASTRELLE",
        workName = "Posa piastrelle",
        quantity = 10.0,
        unit = "m²",
        products = listOf(ProductUse("Collante", 60.0, "kg")),
        recordedAt = at
    )

    @Test
    fun pendingEventsLeaveTheQueueOnceSynced() {
        val store = WorkConsumptionStore(RuntimeEnvironment.getApplication())
        try {
            assertTrue(store.save(event("e1", 1L)))
            assertTrue(store.save(event("e2", 2L)))
            assertEquals(listOf("e1", "e2"), store.pending().map { it.id })

            assertEquals(1, store.markSynced(listOf("e1")))
            assertEquals(listOf("e2"), store.pending().map { it.id })
            assertEquals(1, store.pendingCount())
        } finally {
            store.close()
        }
    }

    @Test
    fun duplicateIdIsNotStoredTwice() {
        val store = WorkConsumptionStore(RuntimeEnvironment.getApplication())
        try {
            assertTrue(store.save(event("dup", 1L)))
            assertFalse(store.save(event("dup", 1L)))
            assertEquals(1, store.pendingCount())
        } finally {
            store.close()
        }
    }

    private fun assertTrue(value: Boolean) = org.junit.Assert.assertTrue(value)
}
