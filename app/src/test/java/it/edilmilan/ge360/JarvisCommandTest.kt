package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.JarvisOperationalCommand
import it.edilmilan.ge360.core.common.JarvisOperationalCommand.*
import org.junit.Assert.*
import org.junit.Test

class JarvisCommandTest {
    @Test fun queriesAndDraftsAreRepeatable() {
        val commands = mapOf("piano di domani" to Show(Section.TOMORROW),
            "arretrati" to Show(Section.OVERDUE), "assegnazioni di oggi" to Show(Section.TODAY),
            "trasporto materiali" to Transport, "proposta di rinvio" to Show(Section.POSTPONE))
        repeat(2) { commands.forEach { (text, expected) -> assertEquals(expected, JarvisOperationalCommand.parse(text)) } }
    }

    @Test fun ambiguityNeverProducesAnAction() {
        for (input in listOf("trasporto materiali al cantiere Rossi", "trasporto il 03/04",
            "preventivo a corpo da 2 euro e 3 euro", "preventivo a corpo da 3.50,00 euro",
            "preventivo a corpo da 3.500 euro", "preventivo a corpo da 10 euro al metro",
            "preventivo a corpo da -50 euro", "preventivo a corpo da molti euro", "preventivo a corpo", "rinvia tutto")) {
            assertTrue(input, JarvisOperationalCommand.parse(input) is Clarify)
        }
    }
}
