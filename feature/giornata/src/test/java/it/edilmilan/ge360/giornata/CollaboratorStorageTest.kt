package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.PossibleDuplicateExpense
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "it-rIT")
class CollaboratorStorageTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now()
    private val person = PersonnelRecord(name = "Mario Demo", hourlyRate = 18.0)
    private val job = JobsiteRecord(title = "Bagno prova")

    @org.junit.Before fun seed() {
        DailyStore(app).use { it.savePersonnel(person) }
        JobsiteStore(app).use { it.save(job) }
    }

    @Test fun todayUpdatesOnePresenceAndKeepsSitesSeparate() {
        val other = JobsiteRecord(title = "Altro cantiere")
        JobsiteStore(app).use { it.save(other) }
        DailyStore(app).use { store ->
            val first = store.saveLaborDayEntry(job, person, today, 4.0, 92.0)
            assertEquals(46.0, first.laborCost(), 0.001)
            val full = store.saveLaborDayEntry(job, person, today, 8.0, 92.0)
            assertEquals(first.ge360Id, full.ge360Id)
            assertEquals(92.0, store.laborCostForJobsite(job.ge360Id), 0.001)
            assertTrue(runCatching { store.startPersonnelSession(job, person) }.isFailure)
            assertTrue(runCatching { store.startSession(job, person.name) }.isFailure)
            assertTrue(runCatching { store.saveLaborDayEntry(job, person, today.plusDays(1), 4.0, 92.0) }.isFailure)
            assertEquals(28.75, store.saveLaborDayEntry(other, person, today, 2.5, 92.0).laborCost(), 0.001)
            assertEquals(2, store.sessionsForPersonnel(person, today, today).size)
        }
    }

    private fun work(type: PersonnelPayType = PersonnelPayType.SQUARE_METRE): CompensationAccrualV1 {
        val (agreement, row) = PieceworkPay.build(person.ge360Id, type, 1200,
            if (type == PersonnelPayType.SQUARE_METRE) SquareMetres.parse("42,5") else null,
            "Posa", job.ge360Id, today, "12,00 €")
        CompensationStore(app).use { it.saveConfirmedAccrual(agreement, row) }
        return row
    }

    @Test fun weeklyCorrectionAndDuplicateConfirmation() {
        FinanceStore(app).use { f ->
            SlobodanWeeklyPay.savePayment(f, person, 550.50)
            val first = f.all().single()
            assertEquals(550.50, first.amount, 0.0)
            SlobodanWeeklyPay.savePayment(f, person, 560.50, expected = first)
            assertEquals(first.ge360Id, f.all().single().ge360Id)
            assertEquals(560.50, f.all().single().amount, 0.0)
            val other = PersonnelRecord(name = "Altro Demo")
            DailyStore(app).use { it.savePersonnel(other) }
            assertThrows(PossibleDuplicateExpense::class.java) { SlobodanWeeklyPay.savePayment(f, other, 560.50) }
            assertEquals(1, f.all().size)
            SlobodanWeeklyPay.savePayment(f, other, 560.50, duplicateReason = "Altra persona confermata")
            assertEquals(2, f.all().size)
        }
    }

    @Test fun monthlyAdvancesAndSettlementDoNotAccrue() {
        val month = YearMonth.from(today)
        CompensationStore(app).use { ledger ->
            ledger.saveAgreement(PersonnelPayDefault(person.ge360Id, PersonnelPayType.MONTHLY, 150000, System.currentTimeMillis()).agreement())
            FinanceStore(app).use { f ->
                fun pay(cents: Long): MonthlyPay.Month {
                    MonthlyPay.savePayment(f, person, month, cents, "", today, false, CollaboratorPolicy.category(person), null, null)
                    return MonthlyPay.month(month, 150000, f.all(), today)
                }
                assertEquals(100000L, pay(50000).remainingCents)
                assertEquals(MonthPayState.PAID, pay(100000).state)
                assertEquals(2, f.all().size)
                assertTrue(ledger.accruals().isEmpty())
            }
        }
    }

    @Test fun squareMetresRepeatAndReverse() {
        val row = work()
        val id = UUID.randomUUID().toString()
        repeat(2) { PieceworkPay.pay(app, person, row, 20000, today, "Acconto", id, null) }
        CompensationStore(app).use { ledger ->
            assertEquals(31000L, ledger.balance(row).remainingCents)
            FinanceStore(app).use { f ->
                val expense = f.all().single()
                assertEquals(job.ge360Id, expense.jobsiteId)
                assertEquals(200.0, expense.amount, 0.0)
                repeat(2) { PieceworkPay.cancel(app, id) }
                assertTrue(f.all().isEmpty())
                assertEquals(51000L, ledger.balance(row).remainingCents)
                assertEquals(2, ledger.payments().size)
                assertThrows(IllegalArgumentException::class.java) {
                    PieceworkPay.pay(app, person, row, 20000, today, "Acconto", id, null)
                }
                assertTrue(f.all().isEmpty())
            }
        }
    }

    @Test fun externalEditAndDelete() {
        val artisan = person.copy(role = ExternalCollaboratorLedger.roleFor("Elettricista"))
        DailyStore(app).use { it.savePersonnel(artisan) }
        FinanceStore(app).use { f ->
            ExternalCollaboratorLedger.savePayment(f, artisan, 125.0, job, "Lampade", today)
            val old = f.all().single()
            ExternalCollaboratorLedger.savePayment(f, artisan, 135.0, job, "Prese", today, old)
            val updated = f.all().single()
            assertEquals(old.ge360Id, updated.ge360Id)
            assertEquals(job.ge360Id, updated.jobsiteId)
            assertEquals("Prese", ExternalCollaboratorLedger.userNote(updated, artisan))
            assertEquals(135.0, updated.amount, 0.0)
            f.delete(updated.id)
            assertTrue(f.all().isEmpty())
        }
    }

    @Test fun recoverFixedPriceExactlyOnce() {
        val row = work(PersonnelPayType.BODY)
        assertEquals(1200L, row.amountCents)
        CompensationStore(app).use {
            it.recordPayment(CompensationPaymentEventV1(UUID.randomUUID().toString(), row.ge360Id,
                CompensationPaymentKind.PAYMENT, 1200, today))
        }
        assertEquals(1, PieceworkPay.registerMissing(app).registered)
        assertEquals(0, PieceworkPay.registerMissing(app).registered)
        FinanceStore(app).use { assertEquals(12.0, it.all().single().amount, 0.0) }
    }

    @Test fun renamedPersonKeepsSessionsAndPayWithoutOldSuggestion() {
        DailyStore(app).use { daily ->
            val session = daily.startPersonnelSession(job, person)
            daily.stopSession(session.id)
            val archive = org.json.JSONObject(daily.exportJson())
            archive.getJSONArray("sessions").getJSONObject(0).put("endedAt", session.startedAt + 120L * 60000)
            daily.importJson(archive.toString(), true)
            FinanceStore(app).use { f ->
                SlobodanWeeklyPay.savePayment(f, person, 550.50)
                val renamed = requireNotNull(daily.getPersonnel(person.ge360Id)).copy(name = "Nuovo Demo")
                daily.savePersonnel(renamed)
                daily.ensurePersonnelCatalog()
                assertEquals(session.ge360Id, daily.sessionsForPersonnel(renamed).single().ge360Id)
                assertEquals(120L, daily.sessionsForPersonnel(renamed).single().durationMinutes())
                assertTrue(SlobodanWeeklyPay.isPaid(f, renamed))
                assertNull(daily.personnelByName(person.name))
                assertFalse(person.name in daily.knownCollaborators())
            }
        }
    }

    @Test fun restorePeopleProfilesWorkAndPayments() {
        val row = work()
        val id = UUID.randomUUID().toString()
        PieceworkPay.pay(app, person, row, 20000, today, "Acconto", id, null)
        DailyStore(app).use { daily ->
            FinanceStore(app).use { finance ->
                CompensationStore(app).use { ledger ->
                    ledger.saveAgreement(PersonnelPayDefault(person.ge360Id, PersonnelPayType.MONTHLY,
                        150000, System.currentTimeMillis()).agreement())
                    MonthlyPay.savePayment(finance, person, YearMonth.from(today), 50000, "", today,
                        false, CollaboratorPolicy.category(person), null, null)
                    val people = daily.exportJson()
                    val cash = finance.exportJson()
                    val pay = ledger.exportJson()
                    val expected = finance.all().associate { it.ge360Id to it.amount }
                    val events = ledger.payments()
                    val profiles = ledger.agreements()
                    daily.importJson(people, true)
                    finance.importJson(cash, true, allowArchiveReplacement = true)
                    ledger.importJson(pay, true)
                    assertEquals(person.name, daily.getPersonnel(person.ge360Id)?.name)
                    assertEquals(expected, finance.all().associate { it.ge360Id to it.amount })
                    assertEquals(profiles.toSet(), ledger.agreements().toSet())
                    assertEquals(row, ledger.accruals().single())
                    assertEquals(events, ledger.payments())
                    assertEquals(31000L, ledger.balance(row).remainingCents)
                }
            }
        }
    }

    @Test fun onlyUnpaidPeriodsNeedReminder() {
        CompensationStore(app).use { ledger ->
            val monthly = PersonnelRecord(name = "Paga mese")
            DailyStore(app).use { it.savePersonnel(monthly) }
            val now = System.currentTimeMillis()
            ledger.saveAgreement(PersonnelPayDefault(person.ge360Id, PersonnelPayType.WEEKLY, 55050, now).agreement())
            ledger.saveAgreement(PersonnelPayDefault(monthly.ge360Id, PersonnelPayType.MONTHLY, 150000, now).agreement())
            FinanceStore(app).use { f ->
                val people = listOf(person, monthly)
                val monday = SlobodanWeeklyPay.weekStart(today)
                val month = YearMonth.from(today)
                fun weekly() = WeeklyPayReader.unpaid(people, monday, f, ledger)
                fun due() = WeeklyPayReader.unpaidMonths(people, ledger.agreements(), f.all(), month.atEndOfMonth())
                assertEquals(person, weekly().single().person)
                assertEquals(monthly, due().single().first)
                SlobodanWeeklyPay.savePayment(f, person, 550.50)
                MonthlyPay.savePayment(f, monthly, month, 90000, "", today, true, CollaboratorPolicy.category(monthly), null, null)
                assertTrue(weekly().isEmpty())
                assertTrue(due().isEmpty())
            }
        }
    }
}
