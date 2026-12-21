package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test

class EstimateDescriptionPartsTest {
    private fun bathroom(o: BathroomTemplate.Options = BathroomTemplate.Options()) =
        BathroomTemplate.items(o, 4000.0, mapOf("IMPERM" to 350.0))

    @Test fun bathroomPhasesBecomeHeadings() {
        val o = BathroomTemplate.Options()
        val parts = EstimateDescriptionParts.of(bathroom(o).first())
        val headings = parts.lines.filter { it.heading }.map { it.text }
        assertEquals(BathroomTemplate.voices(o).mapIndexed { i, v -> "${i + 1}. ${v.first}" }, headings)
        assertFalse(parts.lines.last().heading)
    }

    @Test fun referencesAreSeparatedOnce() {
        val item = StandardWorkCatalog.byCode("CAP-14")!!.toEstimateItem()
        val parts = EstimateDescriptionParts.of(item)
        assertTrue("11493" in parts.references)
        assertTrue(parts.lines.none { "Riferimenti tecnici" in it.text })
    }

    @Test fun plainNumberedListsAndBulletsStayText() {
        val parts = EstimateDescriptionParts.parse("1. Prima\n2. Seconda\n• Terza\n- Quarta")
        assertTrue(parts.lines.none { it.heading })
        assertEquals(listOf("1. Prima", "2. Seconda", "Terza", "Quarta"), parts.lines.map { it.text })
    }

    @Test fun missingDescriptionUsesTheLongOne() {
        assertTrue(EstimateDescriptionParts.of(EstimateItem(name = "Smaltimento ruderi")).lines.isNotEmpty())
        assertTrue(EstimateDescriptionParts.of(EstimateItem(name = "Lavoro strano")).lines.isEmpty())
    }

    @Test fun bathroomHasNormsGuideAndCover() {
        val r = EstimateRecord(title = BathroomTemplate.TITLE, items = bathroom().toMutableList())
        assertTrue(EstimateValueGuide.coverLine(r).contains("bagno"))
        val titles = EstimateValueGuide.points(r).map { it.title }
        assertEquals("Zona doccia e bagno", titles.first())
        assertTrue("Posa e rivestimenti" in titles)
        assertFalse("Impermeabilizzazione" in titles)
        assertEquals(5, EstimateValueGuide.highlights(r).size)
        assertFalse("37/2008" in EstimateNorms.forItem(r.items.first())!!.text)
        val full = bathroom(BathroomTemplate.Options(plumbing = true, electrical = true)).first()
        assertTrue("37/2008" in EstimateNorms.forItem(full)!!.text)
        assertTrue("64-8" in EstimateNorms.forItem(full)!!.text)
    }

    @Test fun optionalBathroomWorksKeepTheirDescription() {
        val optional = bathroom().single { it.optional }
        assertTrue(EstimateDescriptionParts.of(optional).lines.single().text.contains("guaina liquida"))
    }
}
