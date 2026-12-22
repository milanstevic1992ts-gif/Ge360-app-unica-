package it.edilmilan.ge360.core.common

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DealBoardTest {
    private val today = LocalDate.of(2026, 12, 22)
    private fun deal(id: String, heat: ClientReading.Heat, due: LocalDate? = today, total: Double = 1000.0,
                     client: String = "c", signal: String = "", channel: ClientProfile.Channel = ClientProfile.Channel.WHATSAPP) =
        DealBoard.Deal(id, client, "N1", "Laura Bianchi", "Bagno", total, heat, signal, channel, due)

    @Test fun hottestFirstThenDateThenAmount() {
        val rows = listOf(deal("cold", ClientReading.Heat.COLD), deal("unknown", ClientReading.Heat.UNKNOWN),
            deal("warmWait", ClientReading.Heat.WARM, null), deal("warmLater", ClientReading.Heat.WARM, today.plusDays(3)),
            deal("warmSmall", ClientReading.Heat.WARM), deal("warmBig", ClientReading.Heat.WARM, total = 9000.0), deal("hot", ClientReading.Heat.HOT))
        assertEquals(listOf("hot", "warmBig", "warmSmall", "warmLater", "warmWait", "unknown", "cold"),
            DealBoard.order(rows).map { it.estimateGe360Id })
    }

    @Test fun rowSaysHeatFactAndMove() {
        assertEquals("Calda · Chiede quando si inizia · Chiama oggi", DealBoard.detail(
            deal("a", ClientReading.Heat.HOT, today.minusDays(2), signal = "Chiede quando si inizia", channel = ClientProfile.Channel.PHONE), today))
        assertEquals("Da capire · Scrivi domani", DealBoard.detail(deal("a", ClientReading.Heat.UNKNOWN, today.plusDays(1)), today))
        assertEquals("Tiepida · Aspetta la risposta", DealBoard.detail(deal("a", ClientReading.Heat.WARM, null), today))
    }

    @Test fun estimateWithoutClientIsNeverDueToday() {
        val row = deal("a", ClientReading.Heat.UNKNOWN, client = "")
        assertEquals("Da capire · Collega il cliente", DealBoard.detail(row, today))
        assertFalse(row.dueToday(today))
        assertTrue(deal("b", ClientReading.Heat.COLD, today.minusDays(1)).dueToday(today))
    }

    @Test fun agendaDecidesTheDay() {
        assertEquals(today.plusDays(3), DealBoard.nextOn(today.plusDays(3), true, today))
        assertNull(DealBoard.nextOn(null, true, today))
        assertEquals(today, DealBoard.nextOn(null, false, today))
    }

    @Test fun onlyFollowUpsMoveInTheDay() {
        val heat = mapOf("cold" to ClientReading.Heat.COLD, "hot" to ClientReading.Heat.HOT)
        assertEquals(listOf("hot", "spesa", "cold", "ddt"),
            DealBoard.hottestFirst(listOf("cold", "spesa", "hot", "ddt")) { heat[it] })
    }

    @Test fun doubtsBecomeCareOnSite() {
        assertEquals("", DealBoard.jobsiteCare(listOf(ClientReading.Signal.NO_ANSWER, ClientReading.Signal.COMPARES)))
        assertEquals("Attenzioni: concordare ogni extra prima di farlo; protezioni curate e avvisi puntuali sui tempi",
            DealBoard.jobsiteCare(listOf(ClientReading.Signal.TOO_EXPENSIVE, ClientReading.Signal.WORRIED, ClientReading.Signal.TOO_EXPENSIVE)))
    }
}
