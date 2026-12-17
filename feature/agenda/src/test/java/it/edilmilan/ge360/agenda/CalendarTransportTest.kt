package it.edilmilan.ge360.agenda

import android.content.Context
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CalendarTransportTest {
    @Test fun retryUpdateConflictRevocationAndOfflineUse() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("mirror", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).commit()
        val item = AgendaEntry(kind = AgendaEntry.EVENT, title = "Prova", dueAt = 3600000)
        var event: JSONObject? = null
        var calendars = 0
        var inserts = 0
        var patches = 0
        var calls = 0
        val mirror = CalendarMirror("synthetic", prefs) { method, path, data, tag ->
            calls++
            when {
                path == "calendars" -> {
                    calendars++
                    CalendarMirror.Reply(200, JSONObject().put("id", "dedicated"))
                }
                method == "POST" -> {
                    assertEquals("calendars/dedicated/events", path)
                    inserts++
                    event = data!!.put("etag", "one")
                    CalendarMirror.Reply(200, event!!)
                }
                method == "GET" -> CalendarMirror.Reply(if (event == null) 404 else 200, event ?: JSONObject())
                method == "PATCH" -> {
                    assertEquals("one", tag)
                    patches++
                    event = data!!.put("etag", "two")
                    CalendarMirror.Reply(200, event!!)
                }
                else -> error("Unexpected request")
            }
        }
        mirror.publish(listOf(item))
        mirror.publish(listOf(item))
        val moved = item.copy(dueAt = 7200000)
        mirror.publish(listOf(moved))
        event!!.put("etag", "external")
        assertTrue(mirror.publish(listOf(moved)).endsWith("1."))
        assertEquals(1, calendars)
        assertEquals(1, inserts)
        assertEquals(1, patches)
        val before = calls
        prefs.edit().putBoolean("enabled", false).commit()
        assertTrue(runCatching { mirror.publish(listOf(moved)) }.isFailure)
        assertEquals(before, calls)
    }
}
