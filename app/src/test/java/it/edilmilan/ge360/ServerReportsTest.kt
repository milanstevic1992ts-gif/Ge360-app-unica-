package it.edilmilan.ge360

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** I file in `resources/server` sono risposte vere del backend, con dati inventati. */
class ServerReportsTest {
    private fun json(name: String) = JSONObject(requireNotNull(javaClass.getResource("/server/$name.json")).readText())

    @Test fun crewReadsTheServerAnswer() {
        val data = CrewStats.parse(json("productivity"))
        val (ana, bruno) = data.people
        assertEquals(listOf("Ana", 24, 0, 117), listOf(ana.name, ana.full, ana.part, ana.index))
        assertEquals(listOf("Bruno", 0, 18, null), listOf(bruno.name, bruno.full, bruno.part, bruno.index))
        assertEquals(33.0, data.totalDays, 0.0)
        assertEquals("Dicembre 2026", ana.months.first().first)
        assertEquals(60_000L, data.usualPerDay)
        assertEquals("Demolizioni", data.slow.single().phase)
        assertEquals(listOf("Pioggia" to 2), data.lost)
    }

    @Test fun crewWithoutHistoryHasNoComparison() {
        val data = CrewStats.parse(JSONObject("""{"people":[{"id":"a","name":"Ana","days":0.5,"siteYieldIndex":null}],"usualPerDayCents":null}"""))
        assertNull(data.usualPerDay)
        assertNull(data.people.single().index)
        assertEquals(3, data.neededSites)
        assertTrue(CrewStats.parse(JSONObject()).people.isEmpty())
    }

    @Test fun daysThePriceCanPay() {
        val (long, early, done) = CrewStats.parse(JSONObject("""{"sites":[
            {"title":"A","days":10,"budgetDays":15.2,"expectedDays":20.0,"daysState":"over"},
            {"title":"B","days":1,"budgetDays":8,"expectedDays":null,"daysState":"early"},
            {"title":"C","days":9,"finished":true,"budgetDays":null}]}""")).sites
        assertTrue(long.over && !early.over)
        assertEquals("10 su 15 giornate che il prezzo regge · di questo passo ne servono 20", CrewStats.budgetLabel(long))
        assertEquals("1 su 8 giornate che il prezzo regge", CrewStats.budgetLabel(early))
        assertEquals("", CrewStats.budgetLabel(done))
    }

    @Test fun daysAreReadInHalves() {
        assertEquals("11", CrewStats.days(11.0))
        assertEquals("11,5", CrewStats.days(11.46))
        assertEquals("1 giornata", CrewStats.daysLabel(1.0))
        assertEquals("0,5 giornate", CrewStats.daysLabel(0.5))
    }

    @Test fun obligationsReadTheServerAnswer() {
        val page = Obligations.parse(json("obligations"))
        assertEquals(Obligations.WASTE_TODO, page.todo.single().id)
        val inps = page.deadlines.first { it.title.startsWith("INPS") }
        assertEquals(LocalDate.of(2027, 2, 16), inps.date)
        assertTrue(page.deadlines.first().late && !inps.late)
        assertEquals("16 feb", Obligations.shortDate(inps.date))
        val durc = page.documents.first()
        assertEquals(Obligations.DURC, durc.kind)
        assertEquals(Obligations.State.VALID, durc.state)
        assertEquals("Scade il 22 aprile 2027", Obligations.detail(durc))
        assertTrue(page.documents.any { it.kind == Obligations.LICENCE && it.state == Obligations.State.MISSING })
    }

    @Test fun finishedAndUncertainDeadlinesAreHidden() {
        fun row(id: String, state: String, certain: Boolean) = """{"id":"$id","title":"$id","date":"2027-02-16","state":"$state","certain":$certain}"""
        val page = Obligations.parse(JSONObject("""{"deadlines":[${row("a", "done", true)},${row("b", "due", false)},${row("c", "late", true)}]}"""))
        assertEquals(listOf("c" to true), page.deadlines.map { it.id to it.late })
    }

    @Test fun taxReadsTheServerAnswer() {
        val tax = Obligations.tax(json("tax"))
        assertEquals(2026, tax.year)
        assertEquals(1_522_832L, tax.total)
        assertEquals(30, tax.percent)
        assertTrue(tax.notes.first().startsWith("Stima di massima"))
    }
}
