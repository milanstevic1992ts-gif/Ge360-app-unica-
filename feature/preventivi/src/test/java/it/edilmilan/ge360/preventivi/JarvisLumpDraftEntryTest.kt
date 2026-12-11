package it.edilmilan.ge360.preventivi

import android.content.Intent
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

    @Test fun openingAndCancellingTwiceLeavesArchiveEmpty() {
        val context = RuntimeEnvironment.getApplication()
        val intent = Intent(context, EstimatesActivity::class.java)
            .putExtra(EstimatesActivity.EXTRA_LUMP_DRAFT, true)
        repeat(2) {
            val controller = Robolectric.buildActivity(EstimatesActivity::class.java, intent)
            controller.get().setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
            controller.create().start()
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            val inputs = fields(dialog.window!!.decorView).toList()
            val price = inputs.single { it.hint.toString() == "Prezzo €" }
            assertTrue(price.text.isEmpty())
            inputs.single { it.hint.toString() == "Nome lavorazione" }.setText("Prova sintetica")
            price.setText("3500")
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
