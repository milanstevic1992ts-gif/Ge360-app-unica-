package it.edilmilan.ge360.core.common

import it.edilmilan.ge360.core.common.ClientReading.Doubt
import it.edilmilan.ge360.core.common.ClientReading.Heat
import it.edilmilan.ge360.core.common.ClientReading.Seen
import it.edilmilan.ge360.core.common.ClientReading.Signal
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ClientReadingTest {
    private val sent = LocalDate.of(2027, 1, 11) // lunedì
    private val none = ClientProfile()
    private fun read(day: Long, vararg seen: Pair<Signal, Long>, profile: ClientProfile = none, over: Boolean = false) =
        ClientReading.read(sent, profile, over, seen.map { Seen(it.first, sent.plusDays(it.second)) }, sent.plusDays(day))
    private fun facts(profile: ClientProfile = none, vararg seen: Seen, cheaper: Pair<String, Double>? = null, until: LocalDate? = null) =
        FollowUpStrategy.Facts("Laura", "Laura Bianchi", "Bagno completo", "PRE-118", 8450.0, sent, profile, cheaper,
            seen = seen.toList(), validUntil = until)

    @Test fun withoutFactsItDoesNotGuess() {
        val r = read(3)
        assertEquals(Heat.UNKNOWN, r.heat)
        assertEquals(Doubt.UNKNOWN, r.doubt)
    }

    @Test fun lastSignalDecidesTheTemperature() {
        assertEquals(Heat.HOT, read(4, Signal.ASKS_START to 4).heat)
        assertEquals(Heat.WARM, read(4, Signal.TOO_EXPENSIVE to 4).heat)
        assertEquals(Heat.COLD, read(6, Signal.ASKS_DETAILS to 2, Signal.POSTPONES to 5).heat)
        assertEquals(Heat.HOT, read(6, Signal.POSTPONES to 2, Signal.ASKS_START to 6).heat)
    }

    @Test fun silenceCoolsButWaitingForTheBankDoesNot() {
        assertEquals(Heat.COLD, read(12).heat)
        assertEquals(Doubt.SILENCE, read(12).doubt)
        // Era caldo, poi e' sparito.
        val gone = read(20, Signal.ASKS_START to 2)
        assertNotEquals(Heat.HOT, gone.heat)
        assertEquals(Doubt.SILENCE, gone.doubt)
        val bank = read(14, Signal.WAITS_MONEY to 2)
        assertEquals(Heat.WARM, bank.heat)
        assertEquals(Doubt.FUNDS, bank.doubt)
    }

    @Test fun profileAnticipatesTheDoubt() {
        assertEquals(Doubt.PRICE, read(2, over = true).doubt)
        assertEquals(Doubt.TOGETHER, read(2, profile = ClientProfile(decider = ClientProfile.Decider.COUPLE)).doubt)
        assertEquals(Doubt.WORRY, read(2, profile = ClientProfile(style = ClientProfile.Style.CAUTIOUS)).doubt)
        // Quello che ha detto vince sul profilo.
        assertEquals(Doubt.READY, read(2, Signal.ASKS_START to 2, over = true).doubt)
    }

    @Test fun signalsAreTiedToTheirEstimate() {
        Signal.values().forEach { s ->
            assertEquals(s, ClientReading.decode(ClientReading.encode(s, "PRE-118", "ha detto · preventivo PRE-9"), "PRE-118"))
            assertNull(ClientReading.decode(ClientReading.encode(s, "PRE-118"), "PRE-11"))
        }
        assertNull(ClientReading.decode("Telefonata di cortesia", "PRE-118"))
    }

    @Test fun nextContactFollowsTheSignal() {
        assertEquals(sent, ClientReading.nextContact(Signal.ASKS_START, sent))
        // Venerdì + 1 = sabato → lunedì.
        assertEquals(LocalDate.of(2027, 1, 18), ClientReading.nextContact(Signal.TOO_EXPENSIVE, LocalDate.of(2027, 1, 15)))
        assertEquals(LocalDate.of(2027, 2, 10), ClientReading.nextContact(Signal.POSTPONES, sent))
    }

    @Test fun messagesNeverPressOrInventAndAskOneThing() {
        val pressure = Regex("scont|solo oggi|ultim|affrett|occasione|approfitt", RegexOption.IGNORE_CASE)
        val signals: List<Signal?> = Signal.values().toList() + null
        for (signal in signals) for (style in ClientProfile.Style.values()) for (priority in ClientProfile.Priority.values())
            for (decider in ClientProfile.Decider.values()) for (variant in FollowUpStrategy.Variant.values()) for (day in listOf(4L, 11L, 25L)) {
                val seen = listOfNotNull(signal?.let { Seen(it, sent.plusDays(day)) }).toTypedArray()
                val plan = FollowUpStrategy.plan(facts(ClientProfile(decider = decider, priority = priority, style = style), *seen), sent.plusDays(day), variant)
                val m = plan.message
                assertFalse(m, pressure.containsMatchIn(m))
                assertFalse(m, m.contains("  ") || m.contains(".."))
                assertFalse(m, m.contains("€"))
                assertTrue(m, m.length < 600)
                assertTrue(m, m.count { it == '?' } <= 2)
                ClientProfile.Style.values().filter { it.label != "Non so" }.forEach { assertFalse(m, m.contains(it.label, true)) }
            }
    }

    @Test fun sameDoubtSoundsDifferentForDifferentPeople() {
        val seen = Seen(Signal.TOO_EXPENSIVE, sent.plusDays(4))
        fun text(style: ClientProfile.Style) = FollowUpStrategy.plan(facts(ClientProfile(style = style), seen), sent.plusDays(4)).message
        assertTrue(text(ClientProfile.Style.DIRECT).length < text(ClientProfile.Style.UNKNOWN).length)
        assertTrue(text(ClientProfile.Style.PRECISE).contains("voce per voce"))
        assertTrue(text(ClientProfile.Style.FRIENDLY).contains("spero stia bene"))
    }

    @Test fun hotAndSilentClientsGetACall() {
        assertEquals(ClientProfile.Channel.PHONE, FollowUpStrategy.plan(facts(none, Seen(Signal.ASKS_START, sent)), sent).channel)
        assertEquals(ClientProfile.Channel.PHONE, FollowUpStrategy.plan(facts(none, Seen(Signal.NO_ANSWER, sent)), sent.plusDays(3)).channel)
        assertTrue(FollowUpStrategy.plan(facts(none, Seen(Signal.WAITS_MONEY, sent)), sent.plusDays(2)).headline.startsWith("Aspetta"))
    }

    @Test fun noGoodbyeToWhoJustSpokeAndNoFalseValidity() {
        val day = sent.plusDays(30)
        assertEquals(FollowUpStrategy.Step.SECOND, FollowUpStrategy.plan(facts(none, Seen(Signal.TALKS_AT_HOME, day.minusDays(1))), day).step)
        val expired = FollowUpStrategy.plan(facts(until = sent.plusDays(20)), day)
        assertEquals(FollowUpStrategy.Step.CLOSING, expired.step)
        assertFalse(expired.message, expired.message.contains("resta valido"))
        assertTrue(FollowUpStrategy.plan(facts(until = sent.plusDays(30)), sent.plusDays(22)).message.contains("resta valido fino al"))
    }

    @Test fun aiCannotAddPressure() {
        val plan = FollowUpStrategy.plan(facts(), sent.plusDays(4))
        assertFalse(FollowUpStrategy.acceptAi("Buongiorno Laura, se conferma entro domani le faccio uno sconto. Milan", plan))
        assertTrue(FollowUpStrategy.acceptAi("Buongiorno Laura, ha guardato il preventivo del bagno? C'è qualcosa che non la convince? Milan", plan))
    }

    @Test fun titlesReadLikeSpeech() {
        assertEquals("la ristrutturazione bagno", FollowUpStrategy.workPhrase("Ristrutturazione bagno"))
        assertEquals("il bagno completo", FollowUpStrategy.workPhrase("Bagno completo"))
        assertEquals("l'impermeabilizzazione terrazza", FollowUpStrategy.workPhrase("Impermeabilizzazione terrazza"))
        assertEquals("la posa SPC", FollowUpStrategy.workPhrase("Posa SPC"))
        assertEquals("«SPC salotto»", FollowUpStrategy.workPhrase("SPC salotto"))
        assertEquals("i lavori", FollowUpStrategy.workPhrase(" "))
    }

    @Test fun everyDoubtHasThreeReadyAnswers() {
        Doubt.values().forEach { assertEquals(3, ClientReading.replies(it).distinct().size); assertTrue(ClientReading.avoid(it).isNotBlank()) }
    }
}
