package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.preventivi.TerraceTemplate.Measure
import it.edilmilan.ge360.preventivi.TerraceTemplate.Options
import it.edilmilan.ge360.preventivi.TerraceTemplate.Path
import it.edilmilan.ge360.preventivi.TerraceTemplate.Walls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerraceTemplateTest {
    private fun keys(o: Options) = TerraceTemplate.voices(o).map { it.key }

    @Test fun demolitionRebuildsScreedAndMembraneWithoutNanoflex() {
        assertEquals(listOf("S1", "A1", "A2", "A3", "A4", "C2", "C3", "C4", "S2", "S3"), keys(Options(Path.DEMOLISH)))
    }

    @Test fun overlayPreparesOldTilesAndUsesNanoflex() {
        assertEquals(listOf("S1", "B1", "B2", "B3", "B4", "C1", "C2", "C3", "C4", "S2", "S3"), keys(Options(Path.OVERLAY)))
        assertTrue(TerraceTemplate.description(Options(Path.OVERLAY)).contains("Nanoflex"))
        assertFalse(TerraceTemplate.description(Options(Path.DEMOLISH)).contains("Nanoflex"))
        val text = TerraceTemplate.description(Options(Path.DEMOLISH, Walls.ARMED))
        assertTrue(text.contains("1. Allestimento del cantiere"))
        assertTrue(text.indexOf("PAVIMENTO") < text.indexOf("PARETI") && text.indexOf("PARETI") < text.indexOf("SMALTIMENTI"))
        assertTrue(text.contains("13. Smaltimento dei rifiuti delle lavorazioni"))
    }

    @Test fun wallsAreNormalOrArmedThenPrimerAndPaint() {
        assertEquals(listOf("D1", "D3", "D4"), keys(Options(walls = Walls.NORMAL)).dropLast(2).takeLast(3))
        val armed = keys(Options(walls = Walls.ARMED))
        assertEquals(listOf("D2", "D3", "D4"), armed.dropLast(2).takeLast(3))
        assertFalse("D1" in armed)
    }

    @Test fun eachVoiceIsSeparateWithItsMeasureAndPrice() {
        val r = EstimateRecord(items = mutableListOf(EstimateItem(ge360Id = "altro", name = "Voce mia", unitPrice = 50.0, priceMode = "body", unit = "corpo")))
        TerraceTemplate.apply(r, Options(Path.DEMOLISH, Walls.NORMAL),
            mapOf(Measure.FLOOR to 20.0, Measure.SKIRTING to 15.0, Measure.WALLS to 30.0),
            mapOf("A1" to 10.0, "C4" to 8.0, "D4" to 6.0, "S1" to 300.0), skip = setOf("D3", "S3"),
            extras = listOf(TerraceTemplate.Extra("", "Sostituzione scarico", "Nuovo scarico a pavimento.", "corpo", 0.0, 150.0)))
        val t = r.items.filter(TerraceTemplate::isTemplateItem)
        assertEquals(12, t.size)
        assertEquals(1.0, t.first { it.priceListCode == "TERRAZZA-S1" }.quantity, 0.0)
        assertEquals("Sostituzione scarico", TerraceTemplate.extrasOf(r.items).single().title)
        assertEquals("m", t.first { it.priceListCode == "TERRAZZA-C4" }.unit)
        assertEquals(15.0, t.first { it.priceListCode == "TERRAZZA-C4" }.quantity, 0.0)
        assertFalse(t.any { it.priceListCode == "TERRAZZA-D3" })
        assertEquals(50.0 + 200.0 + 120.0 + 180.0 + 300.0 + 150.0, recalculateEstimate(r).finalTotal, 0.001)
    }

    @Test fun reopeningKeepsChoicesAndIds() {
        val r = EstimateRecord()
        TerraceTemplate.apply(r, Options(Path.OVERLAY, Walls.ARMED), mapOf(Measure.FLOOR to 10.0), emptyMap())
        val id = r.items.first { it.priceListCode == "TERRAZZA-C2" }.ge360Id
        assertEquals(Options(Path.OVERLAY, Walls.ARMED), TerraceTemplate.decode(r.items))
        TerraceTemplate.apply(r, Options(Path.DEMOLISH), mapOf(Measure.FLOOR to 12.0), emptyMap())
        assertEquals(id, r.items.first { it.priceListCode == "TERRAZZA-C2" }.ge360Id)
        assertFalse(r.items.any { it.priceListCode == "TERRAZZA-B1" || it.priceListCode == "TERRAZZA-D2" })
        assertEquals(Options(Path.DEMOLISH), TerraceTemplate.decode(r.items))
    }
}
