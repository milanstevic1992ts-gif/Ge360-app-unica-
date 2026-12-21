package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.economy.ExpenseInbox
import it.edilmilan.ge360.giornata.PayReminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayListTest {
    private fun due(name: String, cents: Long, overdue: Boolean) =
        PayReminders.Due(name, "settimana 15 dic – 21 dic", cents, overdue)

    @Test fun overduePaymentsComeFirstThenBiggest() {
        val rows = TodayList.moneyRows(listOf(due("Bojan", 30_000, false), due("Dragan", 55_000, false),
            due("Slobodan", 20_000, true)), null)
        assertEquals(listOf("Pagare Slobodan", "Pagare Dragan", "Pagare Bojan"), rows.map { it.title })
        assertTrue(rows.first().urgent)
        assertTrue(rows.first().detail.endsWith("in ritardo"))
    }

    @Test fun documentsFollowPaymentsAndEmptyInboxAddsNothing() {
        assertTrue(TodayList.moneyRows(emptyList(), ExpenseInbox.Summary()).isEmpty())
        val rows = TodayList.moneyRows(listOf(due("Dragan", 55_000, false)),
            ExpenseInbox.Summary(toSquare = 2, toPay = 1, toPayCents = 184_260, nextDue = "2026-12-31"))
        assertEquals(listOf(TodayList.Kind.PAY, TodayList.Kind.DOCUMENTS, TodayList.Kind.DOCUMENTS), rows.map { it.kind })
        assertEquals("1 fattura da pagare", rows[1].title)
        assertEquals("2 fatture da quadrare", rows[2].title)
    }

    @Test fun euroIsItalianAndHidesZeroCents() {
        assertEquals("550 €", TodayList.euro(55_000))
        assertEquals("1.842,60 €", TodayList.euro(184_260))
    }

    @Test fun greetingRowsOnlyWhenThereIsSomething() {
        assertTrue(TodayList.greetingRows(0, emptyList(), "").isEmpty())
        val rows = TodayList.greetingRows(9, listOf("Natale"), "Questa settimana: 2 compleanni, Natale (14)")
        assertEquals(listOf("Auguri: 9 da inviare", "Questa settimana: 2 compleanni, Natale (14)"), rows.map { it.title })
        assertTrue(rows.first().detail.startsWith("Natale"))
        assertTrue(rows.all { it.kind == TodayList.Kind.GREETINGS && !it.urgent })
        assertEquals(1, TodayList.greetingRows(0, emptyList(), "Questa settimana: 1 compleanno").size)
    }

    @Test fun titleCountsWhatIsWaiting() {
        assertEquals("Tutto in ordine", TodayList.title("Tutto in ordine", 0))
        assertEquals("2 pagamenti o documenti · Oggi", TodayList.title("Oggi", 2))
    }
}
