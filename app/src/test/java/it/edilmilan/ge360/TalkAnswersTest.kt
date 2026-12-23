package it.edilmilan.ge360

import it.edilmilan.ge360.TalkAnswers.Question.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class TalkAnswersTest {
    private val today = LocalDate.of(2026, 12, 23)

    @Test fun spokenQuestionsAreAnsweredHere() {
        mapOf("cosa devo fare oggi" to TODAY, "Oggi cosa devo fare?" to TODAY, "Jarvis che lavori ho oggi" to TODAY,
            "programma di domani" to TOMORROW, "dimmi gli impegni di domani" to TOMORROW, "e domani dove devo andare" to TOMORROW,
            "che scadenze ho" to DEADLINES, "quando scade il DURC" to DEADLINES, "leggimi le scadenze" to DEADLINES,
            "chi devo richiamare" to CLIENTS, "quali clienti devo seguire" to CLIENTS)
            .forEach { (text, expected) -> assertEquals(text, expected, TalkAnswers.question(text)) }
    }

    @Test fun ordersAndUnclearPhrasesGoToTheServer() {
        listOf("ricordami domani di comprare la colla", "devo chiamare il cliente Rossi", "domani devo andare in via Rossi",
            "che tempo fa domani", "cosa ho fatto oggi", "quanto ho speso oggi", "cosa devo comprare oggi", "che cos'è il DURC",
            "quali preventivi scadono", "cosa devo fare dopodomani", "cosa faccio oggi e domani", "quale colla uso", "")
            .forEach { assertNull(it, TalkAnswers.question(it)) }
    }

    @Test fun theDayStartsFromWhatHasATime() {
        val at = today.atTime(8, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        val text = TalkAnswers.day("Oggi", listOf(TalkAnswers.Item("Posa piastrelle", "Bagno Rossi"), TalkAnswers.Item("Sopralluogo", at = at)), 1, false, ZoneOffset.UTC)
        assertEquals("Oggi hai 2 cose.\n• Alle 8:30, Sopralluogo\n• Posa piastrelle, Bagno Rossi\nC'è anche una cosa rimasta indietro.", text)
        assertEquals("Domani non hai niente in programma.\nQualche dato non si legge: può mancare qualcosa.", TalkAnswers.day("Domani", emptyList(), 0, true))
        assertTrue(TalkAnswers.day("Oggi", List(10) { TalkAnswers.Item("A$it") }, 0, false).endsWith("E altre 2."))
    }

    @Test fun deadlinesSayWhenTheyAreACopy() {
        val data = Obligations.parse(JSONObject("""{"todo":[],"deadlines":[
            {"id":"a","title":"F24 IVA","date":"2027-01-10","daysLeft":18,"state":"due"},
            {"id":"b","title":"Lontana","date":"2027-03-16","daysLeft":83,"state":"due"},
            {"id":"c","title":"INPS","date":"2026-12-20","daysLeft":-3,"state":"late"}],
            "documents":[{"kind":"durc","title":"DURC","expiresOn":"2026-12-30","daysLeft":7,"state":"expiring"},{"kind":"x","title":"Visita medica","expiresOn":null,"daysLeft":null,"state":"missing"}]}"""))
        val text = TalkAnswers.deadlines(data, LocalDate.of(2026, 12, 21))
        assertTrue(text, "In ritardo: INPS, era per il 20 dicembre" in text && "DURC: scade il 30 dicembre" in text && "F24 IVA, 10 gennaio" in text)
        assertTrue(text, "Lontana" !in text && "Non ancora registrati: Visita medica." in text && text.endsWith("sono i dati del 21 dicembre."))
        assertEquals("Nessuna scadenza nei prossimi 30 giorni.", TalkAnswers.deadlines(Obligations(emptyList(), emptyList(), emptyList()), null))
    }

    @Test fun reminderWithoutServerNeverGuessesADate() {
        assertEquals(TalkAnswers.Reminder("Comprare la colla domani", today.plusDays(1)), TalkAnswers.reminder("Jarvis ricordami di comprare la colla domani", today))
        assertEquals(TalkAnswers.Reminder("Chiamare Rossi dopodomani", today.plusDays(2)), TalkAnswers.reminder("ricordami di chiamare Rossi dopodomani", today))
        assertEquals(TalkAnswers.Reminder("Venerdì il DURC", null), TalkAnswers.reminder("ricordami venerdì il DURC", today))
        assertNull(TalkAnswers.reminder("cosa devo fare oggi", today))
        assertNull(TalkAnswers.reminder("ricordami", today))
    }

    @Test fun aloudIsShortAndWithoutMarks() {
        assertEquals("Clienti da seguire: Rossi: extra senza conferma. E un altro cliente.",
            TalkAnswers.aloud("Clienti da seguire:\n• Rossi: **extra** senza conferma\nE un altro cliente."))
        val long = TalkAnswers.aloud("Questa è una frase di prova. ".repeat(60))
        assertTrue(long.length <= 630 && long.endsWith("prova. Il resto è scritto qui."))
        assertTrue(TalkAnswers.aloud("a".repeat(2000)).length <= 630)
    }
}
