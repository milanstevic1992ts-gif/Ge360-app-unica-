package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimateMessageTest {
    @Test fun warmMessageUsesFirstNameTitleAndTotal() {
        val text = EstimateMessage.text(EstimateMessage.Tone.WARM, "Laura Bianchi", "Bagno completo", 8450.0)
        assertTrue(text, text.startsWith("Buongiorno Laura, come promesso le invio il preventivo per bagno completo."))
        assertTrue(text, text.contains("8.450"))
        assertFalse(text, text.contains(",00"))
    }

    @Test fun formalMessageUsesFullName() {
        val text = EstimateMessage.text(EstimateMessage.Tone.FORMAL, "Laura Bianchi", "Bagno completo", 8450.5)
        assertTrue(text, text.startsWith("Gentile Laura Bianchi,"))
        assertTrue(text, text.contains("8.450,50"))
    }

    @Test fun missingDataNeverLeavesHoles() {
        val text = EstimateMessage.text(EstimateMessage.Tone.SHORT, "", "", 0.0)
        assertEquals("Buongiorno, ecco il preventivo per i lavori. Fammi sapere!\nMilan", text)
    }
}
