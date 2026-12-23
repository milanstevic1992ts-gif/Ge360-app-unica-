package it.edilmilan.ge360

import it.edilmilan.ge360.CrewSay.Person
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Nomi inventati. */
class JarvisDayTest {
    private val people = listOf(Person("m", "Milan", true), Person("a", "Marco Prova"), Person("b", "Ana Finta"), Person("c", "Slobodan"))
    private fun crew(text: String, asked: Boolean = true) = CrewSay.parse(text, people, asked)

    @Test fun whoWorkedAndHowMuch() {
        assertEquals(mapOf("m" to 8.0, "a" to 8.0, "b" to 4.0), crew("io e Marco tutto il giorno, Ana mezza"))
        assertEquals(mapOf("m" to 8.0, "a" to 8.0, "b" to 4.0), crew("io e Marco tutto il giorno Ana mezza giornata"))
        assertEquals(mapOf("m" to 8.0, "a" to 8.0), crew("io e marco"))
        assertEquals(mapOf("b" to 4.0, "c" to 4.0), crew("mezza giornata Ana e Slobodan"))
        assertEquals(mapOf("a" to 6.0, "m" to 8.0), crew("Marco sei ore, io giornata intera"))
        assertEquals(mapOf("c" to 8.0), crew("Slobodano"))
    }

    @Test fun onlyWhenItIsAboutPresence() {
        assertEquals(setOf("m", "a"), crew("oggi in via Roma io e Marco giornata intera", false).keys)
        listOf("io e Marco in via Roma", "domani Marco giornata intera", "chiamare Marco", "chi ha lavorato", "Marco non ha lavorato", "via Roma portare la colla").forEach {
            assertTrue(it, crew(it, false).isEmpty())
        }
    }

    @Test fun itIsSaidBack() = assertEquals("tu e Marco Prova giornata intera, Ana Finta mezza",
        CrewSay.said(listOf(people[0] to 8.0, people[1] to 8.0, people[2] to 4.0)))

    @Test fun oneMessageOrNone() {
        assertNull(DayBrief.morning(DayBrief.Morning(emptyList(), emptyList(), null, emptyList())))
        assertNull(DayBrief.evening(DayBrief.Evening(null, emptyList(), emptyList(), emptyList(), emptyList())))
        val morning = DayBrief.morning(DayBrief.Morning(listOf("Via Roma 12 (posa)"), listOf("8:30 Sopralluogo"), "Da portare: colla per Via Roma 12", listOf("DURC (domani)")))!!
        assertEquals("Prima di partire", morning.title)
        assertEquals("Cantiere: Via Roma 12 (posa)\nAppuntamenti: 8:30 Sopralluogo\nDa portare: colla per Via Roma 12\nScadenze: DURC (domani)", morning.text)
        val evening = DayBrief.evening(DayBrief.Evening("Hai preso colla?", listOf("Via Roma 12", "Via Giulia 5"), listOf("Via Roma 12 (posa)", "Da portare: scala"), emptyList(), emptyList()))!!
        assertEquals("Com'è andata oggi?" to "Hai preso colla?\nChi ha lavorato in Via Roma 12 e Via Giulia 5?\nDomani: Via Roma 12 (posa)\nDa portare: scala", evening.title to evening.text)
        assertEquals("Per domani", DayBrief.evening(DayBrief.Evening(null, emptyList(), listOf("x"), emptyList(), emptyList()))!!.title)
    }

    @Test fun onlyNearDeadlines() {
        val today = LocalDate.of(2026, 12, 23)
        val data = Obligations(emptyList(), listOf(Obligations.Deadline("1", "F24", "", today.plusDays(1), 1, false), Obligations.Deadline("2", "IVA", "", today.plusDays(20), 20, false),
            Obligations.Deadline("3", "INPS", "", today.minusDays(2), -2, true)), listOf(Obligations.Document("durc", "DURC", today, 0, Obligations.State.EXPIRING)))
        assertEquals(listOf("F24 (domani)", "INPS (in ritardo)", "DURC (oggi)"), DayBrief.deadlines(data, today))
    }
}
