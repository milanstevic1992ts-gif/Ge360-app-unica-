package it.edilmilan.ge360.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentInsightsTest {
    private fun insight(id: String, priority: Int, created: Long, expires: Long = 0L) =
        AgentInsight(id, "materiali", "Titolo $id", "", "cantu", priority, created, expires)

    @Test fun urgentFirstThenNewest() {
        val rows = listOf(insight("a", 3, 10), insight("b", 1, 5), insight("c", 1, 9))
        assertEquals(listOf("c", "b", "a"), AgentInsight.forToday(rows, emptySet(), now = 100).map { it.id })
    }

    @Test fun hidesExpiredAndHandled() {
        val rows = listOf(insight("old", 1, 1, expires = 50), insight("done", 1, 2), insight("ok", 2, 3))
        assertEquals(listOf("ok"), AgentInsight.forToday(rows, setOf("done"), now = 100).map { it.id })
    }

    @Test fun badServerRowsAreSkipped() {
        val json = """[{"id":"x","title":"Porta la staggia","priority":2,"createdAt":5},{"id":"","title":"rotto"},{"nope":1}]"""
        val rows = AgentInsight.listFromJson(json)
        assertEquals(1, rows.size)
        assertTrue(AgentInsight.listFromJson("non json").isEmpty())
    }
}
