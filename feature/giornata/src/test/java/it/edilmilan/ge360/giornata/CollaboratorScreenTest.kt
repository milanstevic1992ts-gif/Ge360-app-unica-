package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.core.common.ui.geButton
import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.spese.FinanceStore
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "it-rIT-w320dp-night")
class CollaboratorScreenTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val theme = com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun waitFor(condition: () -> Boolean) {
        repeat(500) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(10)
        }
        fail("Schermata non aggiornata")
    }

    private fun dialog(): android.app.Dialog {
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog()
    }

    @Test fun compensationDialogWritesOneExpense() {
        val person = PersonnelRecord(name = "Artigiano prova")
        DailyStore(app).use { it.savePersonnel(person) }
        val job = JobsiteRecord(title = "Cantiere prova")
        JobsiteStore(app).use { it.save(job) }
        val (agreement, row) = PieceworkPay.build(person.ge360Id, PersonnelPayType.BODY, 55050, null,
            "Bagno", job.ge360Id, LocalDate.now(), "")
        CompensationStore(app).use { it.saveConfirmedAccrual(agreement, row) }
        val intent = Intent(app, CompensationActivity::class.java).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, job.ge360Id)
        val controller = Robolectric.buildActivity(CompensationActivity::class.java, intent)
        controller.get().setTheme(theme)
        controller.setup()
        views(controller.get().window.decorView).filterIsInstance<TextView>().first { it.text == "Registra pagamento" }.performClick()
        val form = dialog()
        val amount = views(form.window!!.decorView).filterIsInstance<EditText>().first()
        assertEquals("550,50", amount.text.toString())
        amount.setText("550.50")
        assertEquals("550.50", amount.text.toString())
        form.geButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        assertFalse(form.isShowing)
        FinanceStore(app).use { assertEquals(550.50, it.all().single().amount, 0.0) }
        controller.pause().stop().destroy()
    }

    @Test fun searchAndConfirmEqualAmountsForDifferentPeople() {
        RuntimeEnvironment.setFontScale(1.6f)
        val one = PersonnelRecord(name = "Ada Demo")
        val two = PersonnelRecord(name = "Eva Demo")
        DailyStore(app).use { it.savePersonnel(one); it.savePersonnel(two) }
        FinanceStore(app).use { WeeklyPay.savePayment(it, one, 550.50) }
        CompensationStore(app).use {
            it.saveAgreement(PersonnelPayDefault(two.ge360Id, PersonnelPayType.WEEKLY,
                55050, System.currentTimeMillis()).agreement())
        }
        val controller = Robolectric.buildActivity(CollaboratorsActivity::class.java)
        val activity = controller.get()
        activity.setTheme(theme)
        controller.setup()
        fun texts() = views(activity.window.decorView).filterIsInstance<TextView>()
        waitFor { texts().any { it.text == two.name } }
        assertTrue(texts().first { it.text == one.name || it.text == two.name }.text == two.name)
        texts().filterIsInstance<EditText>().first().setText("Eva")
        assertFalse(texts().any { it.text == one.name })
        val pay = texts().first { it.text == "Paga" }
        assertEquals(LinearLayout.VERTICAL, (pay.parent as LinearLayout).orientation)
        pay.performClick()
        val form = dialog()
        val amount = views(form.window!!.decorView).filterIsInstance<EditText>().first()
        assertEquals("550,50", amount.text.toString())
        amount.setText("550.50")
        assertEquals("550.50", amount.text.toString())
        amount.setText("550,50")
        form.geButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        waitFor { dialog() !== form }
        assertTrue(form.isShowing)
        assertFalse(activity.isFinishing)
        FinanceStore(app).use { assertEquals(1, it.all().size) }
        val confirm = dialog().geButton(DialogInterface.BUTTON_POSITIVE)!!
        assertEquals("È un altro pagamento", confirm.text.toString())
        confirm.performClick()
        waitFor { !form.isShowing }
        FinanceStore(app).use { assertEquals(2, it.all().size) }
        controller.pause().stop().destroy()
    }

    private fun withProfile(type: PersonnelPayType, cents: Long, check: (View) -> Unit) {
        val person = PersonnelRecord(name = "Prova scheda")
        DailyStore(app).use { it.savePersonnel(person) }
        CompensationStore(app).use {
            it.saveAgreement(PersonnelPayDefault(person.ge360Id, type, cents, System.currentTimeMillis()).agreement())
        }
        val intent = Intent(app, CollaboratorsActivity::class.java).putExtra(CompensationActivity.EXTRA_PERSON_ID, person.ge360Id)
        val controller = Robolectric.buildActivity(CollaboratorsActivity::class.java, intent)
        controller.get().setTheme(theme)
        controller.setup()
        val root = controller.get().window.decorView
        waitFor { root.labels().any { it.text == person.name } }
        check(root)
        controller.pause().stop().destroy()
    }

    private fun View.labels() = views(this).filterIsInstance<TextView>()
    private fun View.click(label: String) = labels().first { it.text == label }.performClick()
    private fun android.app.Dialog.fields() = views(window!!.decorView).filterIsInstance<EditText>().toList()
    private fun android.app.Dialog.submit() {
        geButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        waitFor { !isShowing }
    }

    @Test fun monthlyScreenShowsBalanceAndSettlement() = withProfile(PersonnelPayType.MONTHLY, 150000) { root ->
        root.click("Paga")
        val advance = dialog()
        assertEquals("1500,00", advance.fields().first().text.toString())
        advance.fields().first().setText("500")
        advance.submit()
        waitFor { root.labels().any { it.text.contains("1.000,00") && it.text.contains("500,00") } }
        root.click("Paga")
        val balance = dialog()
        assertEquals("1000,00", balance.fields().first().text.toString())
        balance.submit()
        waitFor { root.labels().any { it.text.contains("pagato 1.500,00") } }
        FinanceStore(app).use { assertEquals(listOf(500.0, 1000.0), it.all().map { row -> row.amount }.sorted()) }
    }

    @Test fun pieceworkScreenSelectsJobPaysAndReverses() {
        val job = JobsiteRecord(title = "Bagno prova")
        JobsiteStore(app).use { it.save(job) }
        withProfile(PersonnelPayType.SQUARE_METRE, 1200) { root ->
            root.click("+ m²")
            val work = dialog()
            val fields = work.fields()
            fields[0].setText("42,5")
            assertEquals("12,00", fields[1].text.toString())
            fields[2].setText("Posa")
            work.window!!.decorView.click("Cantiere: nessuno")
            val list = views(dialog().window!!.decorView).filterIsInstance<android.widget.ListView>().single()
            assertEquals(2, list.count)
            list.performItemClick(list.adapter.getView(1, null, list), 1, 1)
            work.submit()
            waitFor { root.labels().any { it.text.contains("Restano 510,00") } }
            root.click("Paga")
            val advance = dialog()
            advance.fields().first().setText("200")
            advance.submit()
            waitFor { root.labels().any { it.text.contains("Restano 310,00") } }
            FinanceStore(app).use {
                val expense = it.all().single()
                assertEquals(200.0, expense.amount, 0.0)
                assertEquals(job.ge360Id, expense.jobsiteId)
            }
            views(root).first { it.contentDescription?.startsWith("Pagamento 200") == true }.performClick()
            dialog().submit()
            waitFor { root.labels().any { it.text.contains("Restano 510,00") } }
            FinanceStore(app).use { assertTrue(it.all().isEmpty()) }
            CompensationStore(app).use { assertEquals(2, it.payments().size) }
        }
    }

    @Test fun eightWeeksAndCorrectionOfMissedPayment() {
        val person = PersonnelRecord(name = "Paghe demo")
        DailyStore(app).use { it.savePersonnel(person) }
        CompensationStore(app).use {
            it.saveAgreement(PersonnelPayDefault(person.ge360Id, PersonnelPayType.WEEKLY, 55050,
                System.currentTimeMillis() - 70L * 86400000).agreement())
        }
        val intent = Intent(app, CollaboratorsActivity::class.java).putExtra(CompensationActivity.EXTRA_PERSON_ID, person.ge360Id)
        val controller = Robolectric.buildActivity(CollaboratorsActivity::class.java, intent)
        controller.get().setTheme(theme)
        controller.setup()
        val root = controller.get().window.decorView
        waitFor { root.labels().any { it.text == person.name } }
        val weeks = root.labels().filter { it.text.endsWith(": non registrata") }.toList()
        assertEquals(8, weeks.size)
        weeks.last().performClick()
        dialog().fields().first().setText("550,50")
        dialog().submit()
        waitFor { root.labels().any { it.text.contains("pagata 550,50") } }
        val original = FinanceStore(app).use { it.all().single() }
        assertEquals(550.50, original.amount, 0.0)
        assertEquals(WeeklyPay.weekStart().minusWeeks(7), WeeklyPay.weekOf(original))
        views(root).first { it.contentDescription?.startsWith("Pagamento 550") == true }.performClick()
        val edit = dialog()
        assertEquals("550,50", edit.fields().first().text.toString())
        edit.fields().first().setText("570.25")
        edit.submit()
        waitFor { root.labels().any { it.text.contains("pagata 570,25") } }
        FinanceStore(app).use {
            val corrected = it.all().single()
            assertEquals(original.ge360Id, corrected.ge360Id)
            assertEquals(570.25, corrected.amount, 0.0)
        }
        controller.pause().stop().destroy()
    }

    @Test fun externalFilterPaymentEditAndDelete() {
        val artisan = PersonnelRecord(name = "Artigiano prova", role = ExternalCollaboratorLedger.roleFor("Elettricista"))
        val job = JobsiteRecord(title = "Bagno prova")
        JobsiteStore(app).use { it.save(job) }
        DailyStore(app).use { it.savePersonnel(artisan); it.savePersonnel(PersonnelRecord(name = "Interno prova")) }
        val controller = Robolectric.buildActivity(CollaboratorsActivity::class.java)
        controller.get().setTheme(theme)
        controller.setup()
        val root = controller.get().window.decorView
        waitFor { root.labels().any { it.text == artisan.name } }
        root.click("Interni")
        assertFalse(root.labels().any { it.text == artisan.name })
        root.click("Esterni")
        assertFalse(root.labels().any { it.text == "Interno prova" })
        root.click("Scheda")
        root.click("Paga")
        val pay = dialog()
        pay.fields().first().setText("125,50")
        pay.fields().last().setText("Lampade")
        pay.window!!.decorView.click("Cantiere: nessuno")
        val list = views(dialog().window!!.decorView).filterIsInstance<android.widget.ListView>().single()
        list.performItemClick(list.adapter.getView(1, null, list), 1, 1)
        pay.submit()
        waitFor { root.labels().any { it.text.contains("Lampade") } }
        fun choose(index: Int) {
            views(root).first { it.contentDescription?.startsWith("Pagamento ") == true }.performClick()
            val choices = (dialog() as AlertDialog).listView
            choices.performItemClick(choices.adapter.getView(index, null, choices), index, index.toLong())
        }
        choose(0)
        val edit = dialog()
        assertEquals("Lampade", edit.fields().last().text.toString())
        edit.fields().first().setText("145.50")
        edit.fields().last().setText("Prese")
        edit.submit()
        waitFor { root.labels().any { it.text.contains("Prese") } }
        FinanceStore(app).use {
            assertEquals(job.ge360Id, it.all().single().jobsiteId)
            assertEquals(145.50, it.all().single().amount, 0.0)
        }
        choose(1)
        dialog().submit()
        waitFor { root.labels().any { it.text == "Nessun pagamento registrato." } }
        FinanceStore(app).use { assertTrue(it.all().isEmpty()) }
        controller.pause().stop().destroy()
    }

    @Test fun recoverOldPaymentOnNarrowDarkScreen() {
        RuntimeEnvironment.setFontScale(1.6f)
        val person = PersonnelRecord(name = "Prova recupero", phone = "000")
        DailyStore(app).use { it.savePersonnel(person) }
        val (agreement, row) = PieceworkPay.build(person.ge360Id, PersonnelPayType.BODY, 80000, null,
            "Tinteggiatura", "", LocalDate.now(), "")
        CompensationStore(app).use {
            it.saveConfirmedAccrual(agreement, row)
            it.recordPayment(CompensationPaymentEventV1(java.util.UUID.randomUUID().toString(), row.ge360Id,
                CompensationPaymentKind.PAYMENT, 15000, LocalDate.now()))
        }
        val controller = Robolectric.buildActivity(CollaboratorsActivity::class.java)
        val activity = controller.get()
        activity.setTheme(theme)
        controller.setup()
        val root = activity.window.decorView
        val config = activity.resources.configuration
        assertEquals(320, config.screenWidthDp)
        assertEquals(1.6f, config.fontScale, 0.001f)
        assertEquals(android.content.res.Configuration.UI_MODE_NIGHT_YES,
            config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK)
        val label = "Pagamenti non ancora in Spese: 1 · registra"
        waitFor { root.labels().any { it.text == label } }
        fun spec(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * activity.resources.displayMetrics.density).toInt(),
            View.MeasureSpec.EXACTLY)
        root.measure(spec(320), spec(640))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        for (button in root.labels().filterIsInstance<android.widget.Button>().filter { it.isShown }) {
            val layout = requireNotNull(button.layout)
            assertTrue(button.text.toString(), button.width > 0 && button.height > 0)
            for (line in 0 until layout.lineCount) assertEquals(button.text.toString(), 0, layout.getEllipsisCount(line))
            assertTrue(button.text.toString(), layout.height <= button.height - button.compoundPaddingTop - button.compoundPaddingBottom)
        }
        root.click(label)
        dialog().submit()
        waitFor { root.labels().none { it.text == label } }
        FinanceStore(app).use { assertEquals(150.0, it.all().single().amount, 0.0) }
        assertEquals(0, PieceworkPay.registerMissing(app).registered)
        controller.pause().stop().destroy()
    }
}
