package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.core.common.economy.MoneyInput
import it.edilmilan.ge360.spese.FinanceRecord
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CollaboratorPolicyTest {
    private val monday = LocalDate.of(2026, 12, 14)
    private fun person(name: String, role: String = "Collaboratore", active: Boolean = true) =
        PersonnelRecord(ge360Id = name.lowercase(), name = name, role = role, active = active)

    @Test fun ambiguousOrOverflowingAmountsAreRejected() {
        listOf("55 0", "12€34", "1.200.000.000.000.000.000").forEach { assertNull(it, MoneyInput.cents(it)) }
        assertEquals(SquareMetres.parse("42,5"), SquareMetres.parse("42.5"))
    }

    @Test fun commaAndDotAreTheSameAmount() {
        assertEquals(55050L, MoneyInput.cents("550,50"))
        assertEquals(55050L, MoneyInput.cents("550.50"))
        assertEquals(55000L, MoneyInput.cents("€ 550"))
        assertEquals(120000L, MoneyInput.cents("1.200"))
        assertEquals(120050L, MoneyInput.cents("1.200,50"))
        assertEquals(55050L, MoneyInput.cents(MoneyInput.format(55050L)))
        listOf("", "abc", "12,345", "1,200.50", "0.200", "-5", "1.20.30").forEach { assertNull(it, MoneyInput.cents(it)) }
    }

    @Test fun weeklyPayFollowsTheProfileAndKeepsTheOldDefault() {
        val slobodan = person("Slobodan")
        assertEquals(55000L, CollaboratorPolicy.weeklyCents(slobodan, null))
        assertEquals(60000L, CollaboratorPolicy.weeklyCents(slobodan, PersonnelPayDefault("slobodan", PersonnelPayType.WEEKLY, 60000, 1)))
        assertNull(CollaboratorPolicy.weeklyCents(slobodan, PersonnelPayDefault("slobodan", PersonnelPayType.BODY, 60000, 1)))
        assertNull(CollaboratorPolicy.weeklyCents(slobodan.copy(active = false), null))
        assertNull(CollaboratorPolicy.weeklyCents(person("Marco"), null))
        val external = person("Ali", ExternalCollaboratorLedger.roleFor("Pittore"))
        assertNull(CollaboratorPolicy.weeklyCents(external, null))
        assertEquals(40000L, CollaboratorPolicy.weeklyCents(external, PersonnelPayDefault("ali", PersonnelPayType.WEEKLY, 40000, 1)))
    }

    @Test fun weekStateReadsBothArchives() {
        fun state(paid: Boolean, accruals: List<CompensationAccrualV1>, left: Long) = CollaboratorPolicy.weekState("p", monday, paid,
            listOf(CompensationAgreementV1("a", "p", CompensationMode.WEEKLY, 55000, "Settimana")), accruals) { left }
        val row = CompensationAccrualV1("r", "a", 55000, CompensationAccrualStatus.CONFIRMED, monday, monday.plusDays(6))
        assertEquals(WeekPayState.DUE, state(false, emptyList(), 0))
        assertEquals(WeekPayState.PAID, state(true, emptyList(), 0))
        assertEquals(WeekPayState.LEDGER_DUE, state(false, listOf(row), 100))
        assertEquals(WeekPayState.PAID, state(false, listOf(row), 0))
    }

    @Test fun filtersSeparateInternalsExternalsAndInactive() {
        val plumber = person("Idro Srl", ExternalCollaboratorLedger.roleFor("Idraulico"))
        assertTrue(CollaboratorPolicy.matches(CollaboratorFilter.EXTERNAL, plumber, "idrau"))
        assertFalse(CollaboratorPolicy.matches(CollaboratorFilter.INTERNAL, plumber, ""))
        assertFalse(CollaboratorPolicy.matches(CollaboratorFilter.ALL, person("Ex", active = false), ""))
        assertTrue(CollaboratorPolicy.matches(CollaboratorFilter.INACTIVE, person("Ex", active = false), ""))
        assertTrue(CollaboratorPolicy.nameTaken(" idro srl ", "", listOf(plumber)))
        assertFalse(CollaboratorPolicy.nameTaken("Idro Srl", plumber.ge360Id, listOf(plumber)))
    }

    @Test fun typedNotesSurviveEditing() {
        val plumber = person("Idro", ExternalCollaboratorLedger.roleFor("Idraulico"))
        assertEquals("acconto · bagno", ExternalCollaboratorLedger.userNote(FinanceRecord(note = "[Esterno:Idro] Idraulico · acconto · bagno"), plumber))
        assertEquals("", ExternalCollaboratorLedger.userNote(FinanceRecord(note = "[Esterno:Idro] Idraulico"), plumber))
        val weekly = FinanceRecord(ge360Id = "weekly-pay:p:2026-12-14", note = "Slobodan · paga settimanale · 14 dic – 20 dic · contanti")
        assertEquals("contanti", SlobodanWeeklyPay.userNote(weekly))
        assertEquals(monday, SlobodanWeeklyPay.weekOf(weekly))
    }
}
