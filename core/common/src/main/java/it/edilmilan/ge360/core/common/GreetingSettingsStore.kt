package it.edilmilan.ge360.core.common

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

/**
 * Passo 6 — dove stanno le impostazioni degli auguri e i rinvii di Natale e
 * Capodanno. Le impostazioni finiscono nel backup Clienti
 * (`ClientStore.exportJson`), i rinvii no: valgono al massimo tre giorni.
 *
 * [onChanged] viene cablato dall'app per riprogrammare la sveglia quando
 * cambiano orario o ricorrenze.
 */
object GreetingSettingsStore {
    private const val PREFS = "ge360_auguri"
    private const val FIXED = "fixed_days"
    private const val EASTER = "easter"
    private const val BIRTHDAYS = "birthdays"
    private const val ANNIVERSARIES = "anniversaries"
    private const val HOUR = "hour"
    private const val MINUTE = "minute"
    private const val ESTIMATE_ONLY = "include_estimate_only"
    private const val COLD_TENSE = "include_cold_tense"
    private const val SIGNATURE = "signature"
    private const val CARRIED = "carried"

    @Volatile var onChanged: ((Context) -> Unit)? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): GreetingSettings {
        val p = prefs(context)
        val defaults = GreetingSettings()
        return GreetingSettings(
            fixedDays = p.getString(FIXED, null)?.let { GreetingSettings.decodeFixedDays(it) } ?: defaults.fixedDays,
            easter = p.getBoolean(EASTER, defaults.easter),
            birthdays = p.getBoolean(BIRTHDAYS, defaults.birthdays),
            anniversaries = p.getBoolean(ANNIVERSARIES, defaults.anniversaries),
            hour = p.getInt(HOUR, defaults.hour).coerceIn(0, 23),
            minute = p.getInt(MINUTE, defaults.minute).coerceIn(0, 59),
            includeEstimateOnly = p.getBoolean(ESTIMATE_ONLY, defaults.includeEstimateOnly),
            includeColdOrTense = p.getBoolean(COLD_TENSE, defaults.includeColdOrTense),
            signature = p.getString(SIGNATURE, null)?.takeIf { it.isNotBlank() } ?: defaults.signature
        )
    }

    fun save(context: Context, settings: GreetingSettings) {
        check(prefs(context).edit()
            .putString(FIXED, settings.encodeFixedDays())
            .putBoolean(EASTER, settings.easter)
            .putBoolean(BIRTHDAYS, settings.birthdays)
            .putBoolean(ANNIVERSARIES, settings.anniversaries)
            .putInt(HOUR, settings.hour.coerceIn(0, 23))
            .putInt(MINUTE, settings.minute.coerceIn(0, 59))
            .putBoolean(ESTIMATE_ONLY, settings.includeEstimateOnly)
            .putBoolean(COLD_TENSE, settings.includeColdOrTense)
            .putString(SIGNATURE, settings.signature.trim().ifBlank { GreetingMessage.DEFAULT_SIGNATURE })
            .commit()) { "Impostazioni auguri non salvate" }
        runCatching { onChanged?.invoke(context.applicationContext) }
    }

    /** Rinvii ancora validi: "natale:2026" → ultimo giorno in lista. */
    fun carried(context: Context): Map<String, LocalDate> =
        prefs(context).getString(CARRIED, "").orEmpty().split(';').mapNotNull { row ->
            val parts = row.split('=')
            if (parts.size != 2) null else runCatching { parts[0] to LocalDate.parse(parts[1]) }.getOrNull()
        }.toMap()

    /** "Rimanda a domani": la ricorrenza resta in lista anche domani (entro 3 giorni). */
    fun postpone(context: Context, occasion: GreetingOccasion, today: LocalDate) {
        require(GreetingCalendar.canPostpone(occasion, today)) { "Si può rimandare solo Natale o Capodanno, entro 3 giorni" }
        val next = carried(context).filterValues { !it.isBefore(today) } +
            (GreetingCalendar.carryKey(occasion) to today.plusDays(1))
        check(prefs(context).edit().putString(CARRIED, next.entries.joinToString(";") { "${it.key}=${it.value}" }).commit()) {
            "Rinvio non salvato"
        }
    }

    fun exportJson(context: Context): JSONObject {
        val s = load(context)
        return JSONObject()
            .put("fixedDays", s.encodeFixedDays())
            .put("easter", s.easter)
            .put("birthdays", s.birthdays)
            .put("anniversaries", s.anniversaries)
            .put("hour", s.hour)
            .put("minute", s.minute)
            .put("includeEstimateOnly", s.includeEstimateOnly)
            .put("includeColdOrTense", s.includeColdOrTense)
            .put("signature", s.signature)
    }

    fun importJson(context: Context, o: JSONObject) {
        val d = GreetingSettings()
        save(context, GreetingSettings(
            fixedDays = GreetingSettings.decodeFixedDays(o.optString("fixedDays", d.encodeFixedDays())),
            easter = o.optBoolean("easter", d.easter),
            birthdays = o.optBoolean("birthdays", d.birthdays),
            anniversaries = o.optBoolean("anniversaries", d.anniversaries),
            hour = o.optInt("hour", d.hour),
            minute = o.optInt("minute", d.minute),
            includeEstimateOnly = o.optBoolean("includeEstimateOnly", d.includeEstimateOnly),
            includeColdOrTense = o.optBoolean("includeColdOrTense", d.includeColdOrTense),
            signature = o.optString("signature", d.signature)
        ))
    }
}
