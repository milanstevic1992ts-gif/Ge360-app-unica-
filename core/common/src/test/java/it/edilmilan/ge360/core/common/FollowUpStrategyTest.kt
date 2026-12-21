package it.edilmilan.ge360.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FollowUpStrategyTest {
    private val sent = LocalDate.of(2026, 1, 5) // lunedì
    private fun facts(profile: ClientProfile = ClientProfile(), cheaper: Pair<String, Double>? = null, total: Double = 8450.0) =
        FollowUpStrategy.Facts("Laura", "Laura Bianchi", "Bagno completo", "PRE-118", total, sent, profile, cheaper)

    @Test fun profileRoundTripsAndIgnoresGarbage() {
        val p = ClientProfile(ClientProfile.Decider.COUPLE, ClientProfile.Priority.PRICE, ClientProfile.Channel.WHATSAPP,
            ClientProfile.Pace.THINKS, ClientProfile.Budget.FROM_5_TO_10K)
        assertEquals(p, ClientProfile.decode(p.encode()))
        assertEquals(ClientProfile(), ClientProfile.decode("rubbish;priority=nope"))
        assertTrue(ClientProfile().isEmpty)
        assertEquals("Attento/a al prezzo · decide in coppia · ci pensa", p.summary())
    }

    @Test fun sequenceFollowsPaceAndSkipsWeekends() {
        assertEquals(listOf(LocalDate.of(2026, 1, 9), LocalDate.of(2026, 1, 15), LocalDate.of(2026, 1, 26)),
            FollowUpStrategy.sequence(sent, ClientProfile.Pace.THINKS).map { it.second })
        // 5 gen + 7 = lun 12; + 14 = lun 19; + 30 = mer 4 feb
        assertEquals(LocalDate.of(2026, 1, 12), FollowUpStrategy.sequence(sent, ClientProfile.Pace.SLOW).first().second)
        // 5 gen + 5 = sab 10 → lun 12
        assertEquals(LocalDate.of(2026, 1, 12), FollowUpStrategy.sequence(sent, ClientProfile.Pace.FAST)[1].second)
    }

    @Test fun priceFocusNeverInventsADiscount() {
        val profile = ClientProfile(priority = ClientProfile.Priority.PRICE)
        val plain = FollowUpStrategy.plan(facts(profile), LocalDate.of(2026, 1, 9))
        assertEquals(FollowUpStrategy.Step.FIRST, plain.step)
        assertTrue(plain.message, plain.message.contains("rivedere insieme le voci"))
        assertFalse(plain.message, plain.message.contains("in meno"))
        val withVariant = FollowUpStrategy.plan(facts(profile, "Rivestimento solo zona doccia" to 900.0), LocalDate.of(2026, 1, 9))
        assertTrue(withVariant.message, withVariant.message.contains("«Rivestimento solo zona doccia»"))
        assertTrue(withVariant.message, withVariant.message.contains("900"))
    }

    @Test fun overBudgetTurnsOnPriceFocus() {
        val profile = ClientProfile(budget = ClientProfile.Budget.UNDER_5K)
        val plan = FollowUpStrategy.plan(facts(profile), LocalDate.of(2026, 1, 9))
        assertTrue(plan.why, plan.why.contains("supera il budget"))
    }

    @Test fun secondStepIsAPhoneCallAndClosingIsGentle() {
        val second = FollowUpStrategy.plan(facts(), LocalDate.of(2026, 1, 16))
        assertEquals(FollowUpStrategy.Step.SECOND, second.step)
        assertEquals(ClientProfile.Channel.PHONE, second.channel)
        val closing = FollowUpStrategy.plan(facts(), LocalDate.of(2026, 1, 30))
        assertEquals(FollowUpStrategy.Step.CLOSING, closing.step)
        assertTrue(closing.message, closing.message.contains("resta valido"))
    }

    @Test fun aiTextIsRejectedWhenItCitesUnknownAmounts() {
        val plan = FollowUpStrategy.plan(facts(), LocalDate.of(2026, 1, 9))
        assertTrue(FollowUpStrategy.acceptAi("Buongiorno Laura, ha visto il preventivo da 8.450 €? A presto, Milan", plan))
        assertFalse(FollowUpStrategy.acceptAi("Buongiorno Laura, le faccio uno sconto: 7.900 € tutto compreso! Milan", plan))
        assertFalse(FollowUpStrategy.acceptAi("ok", plan))
    }
}
