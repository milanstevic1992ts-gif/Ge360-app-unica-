package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.spese.FinanceRecord
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime

class CollaboratorPayTest {
    private val person = PersonnelRecord(ge360Id = "p", name = "Marco")
    private val december = YearMonth.of(2026, 12)
    private val monthly = PersonnelPayDefault("p", PersonnelPayType.MONTHLY, 150000, 1)
    private fun paid(id: String, euro: Double, kind: String, month: String = "2026-12", note: String = "") = FinanceRecord(
        ge360Id = "monthly-pay:p:$month:$id", amount = euro, date = "$month-20",
        note = "Marco · paga mensile · dicembre 2026 · $kind" + if (note.isBlank()) "" else " · $note")

    @Test fun advancesAddUpUntilTheMonthIsSettled() {
        val day = LocalDate.of(2026, 12, 20)
        val half = MonthlyPay.month(december, 150000, listOf(paid("a", 500.0, "acconto")), day)
        assertEquals(MonthPayState.IN_PROGRESS, half.state)
        assertEquals(100000L, half.remainingCents)
        val full = MonthlyPay.month(december, 150000, listOf(paid("a", 500.0, "acconto"), paid("b", 1000.0, "acconto")), day)
        assertEquals(MonthPayState.PAID, full.state)
        assertEquals(MonthPayState.PAID, MonthlyPay.month(december, 150000, listOf(paid("a", 900.0, "saldo")), day).state)
        assertEquals(MonthPayState.DUE, MonthlyPay.month(december, 150000, emptyList(), LocalDate.of(2026, 12, 31)).state)
    }

    @Test fun forgottenMonthsStayVisibleButOnlySinceTheAgreement() {
        val today = LocalDate.of(2027, 1, 10)
        fun months(since: LocalDate, rows: List<FinanceRecord> = emptyList()) =
            MonthlyPay.open(person, monthly, since, rows, today).map { it.month }
        assertEquals(listOf(december, YearMonth.of(2027, 1)), months(LocalDate.of(2026, 12, 19)))
        assertEquals(listOf(YearMonth.of(2027, 1)), months(LocalDate.of(2027, 1, 2)))
        assertEquals(listOf(YearMonth.of(2027, 1)), months(LocalDate.of(2026, 12, 19), listOf(paid("a", 1500.0, "saldo"))))
        assertTrue(MonthlyPay.open(person, monthly.copy(type = PersonnelPayType.WEEKLY), today, emptyList(), today).isEmpty())
    }

    @Test fun monthlyNoteAndIdentifierAreReadBack() {
        val record = paid("a", 500.0, "acconto", note = "contanti · cantiere")
        assertEquals(december, MonthlyPay.monthOf(record))
        assertEquals("contanti · cantiere", MonthlyPay.userNote(record))
        assertFalse(MonthlyPay.settles(record))
        assertTrue(MonthlyPay.settles(paid("b", 1.0, "saldo")))
        assertTrue(MonthlyPay.ownedBy(record, person))
        assertFalse(MonthlyPay.ownedBy(record, person.copy(ge360Id = "p2")))
    }

    @Test fun monthlyProfileKeepsTheArchiveFormat() {
        val stored = monthly.copy(revision = 1_797_638_400_000).agreement()
        assertEquals(CompensationMode.PIECEWORK, stored.mode)
        assertEquals(PersonnelPayType.MONTHLY, PersonnelPayRules.current(listOf(stored), "p")?.type)
        assertEquals(2026, PersonnelPayRules.since(listOf(stored), "p", PersonnelPayType.MONTHLY)?.year)
        assertNull(PersonnelPayRules.since(listOf(stored), "p", PersonnelPayType.WEEKLY))
        assertTrue(PieceworkPay.works("p", listOf(stored), emptyList()) { error("no accruals") }.isEmpty())
    }

    @Test fun squareMetresBecomeTheAmountOwed() {
        assertEquals(0, BigDecimal("42.5").compareTo(SquareMetres.parse("42,5")))
        listOf("", "0", "1.200", "-3", "12,345", "abc").forEach { assertNull(it, SquareMetres.parse(it)) }
        val day = LocalDate.of(2026, 12, 18)
        val (agreement, accrual) = PieceworkPay.build("p", PersonnelPayType.SQUARE_METRE, 1200, BigDecimal("42.5"), "bagno", "job", day, "12,00 €")
        assertEquals(51000L, accrual.amountCents)
        assertEquals("42,5 m² × 12,00 €/m² · bagno", accrual.description)
        assertEquals("job", agreement.jobsiteGe360Id)
        val works = PieceworkPay.works("p", listOf(agreement), listOf(accrual)) {
            CompensationLedgerRulesV1.balance(it, listOf(CompensationPaymentEventV1("x", it.ge360Id, CompensationPaymentKind.PAYMENT, 20000, day)))
        }
        assertEquals(31000L, works.single().remainingCents)
        assertTrue(runCatching { PieceworkPay.build("p", PersonnelPayType.MONTHLY, 1200, null, "x", "", day, "") }.isFailure)
        assertTrue(PieceworkPay.works("p", listOf(agreement), listOf(accrual.copy(status = CompensationAccrualStatus.VOIDED))) { error("voided") }.isEmpty())
    }

    @Test fun onlyValidPaymentsStillOutsideSpeseAreRecovered() {
        val day = LocalDate.of(2026, 12, 18)
        fun payment(id: String, finance: String? = null) =
            CompensationPaymentEventV1(id, "r", CompensationPaymentKind.PAYMENT, 1000, day, financeRecordGe360Id = finance)
        val events = listOf(payment("old"), payment("linked", "expense"), payment("cancelled"),
            CompensationPaymentEventV1("rev", "r", CompensationPaymentKind.REVERSAL, 1000, day, reversesPaymentGe360Id = "cancelled"))
        assertEquals(listOf("old"), PieceworkPay.unregistered(events).map { it.ge360Id })
        assertEquals("old", PieceworkPay.paymentOf("ge360-compensi-payment:old"))
        assertNull(PieceworkPay.paymentOf("weekly-pay:p:2026-12-14"))
    }

    @Test fun missingWeeksStartFromTheFirstRecordedOne() {
        val monday = LocalDate.of(2026, 12, 14)
        assertEquals(listOf(monday), CollaboratorPolicy.knownWeeks(monday, 8, emptyList()))
        assertEquals(3, CollaboratorPolicy.knownWeeks(monday, 8, listOf(monday.minusWeeks(2), monday)).size)
        assertEquals(8, CollaboratorPolicy.knownWeeks(monday, 8, listOf(monday.minusWeeks(30))).size)
    }

    @Test fun reminderIsOnSaturdayAndAtTheEndOfTheMonth() {
        fun next(day: Int, hour: Int) = CollaboratorPaymentReminderScheduler.nextReminder(
            ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, ZoneId.of("Europe/Rome"))).toLocalDate()
        assertEquals(LocalDate.of(2026, 12, 19), next(19, 9))
        assertEquals(LocalDate.of(2026, 12, 26), next(19, 19))
        assertEquals(LocalDate.of(2026, 12, 31), next(27, 9))
        assertEquals(LocalDate.of(2027, 1, 2), next(31, 20))
    }
}
