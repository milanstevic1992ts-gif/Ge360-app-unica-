package it.edilmilan.ge360.preventivi

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RoomLumpTest {
    private fun cap(code: String) = RoomLump.Work(code, StandardWorkCatalog.byCode(code)!!.title)
    private val kitchen = RoomLump.Spec(listOf(cap("CAP-09"), cap("CAP-14"), cap("CAP-02"), RoomLump.Work("", "Spostamento lampadario")))

    @Test fun manyWorksOnePriceWithSetupAndWasteByDefault() {
        val item = RoomLump.item(kitchen, "Cucina", 3500.0)
        val r = EstimateRecord(items = mutableListOf(item))
        recalculateEstimate(r)
        assertEquals(3500.0, r.finalTotal, 0.0)
        assertEquals(listOf("CAP-01", "CAP-02", "CAP-14", "CAP-09", "", "CAP-03"), RoomLump.voices(kitchen).map { it.code })
        assertTrue(item.description.contains("compresi l'allestimento del cantiere e lo smaltimento dei rifiuti."))
        assertEquals("Cucina · 4 lavori a corpo", RoomLump.listTitle(item))
        assertTrue(SimpleEstimatePricing.simpleEditable(item))
        assertTrue(SimpleEstimatePricing.pendingItems(r).isEmpty())
    }

    @Test fun servicesCanBeTurnedOffAndTheClientKnowsIt() {
        val off = kitchen.copy(setup = false, waste = false)
        assertTrue(RoomLump.voices(off).none { it.code in RoomLump.SWITCH_CODES })
        assertTrue(RoomLump.note(off).endsWith("Lo smaltimento dei rifiuti non è compreso."))
        assertFalse(RoomLump.description(off).contains(RoomLump.SETUP_TITLE))
        assertTrue(RoomLump.note(off.copy(waste = true)).contains("compreso lo smaltimento dei rifiuti."))
        assertTrue(RoomLump.note(off.copy(cleaning = true)).contains("compresa la pulizia finale."))
    }

    @Test fun missingPriceKeepsTheDraftAndReopeningKeepsEverything() {
        val draft = RoomLump.item(kitchen.copy(waste = false), "Cucina", null)
        assertTrue(SimpleEstimatePricing.isToDefine(draft))
        val back = RoomLump.decode(draft.internalNote)!!
        assertEquals(kitchen.copy(waste = false), back)
        val priced = RoomLump.item(back, "Soggiorno", 2000.0, draft)
        assertEquals(draft.ge360Id, priced.ge360Id)
        assertFalse(SimpleEstimatePricing.isToDefine(priced))
        assertEquals(1, priced.internalNote.lines().size)
    }

    @Test fun servicesPickedAsWorksBecomeSwitchesWithoutDuplicates() {
        val s = RoomLump.normalized(RoomLump.Spec(listOf(cap("CAP-03"), cap("CAP-42"), cap("CAP-09"), cap("CAP-09")), waste = false))
        assertEquals(listOf("CAP-09"), s.works.map { it.code })
        assertTrue(s.waste && s.cleaning)
        assertThrows(IllegalArgumentException::class.java) { RoomLump.item(RoomLump.Spec(listOf(cap("CAP-03"))), "Cucina", 10.0) }
    }

    @Test fun pdfReadsEveryWorkAsATitleWithItsNorms() {
        val all = RoomLump.Spec(StandardWorkCatalog.entries.filter { RoomLump.offerable(it.code) }.map { RoomLump.Work(it.code, it.title) }, cleaning = true)
        val item = RoomLump.item(all, "Cucina", 1.0)
        val parts = EstimateDescriptionParts.of(item)
        assertEquals(RoomLump.voices(all).mapIndexed { i, w -> "${i + 1}. ${w.title}" }, parts.lines.filter { it.heading }.map { it.text })
        assertTrue(parts.references.contains("D.Lgs. 152/2006"))
        assertEquals(1, Regex("UNI EN 13300").findAll(parts.references).count())
        assertTrue(EstimateNorms.keysFor(item).containsAll(setOf("piastrelle", "smaltimento", "cartongesso")))
        assertTrue(EstimateValueGuide.points(EstimateRecord(items = mutableListOf(item))).map { it.title }.contains("Pitturazione"))
    }

    @Test fun sameWorksInTwoRoomsAreDescribedOnce() {
        val r = EstimateRecord(items = mutableListOf(RoomLump.item(kitchen, "Cucina", 1000.0), RoomLump.item(kitchen, "Camera", 900.0)))
        val chapters = EstimateChapters.of(r)
        assertEquals(listOf("Cucina", "Camera"), chapters.map { it.title })
        assertEquals(1, chapters[1].works.single().sameAs)
        val copy = EstimateCart.duplicate(r.items[0], emptySet(), false)!!
        assertNotEquals(r.items[0].ge360Id, copy.ge360Id)
        assertNotNull(RoomLump.decode(copy.internalNote))
    }

    @Test fun surveyGivesOneLineAndKeepsThePlanLink() {
        val refs = listOf(
            SurveySurfaceRef("plan-1", "r1", "Cucina", SurveyEstimateContract.SURFACE_FLOOR, quantity = 12.0, unit = "m²"),
            SurveySurfaceRef("plan-1", "r1", "Cucina", SurveyEstimateContract.SURFACE_WALLS, quantity = 30.0, unit = "m²"))
        for (price in listOf(4000.0, null)) {
            val line = SurveyEstimateLine.listFromJson(SurveyEstimateLine.listToJson(listOf(SurveyLineBuilder.buildLump(refs, kitchen, price)))).single()
            assertTrue(line.valid())
            val item = line.toEstimateItem()
            assertEquals(line.id, item.ge360Id)
            assertEquals("Cucina", item.room)
            assertEquals(price == null, SimpleEstimatePricing.isToDefine(item))
            assertEquals(setOf("plan-1"), SurveyEstimateLinks.planIdsOfItem(item))
            // Ogni lavoro ha i m² delle sue superfici: demolizione 42, piastrelle 42, pittura solo pareti.
            assertEquals(mapOf("CAP-02" to 42.0, "CAP-14" to 42.0, "CAP-09" to 30.0),
                RoomLump.parts(item).map { it.priceListCode }.zip(RoomLump.areas(item)).toMap().filterKeys { it in setOf("CAP-02", "CAP-14", "CAP-09") })
            assertTrue(RoomLump.areas(RoomLump.item(kitchen, "Cucina", 1.0)).all { it == 0.0 })
            assertEquals(listOf("Cucina"), MultiWorkCart.presentIn(listOf(item), "CAP-09"))
            assertTrue(MultiWorkCart.presentIn(listOf(item), "CAP-13").isEmpty())
            // Cambiando i lavori il rilievo resta collegato.
            val edited = RoomLump.item(kitchen.copy(waste = false), "Cucina", 4200.0, item)
            assertEquals(setOf("plan-1"), SurveyEstimateLinks.planIdsOfItem(edited))
        }
    }
}
