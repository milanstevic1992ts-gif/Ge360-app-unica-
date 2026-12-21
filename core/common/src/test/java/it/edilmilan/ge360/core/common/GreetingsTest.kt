package it.edilmilan.ge360.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class GreetingsTest {
    private val settings = GreetingSettings()

    // ------------------------------------------------------------------
    // Calendario
    // ------------------------------------------------------------------

    @Test fun easterMatchesTheOfficialDates2025To2035() {
        val expected = mapOf(
            2025 to "2025-04-20", 2026 to "2026-04-05", 2027 to "2027-03-28", 2028 to "2028-04-16",
            2029 to "2029-04-01", 2030 to "2030-04-21", 2031 to "2031-04-13", 2032 to "2032-03-28",
            2033 to "2033-04-17", 2034 to "2034-04-09", 2035 to "2035-03-25"
        )
        expected.forEach { (year, date) -> assertEquals("Pasqua $year", LocalDate.parse(date), GreetingCalendar.easterSunday(year)) }
        // Casi limite noti del computus: la Pasqua piu' presto e piu' tardi possibile.
        assertEquals(LocalDate.of(1818, 3, 22), GreetingCalendar.easterSunday(1818))
        assertEquals(LocalDate.of(2038, 4, 25), GreetingCalendar.easterSunday(2038))
    }

    @Test fun commonOccasionsAreChristmasEveNewYearsEveAndEasterSunday() {
        assertEquals(listOf("natale"), GreetingCalendar.commonOccasions(LocalDate.of(2026, 12, 24), settings).map { it.key })
        assertEquals(listOf("capodanno"), GreetingCalendar.commonOccasions(LocalDate.of(2026, 12, 31), settings).map { it.key })
        assertTrue(GreetingCalendar.commonOccasions(LocalDate.of(2026, 12, 25), settings).isEmpty())
        assertEquals(listOf("pasqua"), GreetingCalendar.commonOccasions(LocalDate.of(2027, 3, 28), settings).map { it.key })
        // Sabato prima di Pasqua: niente.
        assertTrue(GreetingCalendar.commonOccasions(LocalDate.of(2027, 3, 27), settings).isEmpty())
        // Spente nelle impostazioni: spariscono.
        val off = settings.copy(easter = false, fixedDays = settings.fixedDays.map { it.copy(enabled = false) })
        assertTrue(GreetingCalendar.commonOccasions(LocalDate.of(2026, 12, 24), off).isEmpty())
        assertTrue(GreetingCalendar.commonOccasions(LocalDate.of(2027, 3, 28), off).isEmpty())
    }

    @Test fun customFixedDaysAreAddedAndBuiltInsAlwaysStay() {
        val withFerragosto = settings.copy(fixedDays = settings.fixedDays + GreetingFixedDay("ferragosto", "Ferragosto", 8, 15))
        val decoded = GreetingSettings.decodeFixedDays(withFerragosto.encodeFixedDays())
        assertEquals(listOf("natale", "capodanno", "ferragosto"), decoded.map { it.key })
        assertEquals(GreetingKind.CUSTOM, decoded.last().kind)
        val day = GreetingCalendar.commonOccasions(LocalDate.of(2027, 8, 15), withFerragosto.copy(fixedDays = decoded))
        assertEquals("Ferragosto", day.single().label)
        // Testo rovinato o vuoto: restano Natale e Capodanno.
        assertEquals(listOf("natale", "capodanno"), GreetingSettings.decodeFixedDays("rotto|x;;a|b|13-40|1").map { it.key })
        assertEquals(listOf("natale", "capodanno"), GreetingSettings.decodeFixedDays("").map { it.key })
        // Natale spento resta spento dopo il salvataggio.
        val christmasOff = settings.fixedDays.map { if (it.key == "natale") it.copy(enabled = false) else it }
        assertFalse(GreetingSettings.decodeFixedDays(settings.copy(fixedDays = christmasOff).encodeFixedDays()).first().enabled)
    }

    @Test fun birthdayReadsManyFormatsAndRejectsNonsense() {
        assertEquals(GreetingBirthday(3, 12), GreetingCalendar.parseBirthday("12/03"))
        assertEquals(GreetingBirthday(3, 12, 1980), GreetingCalendar.parseBirthday("12/03/1980"))
        assertEquals(GreetingBirthday(3, 12, 1980), GreetingCalendar.parseBirthday("1980-03-12"))
        assertEquals(GreetingBirthday(3, 2), GreetingCalendar.parseBirthday("2-3"))
        assertEquals(GreetingBirthday(3, 12, 1980), GreetingCalendar.parseBirthday(" 12.3.80 "))
        assertEquals(GreetingBirthday(3, 12), GreetingCalendar.parseBirthday("12 marzo"))
        assertEquals(GreetingBirthday(7, 24, 1975), GreetingCalendar.parseBirthday("24 Lug 1975"))
        assertEquals(GreetingBirthday(2, 29, 1988), GreetingCalendar.parseBirthday("29/02/1988"))
        assertNull(GreetingCalendar.parseBirthday(""))
        assertNull(GreetingCalendar.parseBirthday("fine luglio"))
        assertNull(GreetingCalendar.parseBirthday("31/02"))
        assertNull(GreetingCalendar.parseBirthday("12/13/1980"))
        assertNull(GreetingCalendar.parseBirthday("29/02/1989")) // 1989 non e' bisestile
        assertNull(GreetingCalendar.parseBirthday("12/03/2999"))
        assertNull(GreetingCalendar.parseBirthday("primavera"))
        assertNull(GreetingCalendar.parseBirthday("12 xyz"))
    }

    @Test fun leapDayBirthdayFallsOnFebruary28InCommonYears() {
        val leap = GreetingCalendar.parseBirthday("29/02/1988")!!
        assertEquals(LocalDate.of(2027, 2, 28), GreetingCalendar.birthdayIn(leap, 2027))
        assertEquals(LocalDate.of(2028, 2, 29), GreetingCalendar.birthdayIn(leap, 2028))
        assertNotNull(GreetingCalendar.birthdayOccasion(LocalDate.of(2027, 2, 28), "29/02/1988", settings))
        assertNull(GreetingCalendar.birthdayOccasion(LocalDate.of(2028, 2, 28), "29/02/1988", settings))
        assertNull(GreetingCalendar.birthdayOccasion(LocalDate.of(2027, 2, 28), "29/02/1988", settings.copy(birthdays = false)))
        assertEquals(81, GreetingCalendar.daysToBirthday(GreetingBirthday(3, 12), LocalDate.of(2026, 12, 21)))
        assertEquals(0, GreetingCalendar.daysToBirthday(GreetingBirthday(12, 21), LocalDate.of(2026, 12, 21)))
    }

    @Test fun anniversaryOnlyWhenEnabledAndOnTheExactDay() {
        val closed = LocalDate.of(2025, 11, 14)
        val on = settings.copy(anniversaries = true)
        assertNull(GreetingCalendar.anniversaryOccasion(LocalDate.of(2026, 11, 14), closed, settings))
        assertNotNull(GreetingCalendar.anniversaryOccasion(LocalDate.of(2026, 11, 14), closed, on))
        assertNotNull(GreetingCalendar.anniversaryOccasion(LocalDate.of(2027, 11, 14), closed, on))
        assertNull(GreetingCalendar.anniversaryOccasion(LocalDate.of(2026, 11, 15), closed, on))
        assertNull(GreetingCalendar.anniversaryOccasion(LocalDate.of(2025, 11, 14), closed, on))
        assertNull(GreetingCalendar.anniversaryOccasion(LocalDate.of(2026, 11, 14), null, on))
    }

    @Test fun postponeOnlyChristmasAndNewYearWithinThreeDays() {
        val christmas = GreetingCalendar.commonOccasions(LocalDate.of(2026, 12, 24), settings).single()
        assertTrue(GreetingCalendar.canPostpone(christmas, LocalDate.of(2026, 12, 24)))
        assertTrue(GreetingCalendar.canPostpone(christmas, LocalDate.of(2026, 12, 26)))
        assertFalse(GreetingCalendar.canPostpone(christmas, LocalDate.of(2026, 12, 27)))
        val easter = GreetingCalendar.commonOccasions(LocalDate.of(2027, 3, 28), settings).single()
        assertFalse(GreetingCalendar.canPostpone(easter, LocalDate.of(2027, 3, 28)))

        val carried = mapOf("natale:2026" to LocalDate.of(2026, 12, 25))
        assertEquals(listOf("natale"), GreetingCalendar.carriedOccasions(LocalDate.of(2026, 12, 25), settings, carried).map { it.key })
        // Il giorno dopo non c'e' piu' se non viene rimandata di nuovo.
        assertTrue(GreetingCalendar.carriedOccasions(LocalDate.of(2026, 12, 26), settings, carried).isEmpty())
        // Oltre i 3 giorni mai, anche se in archivio c'e' scritto altro.
        assertTrue(GreetingCalendar.carriedOccasions(LocalDate.of(2026, 12, 28), settings,
            mapOf("natale:2026" to LocalDate.of(2026, 12, 30))).isEmpty())
        // Capodanno rimandato al 1° gennaio resta "Capodanno 2026".
        val newYear = GreetingCalendar.carriedOccasions(LocalDate.of(2027, 1, 1), settings,
            mapOf("capodanno:2026" to LocalDate.of(2027, 1, 1))).single()
        assertEquals(2026, newYear.year)
    }

    @Test fun nextAlarmIsAtNineRomeTimeAcrossDaylightSavingChanges() {
        val rome = ZoneId.of("Europe/Rome")
        val before = ZonedDateTime.of(2026, 12, 24, 7, 0, 0, 0, rome)
        assertEquals(ZonedDateTime.of(2026, 12, 24, 9, 0, 0, 0, rome), GreetingCalendar.nextAlarm(before, 9, 0))
        val after = ZonedDateTime.of(2026, 12, 24, 9, 0, 0, 0, rome)
        assertEquals(ZonedDateTime.of(2026, 12, 25, 9, 0, 0, 0, rome), GreetingCalendar.nextAlarm(after, 9, 0))
        // Notte del passaggio all'ora legale (29 marzo 2026): sempre le 9 di Roma.
        val spring = ZonedDateTime.of(2026, 3, 28, 22, 0, 0, 0, rome)
        val next = GreetingCalendar.nextAlarm(spring, 9, 0)
        assertEquals(9, next.hour)
        assertEquals(LocalDate.of(2026, 3, 29), next.toLocalDate())
        // Telefono con un altro fuso: conta l'ora di Roma.
        val utc = ZonedDateTime.of(2026, 7, 1, 6, 30, 0, 0, ZoneId.of("UTC")) // 8:30 a Roma
        assertEquals(ZonedDateTime.of(2026, 7, 1, 9, 0, 0, 0, rome), GreetingCalendar.nextAlarm(utc, 9, 0))
    }

    // ------------------------------------------------------------------
    // Chi riceve gli auguri
    // ------------------------------------------------------------------

    private fun candidate(
        id: String = "c1", first: String = "Laura", enabled: Boolean = true, phone: String = "393331112222",
        temperature: String = "Caldo", last: String? = "Positivo", acquired: Boolean = true,
        estimate: Boolean = true, birthday: String = ""
    ) = GreetingCandidate(id, first, "$first Bianchi", phone, enabled, temperature, last, acquired, estimate, birthday)

    @Test fun defaultAudienceIsAcquiredClientsWithAValidNumber() {
        assertNull(GreetingAudience.exclusion(candidate(), settings))
        assertEquals("Auguri spenti nella scheda", GreetingAudience.exclusion(candidate(enabled = false), settings))
        assertEquals("Numero di telefono non valido", GreetingAudience.exclusion(candidate(phone = ""), settings))
        assertEquals("Solo preventivo (non incluso)", GreetingAudience.exclusion(candidate(acquired = false), settings))
        assertNull(GreetingAudience.exclusion(candidate(acquired = false), settings.copy(includeEstimateOnly = true)))
        assertEquals("Non ancora cliente",
            GreetingAudience.exclusion(candidate(acquired = false, estimate = false), settings.copy(includeEstimateOnly = true)))
    }

    @Test fun coldOrTenseClientsAreOutUnlessIncluded() {
        assertEquals("Cliente freddo", GreetingAudience.exclusion(candidate(temperature = "Freddo"), settings))
        assertEquals("Ultima impressione tesa", GreetingAudience.exclusion(candidate(last = "Teso"), settings))
        val include = settings.copy(includeColdOrTense = true)
        assertNull(GreetingAudience.exclusion(candidate(temperature = "Freddo"), include))
        assertNull(GreetingAudience.exclusion(candidate(last = "Teso"), include))
        // Il flag "no" vince sempre, anche includendo tutti.
        assertFalse(GreetingAudience.eligible(candidate(enabled = false), include.copy(includeEstimateOnly = true)))
    }

    @Test fun oneMessagePerOccasionPerYear() {
        val christmas = LocalDate.of(2026, 12, 24)
        val people = listOf(candidate("a"), candidate("b"), candidate("c", enabled = false))
        assertEquals(listOf("a", "b"), GreetingAudience.due(people, christmas, settings, emptySet()).map { it.candidate.clientGe360Id })
        val done = setOf(GreetingSentKey("a", "natale", 2026))
        assertEquals(listOf("b"), GreetingAudience.due(people, christmas, settings, done).map { it.candidate.clientGe360Id })
        // L'anno dopo "a" torna in lista.
        assertEquals(2, GreetingAudience.due(people, LocalDate.of(2027, 12, 24), settings, done).size)
        // Un invio dello stesso anno conta anche nei giorni rimandati.
        val carried = mapOf("natale:2026" to LocalDate.of(2026, 12, 25))
        assertEquals(listOf("b"), GreetingAudience.due(people, LocalDate.of(2026, 12, 25), settings, done, carried)
            .map { it.candidate.clientGe360Id })
    }

    @Test fun birthdayAndChristmasTheSameDayAreTwoRows() {
        val rows = GreetingAudience.due(listOf(candidate(birthday = "24/12/1970")), LocalDate.of(2026, 12, 24), settings, emptySet())
        assertEquals(setOf("natale", "compleanno"), rows.map { it.occasion.key }.toSet())
        assertEquals("Auguri: 1 cliente da salutare", GreetingAudience.notificationTitle(rows))
    }

    @Test fun weekPreviewAndNotificationWording() {
        val monday = LocalDate.of(2026, 12, 21)
        val people = listOf(candidate("a", birthday = "22/12"), candidate("b", birthday = "23/12"), candidate("c"))
        val week = (0L..6L).map { GreetingAudience.due(people, monday.plusDays(it), settings, emptySet()) }
        assertEquals("Questa settimana: 2 compleanni, Natale (3)", GreetingAudience.weekPreview(week))
        assertEquals("", GreetingAudience.weekPreview(List(7) { emptyList() }))
        val christmas = GreetingAudience.due(people, LocalDate.of(2026, 12, 24), settings, emptySet())
        assertEquals("Natale: 3 clienti da salutare", GreetingAudience.notificationTitle(christmas))
        val oneBirthday = GreetingAudience.due(people, LocalDate.of(2026, 12, 22), settings, emptySet())
        assertEquals("Compleanno di Laura Bianchi", GreetingAudience.notificationTitle(oneBirthday))
    }

    // ------------------------------------------------------------------
    // Messaggio
    // ------------------------------------------------------------------

    private fun facts(job: String? = "Bagno via Rossetti 12", years: Int = 0, first: String = "Laura") =
        GreetingMessage.Facts(first, "$first Bianchi", job, null, years, "Natale")

    @Test fun placeholdersAreFilledAndJobGetsTheRightArticle() {
        val text = GreetingMessage.build(GreetingMessage.defaultTemplate(GreetingKind.CHRISTMAS, GreetingMessage.Tone.FRIENDLY), facts())!!
        assertEquals("Ciao Laura, buon Natale a te e alla tua famiglia! Spero che il bagno in via Rossetti 12 vi stia dando tante soddisfazioni.\n" +
            "Milan – Edil Milan Stevic", text)
        assertEquals("la cucina in via Battisti 8", GreetingMessage.jobPhrase("Cucina", "Via Battisti 8, Trieste"))
        assertEquals("l'appartamento in viale XX Settembre", GreetingMessage.jobPhrase("Appartamento viale XX Settembre", null))
        assertEquals("il pavimento di via San Michele", GreetingMessage.jobPhrase("Pavimento di via San Michele", null))
        assertNull(GreetingMessage.jobPhrase("CANT-2026-042", null))
        // A Qwen va solo il tipo di lavoro, mai la via.
        assertEquals("il bagno", GreetingMessage.jobKind("Bagno via Rossetti 12"))
        assertEquals("l'appartamento", GreetingMessage.jobKind("Appartamento viale XX Settembre"))
        assertNull(GreetingMessage.jobKind("Via Rossetti 12"))
        assertNull(GreetingMessage.jobPhrase("  ", "via Rossetti"))
    }

    @Test fun clientWithoutJobLosesTheSentenceNotTheGreeting() {
        val text = GreetingMessage.build(GreetingMessage.defaultTemplate(GreetingKind.CHRISTMAS, GreetingMessage.Tone.FRIENDLY), facts(job = null))!!
        assertEquals("Ciao Laura, buon Natale a te e alla tua famiglia!\nMilan – Edil Milan Stevic", text)
        assertFalse(text.contains("{"))
        // Anni da cliente: sotto i 2 la frase sparisce, da 2 in su c'e'.
        val newYear = GreetingMessage.defaultTemplate(GreetingKind.NEW_YEAR, GreetingMessage.Tone.CORDIAL)
        assertFalse(GreetingMessage.build(newYear, facts(years = 1))!!.contains("fiducia"))
        assertTrue(GreetingMessage.build(newYear, facts(years = 3))!!.contains("Grazie per la fiducia di questi 3 anni."))
    }

    @Test fun unknownPlaceholdersAndEmptyResultsNeverReachTheClient() {
        val values = GreetingMessage.values(facts())
        assertEquals("Ciao Laura!\nFirma", GreetingMessage.render("Ciao {nome}! Il {colore} e' pronto.\nFirma", values + ("firma" to "Firma")))
        assertNull(GreetingMessage.render("Il {lavoro} e' finito.\n{firma}", values + ("lavoro" to null)))
        // Tutti i modelli fissi, con e senza dati, non lasciano mai graffe.
        GreetingKind.values().forEach { kind ->
            GreetingMessage.Tone.values().forEach { tone ->
                listOf(facts(), facts(job = null, years = 5)).forEach { f ->
                    val text = GreetingMessage.build(GreetingMessage.defaultTemplate(kind, tone), f.copy(occasionLabel = "Ferragosto"))
                    if (text != null) {
                        assertFalse("$kind $tone: $text", text.contains("{"))
                        assertTrue("$kind $tone troppo lungo", text.lines().size <= 3)
                        assertNull("$kind $tone: ${GreetingMessage.rejectAi(text)}", GreetingMessage.rejectAi(text))
                    }
                }
            }
        }
    }

    @Test fun toneFollowsTemperatureAndProfile() {
        val none = ClientProfile()
        assertEquals(GreetingMessage.Tone.FRIENDLY, GreetingMessage.autoTone("Caldo", none, acquired = true))
        assertEquals(GreetingMessage.Tone.CORDIAL, GreetingMessage.autoTone("Da coltivare", none, acquired = true))
        assertEquals(GreetingMessage.Tone.FORMAL, GreetingMessage.autoTone("Freddo", none, acquired = true))
        assertEquals(GreetingMessage.Tone.FORMAL, GreetingMessage.autoTone("Caldo", none, acquired = false))
        assertEquals(GreetingMessage.Tone.FORMAL, GreetingMessage.autoTone("Caldo",
            ClientProfile(decider = ClientProfile.Decider.ADMIN), acquired = true))
        assertEquals("Auguri · Natale · Formale", GreetingMessage.templateTitle(GreetingKind.CHRISTMAS, GreetingMessage.Tone.FORMAL))
    }

    @Test fun qwenTextWithAmountsOffersOrPhoneNumbersIsRejected() {
        assertNull(GreetingMessage.rejectAi("Ciao Laura, buon Natale a te e alla tua famiglia!\nMilan – Edil Milan Stevic"))
        assertEquals("contiene un importo", GreetingMessage.rejectAi("Ciao Laura, buon Natale! Per te 200 € di regalo sul prossimo lavoro."))
        assertEquals("parla di prezzi, sconti o offerte", GreetingMessage.rejectAi("Ciao Laura, buon Natale! Solo per te uno sconto del 10 sul prossimo bagno."))
        assertEquals("parla di prezzi, sconti o offerte", GreetingMessage.rejectAi("Buon anno! Approfitta della nostra offerta di gennaio."))
        assertEquals("parla di prezzi, sconti o offerte", GreetingMessage.rejectAi("Buon anno Laura! Ti mando il preventivo per la cucina."))
        assertEquals("contiene un numero di telefono", GreetingMessage.rejectAi("Buon Natale Laura! Per qualsiasi cosa chiama il 333 1112222."))
        assertEquals("troppe emoji", GreetingMessage.rejectAi("Buon Natale Laura! 🎄🎁🎅✨"))
        assertEquals("più di 3 righe", GreetingMessage.rejectAi("Ciao\nLaura\nbuon\nNatale\na te"))
        assertEquals("testo troppo corto", GreetingMessage.rejectAi("Auguri!"))
    }
}
