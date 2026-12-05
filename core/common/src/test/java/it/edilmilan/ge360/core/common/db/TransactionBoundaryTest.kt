package it.edilmilan.ge360.core.common.db

import org.junit.Assert.*
import org.junit.Test

class TransactionBoundaryTest {
    @Test fun commitsAfterBlockAndAlwaysEnds() {
        val events = mutableListOf<String>()
        val value = TransactionBoundary.run({ events += "begin" }, { events += "success" }, { events += "end" }) {
            events += "write"
            7
        }
        assertEquals(7, value)
        assertEquals(listOf("begin", "write", "success", "end"), events)
    }
    @Test fun failureNeverMarksSuccess() {
        val events = mutableListOf<String>()
        assertTrue(runCatching {
            TransactionBoundary.run({ events += "begin" }, { events += "success" }, { events += "end" }) {
                events += "write"
                error("failure")
            }
        }.isFailure)
        assertEquals(listOf("begin", "write", "end"), events)
    }
    @Test fun failedBeginDoesNotEndUnownedTransaction() {
        val events = mutableListOf<String>()
        assertTrue(runCatching {
            TransactionBoundary.run({ error("busy") }, { events += "success" }, { events += "end" }) {
                events += "write"
            }
        }.isFailure)
        assertTrue(events.isEmpty())
    }
    @Test fun failedSuccessMarkerStillEnds() {
        var ended = false
        assertTrue(runCatching {
            TransactionBoundary.run({}, { error("commit marker") }, { ended = true }) { 1 }
        }.isFailure)
        assertTrue(ended)
    }
    @Test fun failedEndIsNotReportedAsSuccess() {
        assertTrue(runCatching {
            TransactionBoundary.run({}, {}, { error("commit failed") }) { 1 }
        }.isFailure)
    }
}
