package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateChaptersTest {
    private fun cap(code: String, room: String, section: String = "Resto della casa") =
        StandardWorkCatalog.byCode(code)!!.toEstimateItem().apply { this.room = room; this.section = section }
    private fun record(title: String, vararg items: EstimateItem) = EstimateRecord(title = title, items = items.toMutableList())

    @Test fun apartmentHasOneChapterPerRoom() {
        val r = record("Ristrutturazione completa appartamento", cap("CAP-01", ""), cap("CAP-09", "Soggiorno", "Camera"),
            cap("CAP-13", "soggiorno", "Camera"), cap("CAP-09", "Camera matrimoniale", "Camera"),
            cap("CAP-07", "Cucina, Bagno"), cap("CAP-08", "A, B, C"), cap("CAP-42", ""))
        val chapters = EstimateChapters.of(r)
        assertEquals(listOf("Lavori generali", "Soggiorno", "Camera matrimoniale", "Cucina e Bagno", "Più ambienti"), chapters.map { it.title })
        assertEquals((1..7).toList(), chapters.flatMap { it.works }.map { it.number })
        assertTrue(chapters.last().works.single().title.endsWith("A, B, C"))
        assertTrue(EstimateChapters.isWholeHome(r))
        assertTrue(EstimateValueGuide.coverLine(r).contains("casa"))
    }

    @Test fun repeatedWorkRefersToTheFirst() {
        val works = EstimateChapters.of(record("Pitture", cap("CAP-09", "Soggiorno"), cap("CAP-09", "Cucina"), cap("CAP-07", "Cucina"))).flatMap { it.works }
        assertEquals(listOf(null, 1, null), works.map { it.sameAs })
        val changed = cap("CAP-09", "Cucina").apply { description = "Testo diverso. ".repeat(20) }
        assertTrue(EstimateChapters.of(record("Pitture", cap("CAP-09", "Soggiorno"), changed)).flatMap { it.works }.all { it.sameAs == null })
    }

    @Test fun simpleJobsAndSectionsWithoutRooms() {
        assertEquals(listOf("Lavorazioni"), EstimateChapters.of(record("Pittura", EstimateItem(name = "Pitturazione"))).map { it.title })
        assertEquals(listOf("Cucina"), EstimateChapters.of(record("Cucina", cap("CAP-35", "", "Cucina"))).map { it.title })
        val hidden = EstimateItem(name = "Extra", optional = true)
        assertTrue(EstimateChapters.of(record("Vuoto", hidden)).isEmpty())
    }

    @Test fun outdoorAndCommercialJobsUseTheirWords() {
        val terrace = record("Rifacimento della terrazza", *TerraceTemplate.items(
            TerraceTemplate.Options(walls = TerraceTemplate.Walls.ARMED), emptyMap(), emptyMap()).toTypedArray())
        assertTrue(EstimateValueGuide.coverLine(terrace).contains("tenuta"))
        assertFalse("13300" in EstimateValueGuide.summary(terrace))
        val facade = record("Facciata condominio", EstimateItem(name = "Pittura esterna facciata"))
        assertTrue(EstimateValueGuide.coverLine(facade).contains("esterno"))
        assertTrue(EstimateValueGuide.closingTitle(facade).contains("progetto"))
        assertEquals("pitturazione_esterna", EstimateNorms.forItem(facade.items.first())?.key)
        assertTrue(EstimateValueGuide.closingTitle(terrace).contains("casa"))
    }

    @Test fun decorativeFinishesAreRecognized() {
        for (job in listOf("Marmorino", "Tadelakt in doccia", "Spatolato", "Finitura metallica", "Foglia oro")) {
            assertEquals(job, "Finiture decorative", EstimateValueGuide.classify(EstimateItem(name = job))?.title)
            assertEquals(job, "decorative", EstimateNorms.forItem(EstimateItem(name = job))?.key)
        }
    }

    @Test fun descriptionsNeverDescribeAnotherWork() {
        for (job in listOf("Realizzazione parete divisoria", "Lamatura parquet", "Fornitura piastrelle", "Sostituzione laminato"))
            assertEquals(job, "", WorkDescriptions.long("", job))
        assertTrue(WorkDescriptions.long("", "Pittura esterna").contains("1062-1"))
        assertTrue(WorkDescriptions.long("", "Rasatura con rete").contains("rete"))
    }
}
