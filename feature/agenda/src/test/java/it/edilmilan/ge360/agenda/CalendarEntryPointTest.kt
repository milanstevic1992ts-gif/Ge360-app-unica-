package it.edilmilan.ge360.agenda

import it.edilmilan.ge360.core.common.ui.geButton
import android.content.Context
import android.os.Looper
import android.content.res.Configuration
import android.widget.LinearLayout
import android.widget.ScrollView
import org.robolectric.RuntimeEnvironment
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.R as CommonR
import org.robolectric.Shadows.shadowOf
import android.content.DialogInterface
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CalendarEntryPointTest {
    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
    }

    @Test
    @Config(qualifiers = "w360dp-notnight")
    fun newNoteInLightThemeWithLargeText() = verifyNewNote(Configuration.UI_MODE_NIGHT_NO)

    @Test
    @Config(qualifiers = "w360dp-night")
    fun newNoteInDarkThemeWithLargeText() = verifyNewNote(Configuration.UI_MODE_NIGHT_YES)

    private fun verifyNewNote(expectedMode: Int) {
        RuntimeEnvironment.setFontScale(2f)
        val controller = Robolectric.buildActivity(AgendaActivity::class.java)
        val activity = controller.get()
        activity.setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
        controller.create().start()
        val config = activity.resources.configuration
        assertEquals(expectedMode, config.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        assertEquals(2f, config.fontScale, 0.001f)
        val create = descendants(activity.window.decorView).filterIsInstance<TextView>()
            .first { it.text == "+ Nuova nota" }
        assertEquals(LinearLayout.VERTICAL, (create.parent as LinearLayout).orientation)
        assertTrue(create.minimumHeight >= GeTouch.COMFORTABLE * activity.resources.displayMetrics.density - 1)
        create.performClick()
        val dialog = ShadowDialog.getLatestDialog()
        shadowOf(Looper.getMainLooper()).idle()
        val views = descendants(dialog.window!!.decorView).toList()
        for (label in listOf("Titolo", "Dettagli (facoltativi)")) {
            val caption = views.filterIsInstance<TextView>().single { it.text == label }
            assertEquals(activity.getColor(CommonR.color.ge360_text_secondary), caption.currentTextColor)
            assertEquals(GeType.CAPTION * activity.resources.displayMetrics.density * config.fontScale,
                caption.textSize, 1f)
            assertTrue(views.filterIsInstance<ScrollView>().any { scroll ->
                descendants(scroll).any { it === caption }
            })
            val target = caption.labelFor
            val field = views.filterIsInstance<android.widget.EditText>().single { it.id == target }
            assertTrue(field.minimumHeight >= 48 * activity.resources.displayMetrics.density - 1)
            if (label == "Titolo") {
                dialog.geButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
                assertEquals("Inserisci un testo", field.error.toString())
                assertTrue(dialog.isShowing)
            }
        }
        dialog.dismiss()
        controller.stop().destroy()
    }

    @Test fun agendaShowsOptInAndDisconnectKeepsLocalAppointment() {
        val controller = Robolectric.buildActivity(AgendaActivity::class.java)
        val activity = controller.get()
        activity.setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar)
        controller.create().start()
        val item = AgendaEntry(title = "Prova sintetica", kind = AgendaEntry.EVENT, dueAt = 3600000)
        val store = AgendaStore(activity)
        store.save(item)
        val entry = descendants(activity.window.decorView).filterIsInstance<TextView>().first { it.text == "Google Calendar" }
        val preferences = activity.getSharedPreferences("calendar-link", Context.MODE_PRIVATE)
        fun dialog() = ShadowDialog.getLatestDialog()
        entry.performClick()
        assertEquals("Attiva e sincronizza", dialog().geButton(DialogInterface.BUTTON_POSITIVE)!!.text.toString())
        dialog().geButton(DialogInterface.BUTTON_NEGATIVE)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(preferences.getBoolean("enabled", false))
        preferences.edit().putBoolean("enabled", true).commit()
        entry.performClick()
        dialog().geButton(DialogInterface.BUTTON_NEUTRAL)!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(preferences.getBoolean("enabled", true))
        assertTrue(store.list().any { it.id == item.id && it.title == item.title })
        controller.stop().destroy()
    }
}
