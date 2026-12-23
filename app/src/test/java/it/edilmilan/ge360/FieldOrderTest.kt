package it.edilmilan.ge360

import it.edilmilan.ge360.FieldOrder.Action.*
import it.edilmilan.ge360.FieldOrder.Shelf.*
import it.edilmilan.ge360.FieldOrder.Site
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** Nomi e vie inventati. */
class FieldOrderTest {
    private val today = LocalDate.of(2026, 12, 23)
    private val roma = Site("r", "Bagno Finti", listOf("Bagno Finti", "Via Roma 12", "Marco Finti", "C01"))
    private val giulia = Site("g", "Via Giulia 5", listOf("Via Giulia 5", "Anna Prova", "C02"))
    private val pagano = Site("p", "Cucina Kovacic", listOf("Cucina Kovacic", "Via Giuseppe Pagano 8", "C03"))
    private val sites = listOf(roma, giulia, pagano)
    private val known = mapOf("martello demolitore" to SiteDayPlanner.Kind.TOOL, "colla piastrelle" to SiteDayPlanner.Kind.MATERIAL)
    private fun all(text: String, from: List<Site> = sites) = FieldOrder.parse(text, from, known, today)
    private fun one(text: String) = all(text).also { assertEquals(text, 1, it.size) }.single()
    private fun names(text: String) = one(text).needs.map { it.name }

    @Test fun saidInAHurryIsStillTheSameOrder() {
        listOf("cantiere via Roma portare il martello demolitore", "via Roma martello demolitore", "porta il martello demolitore in via Roma",
            "ricordami di portare il martello demolitore al cantiere di via Roma", "Jarvis in via Roma mi serve il martello demolitore",
            "cantiere Roma, portare martello demolitor", "devo portare il martello demolitore da Finti", "via Roma 12 prendere martello demolitore",
            "aggiungi martello demolitore cantiere via roma", "portare martello demolitore via Roma domani").forEach { text ->
            val order = one(text)
            assertEquals(text, listOf(roma), order.sites)
            assertEquals(text, ADD, order.action)
            assertEquals(text, listOf("Martello demolitore"), order.needs.map { it.name })
            assertFalse(text, order.needs.single().buy)
        }
    }

    @Test fun namesWrittenWrongByTheDictation() {
        listOf("cantiere Covacich portare scala", "cantiere kovacic portare scala", "via Pagani portare scala", "portare la scala in via Paggano").forEach {
            assertEquals(it, listOf(pagano), one(it).sites)
        }
        assertEquals(listOf(giulia), one("via Giulia portare scala").sites)
        // Corto e diverso: non si indovina.
        one("via Rosa portare scala").let { assertTrue(it.sites.isEmpty() && it.siteUnknown) }
    }

    @Test fun twoStreetsWithTheSameNameAreAsked() {
        val other = Site("r2", "Terrazza", listOf("Terrazza", "Via Roma 40"))
        assertEquals(listOf(roma, other), all("via Roma portare scala", sites + other).single().sites)
        assertEquals(listOf(other), all("via Roma 40 portare scala", sites + other).single().sites)
    }

    @Test fun shoppingAndQuantities() {
        one("via Giulia comprare tre sacchi di colla e due siliconi").let { order ->
            assertEquals(BUY, order.shelf)
            assertEquals(listOf(Triple("Colla", 3.0, "sacchi"), Triple("Siliconi", 2.0, "pz")), order.needs.map { Triple(it.name, it.quantity, it.unit) })
            assertTrue(order.needs.all { it.buy })
        }
        assertEquals(BUY, one("in via Giulia è finita la colla").shelf)
        assertEquals(BUY, one("via Giulia manca silicone").shelf)
        assertEquals(listOf("Colla", "Metro", "Cacciavite"), names("via Giulia servono colla metro e cacciavite"))
        assertEquals(listOf("Flex", "Laser"), names("aggiungi la flex e il laser in via Giulia"))
        val two = all("via Roma portare martello demolitore e comprare la colla")
        assertEquals(listOf(BRING, BUY), two.map { it.shelf })
        assertTrue(two.all { it.sites == listOf(roma) })
    }

    @Test fun twoSitesInOneBreath() {
        for (text in listOf("domani in via Roma devo portare colla. devo comprare pittura per cantiere via Giulia",
            "domani in via Roma devo portare colla devo comprare pittura per cantiere via Giulia", "domani via Roma portare colla e via Giulia comprare pittura")) {
            val (first, second) = all(text).also { assertEquals(text, 2, it.size) }
            assertEquals(text, listOf(roma), first.sites); assertEquals(text, today.plusDays(1), first.due)
            assertEquals(text, listOf("Colla"), first.needs.map { it.name }); assertEquals(text, BRING, first.shelf)
            assertEquals(text, listOf(giulia), second.sites); assertNull(text, second.due)
            assertEquals(text, listOf("Pittura"), second.needs.map { it.name }); assertEquals(text, BUY, second.shelf)
        }
        val three = all("lunedì via Roma portare la scala, comprare colla e chiamare l'idraulico")
        assertEquals(listOf(BRING, BUY, TODO), three.map { it.shelf })
        assertTrue(three.all { it.sites == listOf(roma) && it.due == LocalDate.of(2026, 12, 28) })
        assertEquals("devo passare a prendere la colla per via Roma", listOf("Colla"), names("devo passare a prendere la colla per via Roma"))
    }

    @Test fun moreWaysOfSayingIt() {
        val venti = Site("v", "Viale XX Settembre 30", listOf("Viale XX Settembre 30", "Cucina Hrovatin"))
        fun many(text: String) = all(text, sites + venti).also { assertEquals(text, 1, it.size) }.single()
        listOf("viale venti settembre portare il laser", "viale XX Settembre portare il laser", "portare il laser per orovatin").forEach {
            assertEquals(it, listOf(venti), many(it).sites); assertEquals(it, listOf("Laser"), many(it).needs.map { n -> n.name })
        }
        assertEquals(listOf("Tagliapiastrelle", "Secchi"), names("domani mattina in via Giulia mi porto il tagliapiastrelle e due secchi"))
        assertEquals(ADD, one("ricordati che domani devo portare la scala in via Roma").action)
        assertEquals(Triple("Viti", 1.0, "scatole"), one("via Roma serve una scatola di viti").needs.single().let { Triple(it.name, it.quantity, it.unit) })
        assertEquals(listOf("Silicone"), names("mi devi ricordare di prendere il silicone per via Roma"))
        assertEquals(listOf("Scala"), names("non dimenticare la scala per via Roma"))
        assertEquals("Cambiare il sifone", one("prendi nota via Roma cambiare il sifone").title)
        assertEquals(listOf("Barattoli di smalto"), names("comprare tre barattoli di smalto per via Roma e portarli domani"))
        assertEquals(listOf(REMOVE, ADD), all("cantiere via Roma cancella la scala e aggiungi il trabattello").map { it.action })
        assertEquals("colla", one("la colla in via Roma l'ho comprata").words)
        assertEquals("Portare via le macerie", one("via Roma portare via le macerie").title)
        assertEquals("Chiudere le tracce", one("segna che in via Roma bisogna chiudere le tracce").title)
        assertEquals("Chiama l'elettricista", one("domani chiama l'elettricista per via Giulia").title)
        assertEquals(listOf("Martello demolitore", "Mazzetta"), names("portare il demolitore e la mazzetta a Finti"))
        assertTrue(all("devo andare in via Roma domani alle 8").isEmpty())
        assertTrue(all("domani via Roma colla domani via Giulia pittura").isEmpty())
        val three = all("Jarvis domani in via Roma devo portare colla poi devo comprare pittura per il cantiere di via Giulia e chiamare l'idraulico")
        assertEquals(listOf("r" to BRING, "g" to BUY, "g" to TODO), three.map { it.sites.single().id to it.shelf })
    }

    @Test fun removingAndDone() {
        for (text in listOf("togli il martello demolitore da via Roma", "cancella martello demolitore cantiere via Roma", "via Roma il martello demolitore non serve più",
            "via Roma non portare il martello demolitore")) one(text).let {
            assertEquals(text, REMOVE, it.action); assertEquals(text, listOf(roma), it.sites); assertTrue(text, "demolitore" in it.words)
        }
        assertTrue(one("togli il demolitore").sites.isEmpty())
        assertTrue(one("togli tutto da via Roma").everything)
        assertEquals(DONE, one("ho portato il martello demolitore in via Roma").action)
        assertEquals(DONE, one("via Roma colla comprata").action)
        assertTrue(all("non ho portato la scala in via Roma").isEmpty())
    }

    @Test fun thingsToDo() {
        one("via Roma chiamare l'idraulico domani").let {
            assertEquals(TODO, it.shelf); assertEquals("Chiamare l'idraulico", it.title); assertEquals(today.plusDays(1), it.due)
        }
        one("cantiere via Giulia da fare controllare le misure venerdì").let {
            assertEquals("Controllare le misure", it.title); assertEquals(LocalDate.of(2026, 12, 25), it.due); assertEquals(listOf(giulia), it.sites)
        }
        one("ricordami di chiamare Marco").let { assertTrue(it.sites.isEmpty() && !it.siteUnknown); assertEquals("Chiamare Marco", it.title) }
    }

    @Test fun lists() {
        one("cosa devo portare in via Roma").let { assertEquals(SHOW, it.action); assertEquals(BRING, it.shelf); assertEquals(listOf(roma), it.sites) }
        one("cosa manca in via Giulia").let { assertEquals(SHOW, it.action); assertEquals(BUY, it.shelf) }
        assertEquals(BUY, one("cosa devo comprare").shelf)
        assertEquals(TODO, one("cosa c'è da fare in via Roma").shelf)
        assertTrue(all("cosa devo fare oggi").isEmpty())
    }

    @Test fun theRestIsForUltron() {
        listOf("ultron portare scala in via Roma", "quanto ho speso in via Roma", "il cliente di via Roma è arrabbiato", "come va la settimana", "ciao", "",
            "scrivi un messaggio a Finti che arrivo tardi", "perché via Roma è in ritardo", "preparami il preventivo per il bagno").forEach {
            assertTrue(it + " → " + all(it), all(it).isEmpty())
        }
    }

    @Test fun theRightLineInTheList() {
        val rows = listOf("Martello demolitore", "Colla piastrelle", "Colla vinilica", "Scala")
        assertEquals(listOf("Martello demolitore"), FieldOrder.pick("il demolitore", rows) { it })
        assertEquals(listOf("Colla piastrelle"), FieldOrder.pick("colla per piastrelle", rows) { it })
        assertEquals(listOf("Colla piastrelle", "Colla vinilica"), FieldOrder.pick("la colla", rows) { it })
        assertTrue(FieldOrder.pick("laser", rows) { it }.isEmpty())
    }
}
