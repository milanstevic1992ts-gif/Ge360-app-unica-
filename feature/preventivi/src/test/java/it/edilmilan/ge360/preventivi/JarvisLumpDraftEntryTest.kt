package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.core.common.ui.geButton
import it.edilmilan.ge360.core.common.JarvisOperationalCommand
import it.edilmilan.ge360.core.common.ui.showJarvisCommandEntry
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class JarvisLumpDraftEntryTest {
    private fun fields(view: View): Sequence<EditText> = sequence {
        if (view is EditText) yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(fields(view.getChildAt(i)))
    }

    @Test fun recreationCancelsUnconfirmedCommandPreview() {
        val context = RuntimeEnvironment.getApplication()
        val command = JarvisOperationalCommand.parse("preventivo a corpo da 3.500,50 euro") as JarvisOperationalCommand.Estimate
        val controller = Robolectric.buildActivity(EstimatesActivity::class.java, EstimatesActivity.lumpDraftIntent(context, command))
        controller.get().setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
        controller.setup()
        val dialog = ShadowDialog.getLatestDialog()
        val input = fields(dialog.window!!.decorView).single { it.hint.toString() == "Nome lavorazione" }
        input.setText("Prova ricreazione")
        val saved = android.os.Bundle()
        controller.pause().saveInstanceState(saved).stop().destroy()
        val restored = Robolectric.buildActivity(EstimatesActivity::class.java, EstimatesActivity.lumpDraftIntent(context, command))
        restored.get().setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
        restored.create(saved).start().resume()
        assertEquals("Anteprima chiusa. Riapri Jarvis per preparare una nuova bozza.", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
        assertSame(dialog, ShadowDialog.getLatestDialog())
        val store = EstimateStore(context)
        try { assertTrue(store.list().isEmpty()) } finally { store.close() }
        restored.pause().stop().destroy()
    }

    @Test fun openingAndCancellingTwiceLeavesArchiveEmpty() {
        val context = RuntimeEnvironment.getApplication()
        for ((raw, expected) in listOf("3500" to "3500", "3.500,50" to "3500.50", "3500" to "3500")) {
            val host = Robolectric.buildActivity(EstimatesActivity::class.java)
            host.get().setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
            host.create().start()
            var intent: android.content.Intent? = null
            host.get().showJarvisCommandEntry { command ->
                intent = EstimatesActivity.lumpDraftIntent(context, command as JarvisOperationalCommand.Estimate)
            }
            val entry = ShadowDialog.getLatestDialog()
            fields(entry.window!!.decorView).single().setText("preventivo a corpo da $raw euro")
            entry.geButton(AlertDialog.BUTTON_POSITIVE)!!.performClick()
            host.stop().destroy()
            val controller = Robolectric.buildActivity(EstimatesActivity::class.java, requireNotNull(intent))
            controller.get().setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
            controller.create().start()
            val dialog = ShadowDialog.getLatestDialog()
            val inputs = fields(dialog.window!!.decorView).toList()
            val price = inputs.single { it.hint.toString() == "Prezzo €" }
            assertEquals(0, expected.toBigDecimal().compareTo(price.text.toString().replace(',', '.').toBigDecimal()))
            inputs.single { it.hint.toString() == "Nome lavorazione" }.setText("Prova sintetica")
            dialog.cancel()
            val store = EstimateStore(context)
            try {
                assertTrue(store.list().isEmpty())
            } finally {
                store.close()
            }
            controller.stop().destroy()
        }
    }
}
