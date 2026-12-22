package it.edilmilan.ge360

import it.edilmilan.ge360.SiteDayPlanner.Kind
import org.junit.Assert.*
import org.junit.Test

class NeedsTextTest {
    private fun names(text: String) = NeedsText.parse(text).map { it.name }
    private fun row(text: String) = NeedsText.parse(text).single().let { Triple(it.name, it.quantity, it.unit) }

    @Test fun writtenAsItComes() {
        val expected = listOf("Colla", "Metro", "Cacciavite")
        listOf("mi serve colla metro cacciavite per quel cantiere", "colla, metro, cacciavite", "Colla\nmetro\ncacciavite",
            "servono: colla metro e cacciavite", "colla; metro + cacciavite.").forEach { assertEquals(it, expected, names(it)) }
    }

    @Test fun toolsAreCarriedMaterialsAreBought() {
        assertEquals(listOf(true, false, false), NeedsText.parse("colla metro cacciavite").map { it.buy })
        assertTrue(NeedsText.parse("comprare metro").single().buy)
        assertFalse(NeedsText.parse("portare silicone").single().buy)
        assertTrue(NeedsText.parse("qualcosa di strano").single().buy)
        assertEquals(Kind.TOOL, NeedsText.parse("Montagnola", mapOf("montagnola" to Kind.TOOL)).single().kind)
    }

    @Test fun descriptionsStayTogether() {
        assertEquals(listOf("Colla per piastrelle", "Cacciavite a stella", "Livella lunga"), names("colla per piastrelle cacciavite a stella livella lunga"))
        assertEquals(listOf("Punta trapano da 8", "Disco flex", "Metro"), names("punta trapano da 8 disco flex metro"))
        assertEquals(listOf("Tasselli da 8", "Viti 4x40"), names("tasselli da 8, viti 4x40"))
        assertEquals(listOf("Secchio per malta"), names("secchio per malta"))
    }

    @Test fun quantities() {
        assertEquals(Triple("Colla", 2.0, "sacchi"), row("2 sacchi di colla"))
        assertEquals(Triple("Colla", 3.0, "sacchi"), row("colla 3 sacchi"))
        assertEquals(Triple("Stucco", 2.5, "kg"), row("stucco 2,5 kg"))
        assertEquals(Triple("Corrugato", 5.0, "m"), row("5 metri corrugato"))
        assertEquals(Triple("Cacciaviti", 3.0, "pz"), row("3 cacciaviti"))
        assertEquals(Triple("Silicone", 2.0, "pz"), row("silicone x2"))
        assertEquals(listOf("Colla", "Silicone", "Metro"), names("2 sacchi colla 3 silicone metro"))
    }

    @Test fun nothingUsefulMeansNothing() {
        listOf("", "  ", "mi serve", ", ,", "3").forEach { assertTrue(it, NeedsText.parse(it).isEmpty()) }
        assertEquals(listOf("Metro"), names("metro, Metro"))
        // La porta e' una cosa, non un ordine.
        assertEquals(listOf("Porta scorrevole"), names("porta scorrevole"))
    }
}
