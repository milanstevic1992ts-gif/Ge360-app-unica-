package it.edilmilan.ge360.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientMindTest {
    private fun signal(at: Long, signal: ClientReading.Signal, number: String = "24") = at to ClientReading.encode(signal, number, "nota")

    @Test fun moodFollowsTheLastReaction() {
        assertEquals(ClientMind.Mood.UNKNOWN, ClientMind.mood(emptyList()))
        assertEquals(ClientMind.Mood.HAPPY, ClientMind.mood(listOf(ClientMind.Reaction.ENTHUSIAST)))
        assertEquals(ClientMind.Mood.TENSE, ClientMind.mood(listOf(ClientMind.Reaction.ENTHUSIAST, ClientMind.Reaction.CONTESTS)))
        assertEquals(ClientMind.Mood.CALM, ClientMind.mood(listOf(ClientMind.Reaction.DELAY, ClientMind.Reaction.HAPPY)))
        assertEquals(ClientMind.Mood.CALM, ClientMind.mood(listOf(ClientMind.Reaction.ASKS_TIMES)))
    }

    @Test fun onceIsAHintTwiceIsATrait() {
        val once = ClientMind.traits(ClientMind.facts(listOf(signal(1, ClientReading.Signal.TOO_EXPENSIVE))))
        assertFalse(once.single().strong)
        assertEquals("Primi indizi: attento al prezzo", ClientMind.headline(once))
        val facts = ClientMind.facts(listOf(signal(1, ClientReading.Signal.TOO_EXPENSIVE, "10"), signal(5, ClientReading.Signal.COMPARES))) +
            ClientMind.fact(9, ClientMind.Reaction.PAYS_ON_TIME)
        val twice = ClientMind.traits(facts)
        assertTrue(twice.first().strong)
        assertEquals("Attento al prezzo", ClientMind.headline(twice))
        assertEquals("2 volte · Sente altre imprese", twice.first().evidence())
        assertEquals("", ClientMind.headline(emptyList()))
    }

    @Test fun aLostQuoteCountsOnceWithItsLastReason() {
        val facts = ClientMind.facts(listOf(1L to "Preventivo 24 rifiutato · motivo: Tempi",
            2L to "Preventivo 24 non acquisito · motivo: Prezzo · trovato a 500 € in meno", 3L to "Preventivo 25 scaduto senza risposta"))
        assertEquals(listOf(ClientMind.Trait.PRICE), facts.map { it.trait })
        assertEquals("Ha detto no: prezzo", facts.single().text)
    }

    @Test fun circumstancesAndGenericWordsAreNotCharacter() {
        assertTrue(ClientMind.traits(listOf(ClientMind.fact(1, ClientReading.Signal.WAITS_MONEY),
            ClientMind.fact(2, ClientMind.Reaction.COMPLAINS), ClientMind.fact(3, ClientMind.Reaction.HAPPY))).isEmpty())
    }

    @Test fun completesOnlyWhatMilanLeftOpen() {
        val seen = listOf(ClientMind.Seen(ClientMind.Trait.PRICE, 3, ""), ClientMind.Seen(ClientMind.Trait.DETAIL, 2, ""),
            ClientMind.Seen(ClientMind.Trait.TOGETHER, 1, ""))
        val filled = ClientMind.complete(ClientProfile(), seen)
        assertEquals(ClientProfile.Priority.PRICE, filled.priority)
        assertEquals(ClientProfile.Style.PRECISE, filled.style)
        assertEquals(ClientProfile.Decider.UNKNOWN, filled.decider)
        assertEquals(ClientProfile.Priority.QUALITY, ClientMind.complete(ClientProfile(priority = ClientProfile.Priority.QUALITY), seen).priority)
    }

    @Test fun savedWordsStayTheSame() {
        // Sono negli archivi: cambiarle farebbe perdere lo storico.
        listOf("Contenta/o" to "Positivo", "Chiede dei tempi" to "Dubbioso", "Preoccupata/o dal prezzo" to "Dubbioso",
            "Ha pagato puntuale" to "Positivo", "Si lamenta" to "Negativo", "Ci consiglia ad altri" to "Positivo").forEach { (label, relation) ->
            assertEquals(relation, ClientMind.Reaction.of(label)?.relation)
        }
    }
}
