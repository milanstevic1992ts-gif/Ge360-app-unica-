package it.edilmilan.ge360.core.common

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClientStoryTest {
    private val day = LocalDate.of(2026, 12, 1)
    private fun quote(status: String, total: Double = 1000.0, reason: String = "") =
        ClientStory.Quote("e", "24", "Terrazza", status, total, 1L, reason)
    private fun step(at: Long, status: String) = ClientStory.Step(at, status)

    @Test fun onlyDecidedQuotesCount() {
        val totals = ClientStory.totals(listOf(quote("Completato", 8000.0), quote("Accettato", 5000.0), quote("Rifiutato"),
            quote("Scaduto"), quote("Inviato"), quote("Bozza")))
        assertEquals(ClientStory.Totals(2, 4, 13000.0), totals)
    }

    @Test fun repeatedSavesAreOneStepAndTheCurrentStateIsNeverMissing() {
        val steps = ClientStory.steps(listOf(step(1, "Bozza"), step(2, "Bozza"), step(3, "Inviato")), step(9, "Accettato"))
        assertEquals(listOf("Bozza", "Inviato", "Accettato"), steps.map { it.status })
        assertEquals(listOf(step(9, "Scaduto")), ClientStory.steps(emptyList(), step(9, "Scaduto")))
    }

    @Test fun acceptedDateIsTheYesNotTheEndOfTheJob() {
        assertEquals(5L, ClientStory.since(listOf(step(1, "Inviato"), step(5, "Accettato"), step(7, "Lavoro iniziato"), step(9, "Completato"))))
        // Riaperto e poi perso di nuovo: conta l'ultima volta.
        assertEquals(8L, ClientStory.since(listOf(step(1, "Scaduto"), step(4, "Inviato"), step(8, "Scaduto"))))
    }

    @Test fun reasonOnlyOnTheFinalLoss() {
        val rows = ClientStory.quoteEntries(quote("Rifiutato", reason = "Prezzo"),
            listOf(step(1, "Scaduto"), step(2, "Inviato"), step(3, "Rifiutato")))
        assertEquals(listOf("Terrazza · N. 24", "Terrazza · N. 24", "Terrazza · N. 24 · Prezzo"), rows.map { it.detail })
    }

    @Test fun temperatureTellsWhenItChanged() {
        val rows = ClientStory.heatEntries(quote("Inviato"), day, ClientProfile(), false, listOf(
            ClientStory.Mark(ClientReading.Signal.POSTPONES, 30, day.plusDays(6)),
            ClientStory.Mark(ClientReading.Signal.ASKS_START, 10, day.plusDays(1)),
            ClientStory.Mark(ClientReading.Signal.TOO_EXPENSIVE, 20, day.plusDays(3), "trovato a meno")))
        assertEquals(listOf("Temperatura: calda", "Resta calda", "Da calda a fredda"), rows.map { it.title })
        assertEquals("Dice che è caro · Terrazza · trovato a meno", rows[1].detail)
    }

    @Test fun signalBeforeTheRecordedSendingIsNotLost() {
        val rows = ClientStory.heatEntries(quote("Inviato"), day, ClientProfile(), false,
            listOf(ClientStory.Mark(ClientReading.Signal.ASKS_START, 1, day.minusDays(2))))
        assertEquals(ClientReading.Heat.HOT, rows.single().heat)
    }

    @Test fun factsAreNotToldTwice() {
        val known = setOf("24")
        assertNull(ClientStory.factEntry(1, "Follow-up", ClientReading.encode(ClientReading.Signal.NO_ANSWER, "24", "x"), known))
        assertNull(ClientStory.factEntry(1, "Follow-up", "Preventivo 24 rifiutato · motivo: Prezzo", known))
        // Preventivo eliminato: la nota e' l'unica traccia rimasta e resta visibile.
        assertEquals(ClientStory.Kind.CONTACT, ClientStory.factEntry(1, "Follow-up", "Preventivo 99 rifiutato · motivo: Prezzo", known)?.kind)
        assertEquals("Relazione da caldo a freddo", ClientStory.factEntry(1, "Altro", ClientStory.relationChange("Caldo", "Freddo"), known)?.title)
    }

    @Test fun newestFirstAndFiltered() {
        val rows = listOf(ClientStory.Entry(1, ClientStory.Kind.CONTACT, "a", ""), ClientStory.Entry(3, ClientStory.Kind.QUOTE, "b", ""),
            ClientStory.Entry(2, ClientStory.Kind.CONTACT, "c", ""))
        assertEquals(listOf("b", "c", "a"), ClientStory.log(rows).map { it.title })
        assertEquals(listOf("c", "a"), ClientStory.log(rows, ClientStory.Kind.CONTACT).map { it.title })
    }
}
