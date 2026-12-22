package it.edilmilan.ge360.core.common

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientCheckInTest {
    private val r = ClientMind.Reaction.values().associateBy { it.name }

    @Test fun questionsFollowTheStage() {
        assertEquals(ClientCheckIn.Contact.SURVEY, ClientCheckIn.contacts(false).first())
        assertEquals(ClientCheckIn.Contact.SITE, ClientCheckIn.contacts(true).first())
        assertFalse(ClientMind.Reaction.CONTESTS in ClientCheckIn.reactions(false))
        assertTrue(ClientMind.Reaction.CONTESTS in ClientCheckIn.reactions(true))
        assertTrue(ClientCheckIn.reactions(true).none { it in ClientMind.Reaction.IMPRESSIONS })
    }

    @Test fun oneColdDayIsNotATenseClient() {
        val cold = r.getValue("COLDER")
        assertEquals(ClientMind.Mood.CALM, ClientMind.mood(listOf(cold)))
        assertEquals(ClientMind.Mood.TENSE, ClientMind.mood(listOf(cold, cold)))
        assertEquals(ClientMind.Mood.CALM, ClientMind.mood(listOf(cold, cold, ClientMind.Reaction.USUAL)))
    }

    @Test fun aFactCountsMoreThanTheImpression() {
        val saved = ClientCheckIn.ordered(ClientMind.Reaction.USUAL, setOf(ClientMind.Reaction.CONTESTS, ClientMind.Reaction.ASKS_TIMES))
        assertEquals(listOf(ClientMind.Reaction.USUAL, ClientMind.Reaction.ASKS_TIMES, ClientMind.Reaction.CONTESTS), saved)
        assertEquals(ClientMind.Mood.TENSE, ClientMind.mood(saved))
    }

    @Test fun dueDatesAreAlwaysAhead() {
        val morning = ClientCheckIn.dueOptions(LocalDateTime.of(2026, 12, 22, 10, 0))
        assertEquals("Entro stasera", morning.first().label)
        val late = LocalDateTime.of(2026, 12, 22, 17, 30)
        assertEquals("Domani", ClientCheckIn.dueOptions(late).first().label)
        assertTrue(ClientCheckIn.dueOptions(late).all { it.at.isAfter(late) })
    }

    @Test fun oggiAsksOnlyAboutMeetingsJustFinished() {
        val hour = 3_600_000L
        val now = 1_000 * hour
        fun meeting(id: String, client: String, hoursAgo: Long, title: String = "Sopralluogo") =
            ClientCheckIn.Meeting(id, client, title, now - (hoursAgo + 1) * hour, now - hoursAgo * hour)
        val rows = listOf(meeting("a", "anna", 1), meeting("b", "luca", 5), meeting("c", "marco", -1), meeting("d", "old", 100),
            meeting("e", "ida", 1, "Inizio cantiere C1"), meeting("f", "", 1), meeting("g", "anna", 9), meeting("h", "ugo", 2))
        assertEquals(listOf("a", "b"), ClientCheckIn.toLog(rows, mapOf("luca" to now - 7 * hour), setOf("h"), now).map { it.id })
        assertEquals(listOf("b"), ClientCheckIn.toLog(rows, mapOf("anna" to now), setOf("h"), now).map { it.id })
    }

    @Test fun emptyPromiseIsNotAPromise() {
        assertEquals("", ClientCheckIn.promiseText(ClientCheckIn.Promise.OTHER, "  "))
        assertEquals("", ClientCheckIn.promiseText(ClientCheckIn.Promise.NONE, "x"))
        assertEquals("Promesso a Anna: richiamare", ClientCheckIn.taskTitle("Anna", ClientCheckIn.promiseText(ClientCheckIn.Promise.CALL, "")))
    }

    @Test fun aTapWithoutANoteStillLeavesAReadableLine() {
        assertEquals("Normale · Chiede dei tempi", ClientCheckIn.description(ClientCheckIn.Contact.CALL,
            listOf(ClientMind.Reaction.USUAL, ClientMind.Reaction.ASKS_TIMES), " "))
        assertEquals("Telefonata", ClientCheckIn.description(ClientCheckIn.Contact.CALL, emptyList(), ""))
    }
}
