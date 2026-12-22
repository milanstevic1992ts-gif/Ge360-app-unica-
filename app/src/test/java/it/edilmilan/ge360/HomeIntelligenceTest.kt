package it.edilmilan.ge360

import it.edilmilan.ge360.agenda.AgendaDayItem
import it.edilmilan.ge360.agenda.AgendaDaySnapshot
import it.edilmilan.ge360.agenda.AgendaSourceDeadline
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.giornata.WorkSession
import org.junit.Assert.*
import org.junit.Test

class HomeIntelligenceTest {
    private fun item(key: String, urgent: Boolean = false) =
        AgendaDayItem(key, key, "", 0L, false, urgent)
    private fun plan(overdue: List<AgendaDayItem> = emptyList(),
                     today: List<AgendaDayItem> = emptyList(),
                     unplanned: List<AgendaDayItem> = emptyList()) =
        AgendaDaySnapshot(overdue, today, emptyList(), emptyList(), unplanned)

    @Test fun failedSourcesDoNotReportFreeDay() {
        assertEquals("Impegni non verificati", HomeIntelligence.priority(plan(), true).title)
        assertEquals("Niente in scadenza oggi", HomeIntelligence.priority(plan(), false).title)
        assertEquals("Timer non verificati", HomeIntelligence.work(null, null).title)
        assertTrue(HomeIntelligence.work(null, null).detail.contains("non disponibili"))
    }

    @Test fun overdueFirstAndPersistentRemindersVisible() {
        val reminder = item("reminder").copy(source = AgendaSourceDeadline(
            "reminder", AgendaSourceDeadline.JOB_WORKFLOW_TASK, "reminder", "Promemoria generale Home", 0))
        val result = HomeIntelligence.priority(plan(listOf(item("late")), listOf(item("now")),
            listOf(reminder, item("ordinary"))), true)
        assertEquals(listOf("late", "now", "reminder"), result.items.map { it.key })
        assertEquals("1 in arretrato", result.title)
        assertTrue(result.detail.contains("1 senza data"))
    }

    @Test fun arrangeHappensBeforeTheCutToThree() {
        val rows = listOf("a", "b", "c", "hot").map { item(it) }
        val result = HomeIntelligence.priority(plan(today = rows), false) { list -> list.sortedByDescending { it.key == "hot" } }
        assertEquals(listOf("hot", "a", "b"), result.items.map { it.key })
    }

    @Test fun aPromiseIsNeverCut() {
        val rows = listOf("a", "b", "c", "promise1", "promise2").map { item(it) }
        val result = HomeIntelligence.priority(plan(overdue = rows), false, always = { it.key.startsWith("promise") })
        assertEquals(listOf("promise1", "promise2", "a"), result.items.map { it.key })
        assertTrue(result.detail.contains("+ altre 2"))
        val many = HomeIntelligence.priority(plan(today = rows), false, always = { true })
        assertEquals(5, many.items.size)
    }

    @Test fun timerLinkedJobRankedWithoutGuessing() {
        val a = JobsiteRecord(ge360Id = "a", updatedAt = 200)
        val b = JobsiteRecord(ge360Id = "b", updatedAt = 100)
        val result = HomeIntelligence.work(listOf(a,b), listOf(WorkSession(jobsiteId = "b", collaborator = "X")))
        assertEquals(listOf("b","a"), result.jobs.map { it.ge360Id })
        assertEquals("1 timer attivo", result.title)
        assertTrue(HomeIntelligence.work(emptyList(), emptyList()).jobs.isEmpty())
        assertEquals("Nessun timer attivo", HomeIntelligence.work(listOf(a), emptyList()).title)
    }
}
