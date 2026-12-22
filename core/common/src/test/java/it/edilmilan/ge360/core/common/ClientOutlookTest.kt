package it.edilmilan.ge360.core.common

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientOutlookTest {
    private val today = LocalDate.of(2027, 1, 12)
    private val job = ClientOutlook.Job("j", "Bagno", open = true, running = true, progress = 40,
        start = LocalDate.of(2027, 1, 4), end = LocalDate.of(2027, 1, 19))
    private fun seen(trait: ClientMind.Trait, times: Int = 2) = ClientMind.Seen(trait, times, "fatto")

    @Test fun nothingWrongMeansNoAlarm() =
        assertTrue(ClientOutlook.risks(today, ClientOutlook.Person(lastContact = today), job).isEmpty())

    @Test fun extraWithoutAnAnswerComesFirst() {
        val rows = ClientOutlook.risks(today, ClientOutlook.Person(mood = ClientMind.Mood.TENSE, lastContact = today),
            job.copy(extras = listOf(ClientOutlook.Extra("Nicchia", 28_000, today.minusDays(1)))))
        assertEquals(ClientOutlook.Level.HIGH, rows.first().level)
        assertTrue(rows.first().title.contains("Nicchia") && rows.first().title.contains("280"))
        assertEquals("Chiesto ieri", rows.first().because)
        assertEquals("Cliente teso", rows.last().title)
    }

    @Test fun delayNeedsNumbersNotFeelings() {
        fun titles(j: ClientOutlook.Job) = ClientOutlook.risks(today, ClientOutlook.Person(lastContact = today), j).map { it.title }
        assertEquals(listOf("Possibile ritardo"), titles(job.copy(progress = 30)))
        assertTrue(titles(job.copy(progress = null)).isEmpty())
        assertEquals(listOf("Fine lavori superata"), titles(job.copy(end = today.minusDays(1))))
        assertTrue(titles(job.copy(end = today.minusDays(1), progress = 100)).isEmpty())
        assertTrue(titles(job.copy(start = job.end)).isEmpty())
    }

    @Test fun hisDateBeforeOursIsARisk() {
        val person = ClientOutlook.Person(ClientProfile(keyWhat = "Trasloco", keyDate = "2027-01-15"), lastContact = today)
        assertEquals("I lavori finiscono dopo la sua data", ClientOutlook.risks(today, person, job).single().title)
        assertTrue(ClientOutlook.risks(today, person.copy(profile = ClientProfile(keyDate = "2027-01-30")), job).isEmpty())
    }

    @Test fun promisesAreCountedOnlyWhenTheyCanBeJudged() {
        val rows = listOf(ClientOutlook.Promise("a", today.minusDays(3), today.minusDays(3)),
            ClientOutlook.Promise("b", today.minusDays(3), today), ClientOutlook.Promise("c", today.minusDays(1), null),
            ClientOutlook.Promise("d", today, null))
        assertEquals(1 to 3, ClientOutlook.kept(rows, today))
        assertEquals("Promessa scaduta: c", ClientOutlook.risks(today, ClientOutlook.Person(promises = rows), null).single().title)
    }

    @Test fun noPercentageWithFewCases() {
        val won = ClientStory.Outcome.WON
        val few = ClientOutlook.chance(List(9) { won } + ClientStory.Outcome.WAITING)
        assertFalse(few.enough)
        assertFalse(few.title().contains("%"))
        assertEquals("7 su 10 accettati (70%)", ClientOutlook.chance(List(7) { won } + List(3) { ClientStory.Outcome.EXPIRED }).title())
    }

    @Test fun chartKeepsTheLastPointOfTheDay() {
        val rows = listOf(today to 1, today to 0, today.minusDays(2) to 2, today.minusDays(1) to null)
        assertEquals(listOf(ClientOutlook.Point(2, today.minusDays(2)), ClientOutlook.Point(0, today)), ClientOutlook.points(rows))
    }

    @Test fun adviceAlwaysSaysWhyAndNeverLooksBack() {
        val person = ClientOutlook.Person(ClientProfile(avoid = "polvere in casa"), listOf(seen(ClientMind.Trait.TIME), seen(ClientMind.Trait.PRICE, 1)))
        val rows = ClientOutlook.short(today, person, job) + ClientOutlook.long(today, person, job.end,
            listOf(ClientOutlook.Lost("Terrazzo", "Rifiutato", today.minusDays(300)), ClientOutlook.Lost("Ieri", "Rifiutato", today.minusDays(1))))
        assertTrue(rows.all { it.because.isNotBlank() && (it.on == null || it.on!!.isAfter(today)) })
        assertTrue(rows.any { it.text.contains("polvere") } && rows.any { it.text.contains("Terrazzo") })
        assertTrue(rows.none { it.text.contains("Ieri") || it.text.contains("compreso") })
    }

    @Test fun onlyARepairClosesADispute() {
        val r = ClientMind.Reaction.CONTESTS
        val open = listOf(1L to r, 2L to ClientMind.Reaction.WARMER, 3L to ClientMind.Reaction.HAPPY)
        assertEquals(1L, ClientOutlook.contestedAt(open))
        assertEquals(null, ClientOutlook.contestedAt(open + (4L to ClientMind.Reaction.RESOLVED)))
        assertEquals(5L, ClientOutlook.contestedAt(open + (4L to ClientMind.Reaction.RESOLVED) + (5L to r)))
        assertEquals(null, ClientOutlook.contestedAt(emptyList()))
        assertTrue(ClientMind.Reaction.RESOLVED !in ClientCheckIn.reactions(true))
        assertTrue(ClientOutlook.risks(today, ClientOutlook.Person(contestedOn = today), null).single().contested)
    }

    @Test fun greetingsFollowTheSameMood() {
        val cold = ClientMind.Reaction.COLDER
        assertEquals("Dubbioso", ClientOutlook.greetingSignal(listOf(1L to cold), "Dubbioso"))
        assertEquals("Teso", ClientOutlook.greetingSignal(listOf(1L to cold, 2L to cold), "Dubbioso"))
        assertEquals("Teso", ClientOutlook.greetingSignal(listOf(1L to ClientMind.Reaction.CONTESTS, 2L to ClientMind.Reaction.WARMER,
            3L to ClientMind.Reaction.WARMER), "Positivo"))
        assertEquals(null, ClientOutlook.greetingSignal(emptyList(), null))
    }

    @Test fun freeWordsSurviveTheArchive() {
        val profile = ClientProfile(priority = ClientProfile.Priority.TIME, avoid = "polvere; rumore = no, è à", keyWhat = "Trasloco", keyDate = "2027-03-31")
        assertEquals(profile, ClientProfile.decode(profile.encode()))
        assertEquals("", ClientProfile.decode("keyDate=domani").keyDate)
        assertFalse(profile.summary().contains("polvere"))
        assertEquals("Data importante: Trasloco, 31 marzo 2027", profile.remember().last())
    }
}
