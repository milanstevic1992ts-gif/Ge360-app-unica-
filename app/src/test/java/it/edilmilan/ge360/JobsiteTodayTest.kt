package it.edilmilan.ge360

import it.edilmilan.ge360.JobsiteToday.Facts
import it.edilmilan.ge360.JobsiteToday.Item
import it.edilmilan.ge360.JobsiteToday.Kind
import it.edilmilan.ge360.JobsiteToday.RateFact
import it.edilmilan.ge360.SiteDayPlanner.Site
import it.edilmilan.ge360.SiteDayPlanner.Task
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class JobsiteTodayTest {
    private val monday = LocalDate.of(2027, 1, 11)
    private fun task(id: String, phase: String, start: LocalDate?, end: LocalDate? = start, status: String = "Da fare", order: Int = 0) =
        Task(id, phase, id, status = status, start = start, end = end, order = order)
    private fun site(vararg tasks: Task) = Site("s", "C1", "Bagno", "Rossi", tasks.toList())

    @Test fun focusShowsTodayLateAndNext() {
        val focus = JobsiteToday.focus(site(
            task("Demolizioni", "Demolizione", monday.minusDays(4)),
            task("Macerie", "Demolizione", monday.minusDays(4), status = "Fatto"),
            task("Tracce", "Ripristini", monday, monday.plusDays(1)),
            task("Posa", "Posa", monday.plusDays(3)),
            task("CILA", "Burocrazia e pratiche", monday)), monday)
        assertEquals(listOf("Ripristini"), focus.current.map { it.phase })
        assertEquals(listOf("Demolizioni"), focus.late.map { it.id })
        assertEquals("Posa", focus.next?.phase)
        assertTrue(focus.undated.isEmpty())
    }

    @Test fun weekendInsideAPhaseIsNotLate() {
        val saturday = monday.plusDays(5)
        val focus = JobsiteToday.focus(site(task("Posa", "Posa", monday.plusDays(4), monday.plusDays(7))), saturday)
        assertTrue(focus.current.isEmpty() && focus.late.isEmpty())
    }

    @Test fun siteWithoutDatesStillShowsTheFirstPhase() {
        val focus = JobsiteToday.focus(site(task("B", "Posa", null, order = 2), task("A", "Demolizione", null, order = 1)), monday)
        assertEquals(listOf("A"), focus.undated.map { it.id })
        assertTrue(JobsiteToday.focus(site(), monday).undated.isEmpty())
        assertTrue(JobsiteToday.focus(site(task("A", "X", null, status = "Fatto")), monday).undated.isEmpty())
    }

    @Test fun worksOfTheDayComeFirst() {
        val works = JobsiteToday.dayWorks(site(
            task("a", "Demolizione", monday.minusDays(4), status = "Fatto", order = 1),
            task("b", "Massetto", monday, order = 2), task("c", "Posa", monday.plusDays(3), order = 3),
            task("d", "Burocrazia e pratiche", monday)), monday)
        assertEquals(listOf("Massetto", "Posa", "Demolizione"), works.all)
        assertEquals(listOf("Massetto"), works.today)
    }

    @Test fun theWorkLivesInTheNoteWithoutTouchingTheRest() {
        val works = listOf("Posa", "Posa battiscopa", "Massetto")
        assertEquals("Posa", JobsiteToday.withWork("", works, "Posa"))
        val note = JobsiteToday.withWork("posa · finito tardi", works, "Posa battiscopa")
        assertEquals("Posa battiscopa · finito tardi", note)
        assertEquals("Posa battiscopa", JobsiteToday.workOf(note, works))
        assertEquals("", JobsiteToday.workOf("finita la posa", works))
    }

    @Test fun nextWorkDaySkipsWeekendAndDonePhases() {
        val friday = monday.plusDays(4)
        assertEquals(monday.plusDays(7), JobsiteToday.nextWorkDay(site(task("Posa", "Posa", friday, monday.plusDays(8))), friday))
        assertNull(JobsiteToday.nextWorkDay(site(task("Posa", "Posa", monday.plusDays(1), status = "Fatto")), monday))
    }

    @Test fun alertsOnlyWhenSomethingIsNeeded() {
        val far = RateFact("2ª rata", "€ 100", false, 80)
        assertTrue(JobsiteToday.alerts(Facts(rates = listOf(far), progress = 38)).isEmpty())
        val near = JobsiteToday.alerts(Facts(rates = listOf(RateFact("1ª rata", "€ 100", false, 40), far), progress = 38)).single()
        assertEquals(Kind.RATE, near.kind)
        assertFalse(near.urgent)
        val all = JobsiteToday.alerts(Facts(late = 1, rates = listOf(RateFact("1ª rata", "€ 100", true, 40)), progress = 41, firOpen = 2,
            buy = listOf("Colla", "Stucco", "Rasante", "Rete"), todos = listOf("CILA"), pendingExtras = 1, allDone = true))
        assertEquals(listOf(Kind.LATE, Kind.RATE, Kind.FIR, Kind.BUY, Kind.TODO, Kind.EXTRA, Kind.FINISH), all.map { it.kind })
        assertEquals("Colla, Stucco, Rasante e un altro", all[3].detail)
    }

    @Test fun closingTwiceDoesNotRepeatOrErase() {
        val first = JobsiteToday.merge("Pioggia al mattino", listOf("Tracce chiuse"))
        assertEquals("Pioggia al mattino\n• Tracce chiuse", first)
        assertEquals("$first\n• Massetto", JobsiteToday.merge(first, listOf("tracce chiuse", "Massetto", "")))
        assertEquals("", JobsiteToday.merge("", emptyList()))
    }

    @Test fun percentArticle() =
        assertEquals(listOf("al 40%", "all'80%", "al 100%"), listOf(40, 80, 100).map(JobsiteToday::at))

    @Test fun reminderOnlyForOpenDaysWithWork() {
        val working = site(task("Posa", "Posa", monday))
        val idle = site(task("Posa", "Posa", monday.plusDays(3)), task("CILA", "Burocrazia e pratiche", monday))
        fun ask(s: Site, present: Boolean = false, ticked: Boolean = false, closed: Boolean = false) = JobsiteToday.shouldClose(s, monday, present, ticked, closed)
        assertTrue(ask(working))
        assertFalse(ask(working, present = true, closed = true))
        assertFalse(ask(idle))
        assertTrue(ask(idle, present = true) && ask(idle, ticked = true))
        assertEquals("Manca una foto", JobsiteToday.closingHint(present = true, photos = false))
        assertEquals("Mancano le presenze e una foto", JobsiteToday.closingHint(present = false, photos = false))
    }

    @Test fun nextReminderTime() {
        val rome = ZoneId.of("Europe/Rome")
        fun next(h: Int, m: Int, day: LocalDate = monday) = JobsiteToday.nextAt(day.atTime(h, m).atZone(rome), 18, 30, rome).toLocalDateTime()
        assertEquals(monday.atTime(18, 30), next(18, 29))
        assertEquals(monday.plusDays(1).atTime(18, 30), next(18, 30))
        // Cambio dell'ora di fine marzo: restano le 18:30.
        assertEquals(LocalDate.of(2027, 3, 28).atTime(18, 30), next(20, 0, LocalDate.of(2027, 3, 27)))
    }

    @Test fun skippedDayMovesOnlyWhatIsLeft() {
        val friday = monday.plusDays(4)
        val rows = JobsiteToday.shift(site(
            task("Fatto", "Impianti", monday, friday, status = "Fatto"),
            task("Ritardo", "Impianti", monday),
            task("Iniziata", "Ripristini", friday.minusDays(1), friday, order = 1),
            task("Oggi", "Ripristini", friday, order = 2),
            task("Senza fine", "Posa", friday.plusDays(3), null, order = 3),
            task("Posa", "Posa", friday.plusDays(3), friday.plusDays(5), order = 4),
            task("CILA", "Burocrazia e pratiche", friday), task("Libera", "Pulizia", null)), friday, 1)
        assertEquals(listOf("Iniziata", "Oggi", "Senza fine", "Posa"), rows.map { it.task.id })
        val next = friday.plusDays(3)
        assertEquals(friday.minusDays(1) to next, rows[0].start to rows[0].end)
        assertEquals(next to next, rows[1].start to rows[1].end)
        assertEquals(next.plusDays(1) to null, rows[2].start to rows[2].end)
        assertEquals(next.plusDays(1) to next.plusDays(3), rows[3].start to rows[3].end)
        assertTrue(JobsiteToday.shift(site(task("A", "Posa", friday)), friday, 0).isEmpty())
    }

    @Test fun christmasIsNeverAWorkingDay() {
        val eve = LocalDate.of(2026, 12, 24)
        val home = site(task("Posa", "Posa", eve, eve.plusDays(4)))
        // Natale 2026 e' venerdi': si lavora giovedi' 24 e lunedi' 28.
        assertTrue(JobsiteToday.focus(home, eve.plusDays(1)).current.isEmpty())
        assertEquals("giorno 2 di 2", JobsiteToday.focus(home, eve.plusDays(4)).current.single().dayLabel)
        assertEquals(eve.plusDays(4), JobsiteToday.addWorkdays(eve, 1))
        assertEquals(eve.plusDays(4), AcceptedJobPlanner.endDate(eve.plusDays(1), 1))
        assertEquals(eve.plusDays(1), JobsiteToday.onClosedDay(site(task("X", "Posa", eve.plusDays(1))), eve))
        assertNull(JobsiteToday.onClosedDay(home, eve))
    }

    @Test fun closureMovesOnlyOpenWork() {
        val rows = JobsiteToday.remap(site(task("Prima", "A", monday.minusDays(3)), task("Fatta", "A", monday, status = "Fatto"),
            task("A cavallo", "B", monday.minusDays(3), monday), task("Dopo", "C", monday)), monday) { if (it.isBefore(monday)) it else it.plusDays(7) }
        assertEquals(listOf("A cavallo", "Dopo"), rows.map { it.task.id })
        assertEquals(monday.minusDays(3) to monday.plusDays(7), rows[0].start to rows[0].end)
    }

    @Test fun idleReasonSurvivesInTheReport() {
        val line = JobsiteToday.idleLine("Pioggia", " tutto  il giorno ")
        assertEquals("pioggia, tutto il giorno", JobsiteToday.idleReason(JobsiteToday.merge("Ponteggio bagnato", listOf(line))))
        assertEquals("influenza", JobsiteToday.idleReason(JobsiteToday.idleLine("Altro", "influenza")))
        assertNull(JobsiteToday.idleReason("Pioggia al mattino"))
    }

    @Test fun presenceWords() =
        assertEquals(listOf("intera", "mezza", "6,5 h"), listOf(8.0, 4.0, 6.5).map(JobsiteToday::hours))

    @Test fun searchIgnoresAccentsAndOrder() {
        val items = listOf(Item(1, "Documenti", "DDT Ferramenta", "n. 12"), Item(3, "Foto", "Umidità parete", "lun 11"), Item(2, "Appunti", "Altezza specchio", ""))
        assertEquals(listOf(3L), JobsiteToday.find(items, null, "PARETE umidita").map { it.at })
        assertEquals(listOf(3L, 2L, 1L), JobsiteToday.find(items, null, " ").map { it.at })
        assertEquals(listOf(1L), JobsiteToday.find(items, "Documenti", "").map { it.at })
    }
}
