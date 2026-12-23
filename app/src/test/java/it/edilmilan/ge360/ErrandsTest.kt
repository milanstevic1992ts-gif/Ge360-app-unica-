package it.edilmilan.ge360

import it.edilmilan.ge360.Errands.Item
import it.edilmilan.ge360.Errands.Kind.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ErrandsTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val colla = Item("1", "r", "Via Roma 12", "Colla", "3 sacchi", BRING, today)
    private val pittura = Item("2", "g", "Via Giulia 5", "Pittura", "", BUY, null)
    private val scala = Item("3", "r", "Via Roma 12", "Scala", "", BRING, today.plusDays(1))
    private val idraulico = Item("4", "r", "Via Roma 12", "Chiamare idraulico", "", TODO, today.minusDays(1))
    private val all = listOf(colla, pittura, scala, idraulico)

    @Test fun theListOfTheDay() {
        assertEquals(setOf("1", "2", "4"), Errands.forDay(all, today, today).map { it.id }.toSet())
        assertEquals(listOf("3"), Errands.forDay(all, today.plusDays(1), today).map { it.id })
        assertEquals("Da comprare: pittura per Via Giulia 5\nDa portare: colla (3 sacchi) per Via Roma 12\nDa fare: chiamare idraulico per Via Roma 12", Errands.morning(all, today))
        assertNull(Errands.morning(listOf(colla.copy(done = true), scala), today))
    }

    @Test fun asksOnlyWhatIsStillOpen() {
        assertEquals("Hai preso pittura per Via Giulia 5; colla (3 sacchi) per Via Roma 12? Hai fatto: chiamare idraulico per Via Roma 12?", Errands.question(all, today))
        assertNull(Errands.question(listOf(scala), today))
    }

    private fun check(text: String, done: List<Item>?, asked: List<Item> = listOf(colla, pittura)) =
        assertEquals(text, done?.map { it.id }, Errands.answer(text, asked)?.done?.map { it.id })

    @Test fun answersAsPeopleGiveThem() {
        listOf("sì", "Si", "sì tutto", "preso tutto", "ok", "tutto preso").forEach { check(it, listOf(colla, pittura)) }
        listOf("no", "non ancora", "no niente", "dopo").forEach { check(it, emptyList()) }
        listOf("sì, manca la pittura", "ho preso solo la colla", "la pittura no", "presa la colla, la pittura no", "tutto tranne la pittura", "sì la colla ma la pittura no", "no la pittura manca")
            .forEach { check(it, listOf(colla)) }
        listOf("cosa devo fare domani", "domani via Roma portare la scala e il laser", "ciao").forEach { check(it, null) }
        assertEquals("Segnato: colla (3 sacchi) per Via Roma 12. Te lo richiedo domani: pittura per Via Giulia 5.", Errands.said(Errands.answer("manca la pittura", listOf(colla, pittura))!!, "domani"))
    }

    @Test fun rememberedDays() {
        val saved = mapOf("a" to "2026-12-24", "b" to "")
        assertEquals(saved, Errands.decode(Errands.encode(saved)))
        assertTrue(Errands.decode("rotto").isEmpty() && Errands.decode(null).isEmpty())
    }
}
