package it.edilmilan.ge360

import it.edilmilan.ge360.SiteDayPlanner.Kind
import it.edilmilan.ge360.SiteDayPlanner.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class SiteDayPlannerTest {
    private val mon = LocalDate.of(2026, 1, 12)
    private val tue = mon.plusDays(1)
    private val fri = mon.plusDays(4)
    private val sat = mon.plusDays(5)

    private fun task(id: String, phase: String, start: LocalDate?, end: LocalDate? = start, pack: String = "",
                     status: String = SiteDayPlanner.TASK_TODO, photo: Boolean = false, order: Int = 0) =
        SiteDayPlanner.Task(id, phase, "$phase $id", status = status, packId = pack, photoRequired = photo,
            start = start, end = end, order = order)

    private fun site(id: String, title: String, vararg tasks: SiteDayPlanner.Task) =
        SiteDayPlanner.Site(id, "CANT-$id", title, "Cliente", tasks.toList())

    private val packs = mapOf(
        "piastrelle" to listOf(
            SiteDayPlanner.PackItem(Kind.TOOL, "Tagliapiastrelle"),
            SiteDayPlanner.PackItem(Kind.TOOL, "Aspiratore professionale"),
            SiteDayPlanner.PackItem(Kind.MATERIAL, "Colla C2TE", "sacchi")),
        "demolizioni" to listOf(
            SiteDayPlanner.PackItem(Kind.TOOL, "Martello demolitore"),
            SiteDayPlanner.PackItem(Kind.TOOL, "Aspiratore professionale"),
            SiteDayPlanner.PackItem(Kind.MATERIAL, "Sacchi macerie"))
    )

    @Test fun phaseCoversItsDaysButNotTheWeekendInTheMiddle() {
        val t = task("1", "Posa", fri, mon.plusDays(7)) // venerdi' → lunedi' dopo
        assertTrue(SiteDayPlanner.covers(t, fri))
        assertFalse(SiteDayPlanner.covers(t, sat))
        assertTrue(SiteDayPlanner.covers(t, mon.plusDays(7)))
        assertEquals(2, SiteDayPlanner.workdays(fri, mon.plusDays(7)))
        assertFalse(SiteDayPlanner.covers(task("2", "Posa", null), mon))
    }

    @Test fun tasksOfTheSamePhaseBecomeOnePhaseWithDayCount() {
        val s = site("a", "Bagno Rossetti",
            task("1", "Posa", mon, tue, "piastrelle", order = 2),
            task("2", "Posa", tue, tue, order = 3),
            task("3", "Demolizione", mon.minusDays(7), order = 1))
        val phases = SiteDayPlanner.phasesOn(s, tue)
        assertEquals(1, phases.size)
        assertEquals("Posa", phases.single().phase)
        assertEquals(2, phases.single().tasks.size)
        assertEquals("giorno 2 di 2", phases.single().dayLabel)
    }

    @Test fun sameToolOnTwoSitesIsFlaggedOnBoth() {
        val load = SiteDayPlanner.load(mon,
            listOf(site("a", "Bagno Rossetti", task("1", "Posa", mon, pack = "piastrelle")),
                site("b", "Cucina Verdi", task("2", "Demolizione", mon, pack = "demolizioni"))),
            packs, emptyMap(), emptyMap())
        val aspiratori = load.lines.filter { it.name == "Aspiratore professionale" }
        assertEquals(2, aspiratori.size)
        assertEquals(listOf("Cucina Verdi"), aspiratori.first { it.siteId == "a" }.alsoAt)
        assertEquals(listOf("Bagno Rossetti"), aspiratori.first { it.siteId == "b" }.alsoAt)
        assertEquals(6, load.total)
        assertEquals(0, load.loaded)
    }

    @Test fun phaseWithoutPackSaysSoInsteadOfInventing() {
        val load = SiteDayPlanner.load(mon, listOf(site("a", "Cucina Verdi", task("1", "Verifica", mon))),
            packs, emptyMap(), emptyMap())
        val phase = load.sites.single().phases.single()
        assertTrue(phase.noPack)
        assertTrue(phase.lines.isEmpty())
    }

    @Test fun statesComeFromTheJobsiteResourcesThenFromRequests() {
        val resources = mapOf("a" to listOf(
            SiteDayPlanner.Resource(10, Kind.TOOL, "tagliapiastrelle", 1.0, "pz", "In furgone"),
            SiteDayPlanner.Resource(11, Kind.TOOL, "Aspiratore professionale", 1.0, "pz", "In cantiere"),
            SiteDayPlanner.Resource(12, Kind.TOOL, "Livella", 1.0, "pz", "Mancante")))
        val requests = mapOf("a" to listOf(
            SiteDayPlanner.Request(20, Kind.MATERIAL, "Colla C2TE", 12.0, "sacchi", "Richiesto"),
            SiteDayPlanner.Request(21, Kind.MATERIAL, "Fugante grigio", 5.0, "kg", "Consegnato")))
        val load = SiteDayPlanner.load(mon, listOf(site("a", "Bagno Rossetti", task("1", "Posa", mon, pack = "piastrelle"))),
            packs, resources, requests)
        val byName = load.lines.associateBy { it.name }
        assertEquals(State.LOADED, byName.getValue("tagliapiastrelle").state)
        assertEquals(10L, byName.getValue("tagliapiastrelle").resourceId)
        assertEquals(State.ON_SITE, byName.getValue("Aspiratore professionale").state)
        assertEquals(State.TO_BUY, byName.getValue("Colla C2TE").state)
        assertEquals(12.0, byName.getValue("Colla C2TE").quantity!!, 0.0)
        // Segnato sul cantiere ma fuori dai pacchetti: compare in "Altro".
        assertEquals("", byName.getValue("Livella").phase)
        assertEquals(State.MISSING, byName.getValue("Livella").state)
        // Una richiesta gia' consegnata non torna nella lista.
        assertNull(byName["Fugante grigio"])
        // Gia' in cantiere non conta come cosa da caricare.
        assertEquals(3, load.total)
        assertEquals(1, load.loaded)
        assertEquals(1, load.missing)
        assertEquals(listOf("Colla C2TE"), load.toBuy.map { it.name })
    }

    @Test fun hiddenLinesAndDoneOrMovedPhasesStayOut() {
        val sites = listOf(
            site("a", "Bagno Rossetti", task("1", "Posa", mon, pack = "piastrelle")),
            site("b", "Cucina Verdi", task("2", "Demolizione", mon, pack = "demolizioni", status = SiteDayPlanner.TASK_DONE)),
            site("c", "Sala Neri", task("3", "Pittura", tue, pack = "piastrelle"))) // spostata a martedi'
        val hidden = setOf(SiteDayPlanner.key("a", Kind.TOOL, "Aspiratore  Professionale"))
        val load = SiteDayPlanner.load(mon, sites, packs, emptyMap(), emptyMap(), hidden)
        assertEquals(listOf("a"), load.sites.map { it.site.id })
        assertFalse(load.lines.any { it.name == "Aspiratore professionale" })
        assertEquals(listOf("c"), SiteDayPlanner.load(tue, sites, packs, emptyMap(), emptyMap()).sites.map { it.site.id })
    }

    @Test fun sitesWithoutDatesAreReportedNotGuessed() {
        val load = SiteDayPlanner.load(mon, listOf(site("a", "Bagno Rossetti", task("1", "Posa", null, pack = "piastrelle"))),
            packs, emptyMap(), emptyMap())
        assertTrue(load.empty)
        assertEquals(listOf("a"), load.undated.map { it.id })
    }

    @Test fun nextPhaseIsTheFirstDatedOneAfterToday() {
        val s = site("a", "Bagno Rossetti",
            task("1", "Posa", mon), task("2", "Stuccatura", mon.plusDays(2)), task("3", "Pulizia", mon.plusDays(4)))
        assertEquals("Stuccatura", SiteDayPlanner.nextPhase(s, mon)?.phase)
        assertNull(SiteDayPlanner.nextPhase(s, fri))
    }

    @Test fun textsUseOnlyRealData() {
        val load = SiteDayPlanner.load(tue,
            listOf(site("a", "Bagno Rossetti", task("1", "Posa", tue, pack = "piastrelle")),
                site("b", "Cucina Verdi", task("2", "Demolizione", tue, pack = "demolizioni"))),
            packs, emptyMap(), mapOf("b" to listOf(SiteDayPlanner.Request(1, Kind.MATERIAL, "Sacchi macerie", 40.0, "pz", "Richiesto"))))
        assertEquals("Domani: Bagno Rossetti (posa) e Cucina Verdi (demolizione)", SiteDayPlanner.notificationTitle(load))
        assertEquals("6 cose da caricare · 1 da comprare", SiteDayPlanner.notificationText(load))
        val text = SiteDayPlanner.shareText(load, "martedì 13 gennaio")
        assertTrue(text.contains("DA COMPRARE"))
        assertTrue(text.contains("☐ Sacchi macerie · 40 pz · Cucina Verdi"))
        assertNull(SiteDayPlanner.notificationTitle(SiteDayPlanner.load(sat, emptyList(), packs, emptyMap(), emptyMap())))
    }
}
