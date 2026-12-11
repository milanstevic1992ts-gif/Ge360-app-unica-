package it.edilmilan.ge360.agenda

import android.content.SharedPreferences
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID

internal class CalendarMirror(private val token: String, private val state: SharedPreferences,
    private val transport: ((String, String, JSONObject?, String?) -> Reply)? = null
) {
    data class Reply(val code: Int, val json: JSONObject)

    private fun request(method: String, path: String, data: JSONObject? = null, etag: String? = null): Reply {
        check(state.getBoolean("enabled", false))
        transport?.let { return it(method, path, data, etag) }
        val connection = URL("https://www.googleapis.com/calendar/v3/$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (etag != null) connection.setRequestProperty("If-Match", etag)
            if (data != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(data.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            return Reply(code, if (code in 200..299) connection.inputStream.bufferedReader().use {
                JSONObject(it.readText())
            } else JSONObject())
        } finally { connection.disconnect() }
    }

    fun publish(items: List<AgendaEntry>): String {
        val eligible = items.filter(::eligible)
        if (eligible.isEmpty()) return "Nessun appuntamento di lavoro da sincronizzare."
        val calendar = state.getString("calendar", null) ?: run {
            // A timeout after POST has an uncertain outcome. Never create again automatically.
            check(!state.getBoolean("creating", false))
            check(state.edit().putBoolean("creating", true).commit())
            val result = request("POST", "calendars", JSONObject().put("summary", "GE360"))
            if (result.code in 400..499) state.edit().remove("creating").commit()
            check(result.code in 200..299)
            result.json.getString("id").also {
                check(state.edit().putString("calendar", it).remove("creating").commit())
            }
        }
        val path = "calendars/" + URLEncoder.encode(calendar, "UTF-8") + "/events"
        var conflicts = 0
        for (item in eligible) if (!publishItem(path, item)) conflicts++
        return "Appuntamenti allineati: " + (eligible.size - conflicts) + ". Conflitti da verificare: " + conflicts + "."
    }

    private fun publishItem(path: String, item: AgendaEntry): Boolean {
        val id = UUID.fromString(item.id).toString().replace("-", "")
        val key = "etag_$id"
        val previous = state.getString(key, null)
        val remote = request("GET", "$path/$id")
        val payload = event(item)
        val saved = when (remote.code) {
            404 -> {
                if (previous != null) return false
                request("POST", path, payload.put("id", id))
            }
            410 -> return false
            200 -> {
                val row = remote.json
                if (row.optString("status") == "cancelled" ||
                    row.optJSONObject("extendedProperties")?.optJSONObject("private")?.optString("ge360Uuid") != item.id) return false
                val tag = row.getString("etag")
                if (previous != null && tag != previous) return false
                if (sameEvent(row, payload)) remote
                else if (previous == null) return false
                else request("PATCH", "$path/$id", payload, tag)
            }
            else -> error("Calendar unavailable")
        }
        if (saved.code in setOf(409, 412)) return false
        check(saved.code in 200..299)
        check(state.edit().putString(key, saved.json.getString("etag")).commit())
        return true
    }

    companion object {
        fun eligible(item: AgendaEntry) = item.kind == AgendaEntry.EVENT && item.scope == AgendaEntry.WORK &&
            !item.completed && item.dueAt > 0
        fun event(item: AgendaEntry): JSONObject {
            fun time(millis: Long) = JSONObject().put("dateTime", Instant.ofEpochMilli(millis).toString())
            val duration = item.durationMinutes.takeIf { it > 0 } ?: 30
            return JSONObject().put("summary", item.title).put("start", time(item.dueAt))
                .put("end", time(Math.addExact(item.dueAt, duration * 60000L)))
                .put("extendedProperties", JSONObject().put("private", JSONObject().put("ge360Uuid", item.id)))
        }
        fun sameEvent(a: JSONObject, b: JSONObject) = a.optString("summary") == b.optString("summary") &&
            listOf("start", "end").all { field ->
                runCatching { Instant.parse(a.getJSONObject(field).getString("dateTime")) ==
                    Instant.parse(b.getJSONObject(field).getString("dateTime")) }.getOrDefault(false)
            }
    }
}
