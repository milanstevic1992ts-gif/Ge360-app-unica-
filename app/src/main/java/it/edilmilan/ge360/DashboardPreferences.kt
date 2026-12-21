package it.edilmilan.ge360

import android.content.Context

/** Presentation preferences only. No business records or identifiers are stored. */
internal object DashboardPolicy {
    enum class Shortcut(val label: String, val route: SmartNavigation.Route, val hint: String) {
        HOURS("Ore", SmartNavigation.Route.HOURS, "Timer e rapportino"),
        EXPENSE("Spesa", SmartNavigation.Route.NEW_EXPENSE, "Personale o azienda"),
        RECEIPT("Scontrino", SmartNavigation.Route.SCAN_RECEIPT, "Foto dello scontrino"),
        NOTE("Nota veloce", SmartNavigation.Route.NOTE, "Appunto o promemoria"),
        ESTIMATE("Preventivo", SmartNavigation.Route.NEW_ESTIMATE, "Nuovo preventivo"),
        SURVEY("Rilievo", SmartNavigation.Route.NEW_FLOOR_PLAN, "Misure in cantiere"),
        PHOTO("Foto", SmartNavigation.Route.GALLERY, "Prima, durante, dopo"),
        SCAN("Scansiona", SmartNavigation.Route.SCAN, "DDT, fattura, FIR"),
        PERSONNEL("Personale", SmartNavigation.Route.PERSONNEL, "Squadra e paghe"),
        AGENDA("Note e attività", SmartNavigation.Route.AGENDA, "Taccuino"),
        CALENDAR("Calendario", SmartNavigation.Route.CALENDAR, "Appuntamenti e lavori")
    }
    const val MAX_SHORTCUTS = 4
    /** The four everyday gestures on site: hours, photos, an expense, a document. */
    val defaults = listOf(Shortcut.HOURS, Shortcut.PHOTO, Shortcut.EXPENSE, Shortcut.SCAN)
    data class Layout(val shortcuts: List<Shortcut> = defaults,
                      val showTeam: Boolean = true, val showJarvis: Boolean = false,
                      val showOrganization: Boolean = false)
    fun parse(value: String?): List<Shortcut> {
        if (value == null) return defaults
        val valid = value.split(",").mapNotNull { name -> Shortcut.values().firstOrNull { it.name == name } }
            .distinct().take(MAX_SHORTCUTS)
        return valid.ifEmpty { defaults }
    }

    /** Stable order from the user's selection, no silent replacement when the limit is reached. */
    fun toggle(current: List<Shortcut>, item: Shortcut, checked: Boolean): List<Shortcut> =
        if (!checked) current.filterNot { it == item }
        else if (item in current || current.size >= MAX_SHORTCUTS) current
        else current + item
}

internal class DashboardPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("ge360_dashboard_ui_v1", Context.MODE_PRIVATE)
    fun load() = DashboardPolicy.Layout(
        DashboardPolicy.parse(prefs.getString("shortcuts", null)),
        prefs.getBoolean("team", true), prefs.getBoolean("jarvis", false),
        prefs.getBoolean("organization", false))
    fun save(layout: DashboardPolicy.Layout) {
        prefs.edit().putString("shortcuts", layout.shortcuts.joinToString(",") { it.name })
            .putBoolean("team", layout.showTeam).putBoolean("jarvis", layout.showJarvis)
            .putBoolean("organization", layout.showOrganization).apply()
    }
}
