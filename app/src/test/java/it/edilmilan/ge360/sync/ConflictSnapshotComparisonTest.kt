package it.edilmilan.ge360.sync

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ConflictSnapshotComparisonTest {
    @Test fun equalObjectsWithDifferentKeyOrderMatch() {
        assertTrue(ConflictSnapshotComparison.compare(JSONObject("""{"a":1,"b":2}"""),
            JSONObject("""{"b":2,"a":1}""")).isEmpty())
    }
    @Test fun arrayMultisetCountsPreserveDuplicates() {
        val diff = ConflictSnapshotComparison.compare(JSONObject("""{"rows":[1,1,2]}"""),
            JSONObject("""{"rows":[1,2,3]}""")).single()
        assertEquals(1, diff.onlyLocal)
        assertEquals(1, diff.onlyRemote)
        assertFalse(diff.orderOnly)
    }
    @Test fun orderOnlyIsNotARecordDeletion() {
        val diff = ConflictSnapshotComparison.compare(JSONObject("""{"rows":[1,2]}"""),
            JSONObject("""{"rows":[2,1]}""")).single()
        assertTrue(diff.orderOnly)
        assertEquals(0, diff.onlyLocal)
    }
    @Test fun missingFieldDiffersFromNull() {
        assertEquals(1, ConflictSnapshotComparison.compare(JSONObject("{}"),
            JSONObject("""{"a":null}""")).size)
    }
}
