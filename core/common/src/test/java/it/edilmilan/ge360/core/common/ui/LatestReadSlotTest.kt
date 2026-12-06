package it.edilmilan.ge360.core.common.ui

import org.junit.Assert.*
import org.junit.Test

class LatestReadSlotTest {
    @Test fun onlyLatestPendingRuns() {
        val slot=LatestReadSlot<String>()
        val first=slot.offer(slot.invalidate(),"first")!!
        assertNull(slot.offer(slot.invalidate(),"second"))
        val latest=slot.invalidate()
        assertNull(slot.offer(latest,"third"))
        assertFalse(slot.isCurrent(first.generation))
        val next=slot.finish(first)!!
        assertEquals("third",next.value)
        assertTrue(slot.isCurrent(next.generation))
        assertNull(slot.finish(next))
    }
    @Test fun cancellationDiscardsPendingAndDelivery() {
        val slot=LatestReadSlot<Int>()
        val first=slot.offer(slot.invalidate(),1)!!
        slot.offer(slot.invalidate(),2)
        slot.invalidate()
        assertFalse(slot.isCurrent(first.generation))
        assertNull(slot.finish(first))
    }
    @Test fun delayedStaleRequestIsNotStarted() {
        val slot=LatestReadSlot<Int>()
        val old=slot.invalidate()
        val latest=slot.invalidate()
        assertNull(slot.offer(old,1))
        assertEquals(2,slot.offer(latest,2)!!.value)
    }
    @Test fun obsoleteCompletionDuringDebounceDoesNotDeliver() {
        val slot=LatestReadSlot<String>()
        val old=slot.offer(slot.invalidate(),"old")!!
        val generation=slot.invalidate()
        assertFalse(slot.isCurrent(old.generation))
        assertNull(slot.finish(old))
        assertEquals("new",slot.offer(generation,"new")!!.value)
    }
}
