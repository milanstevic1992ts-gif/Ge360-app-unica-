package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import it.edilmilan.ge360.agenda.AgendaActivity
import it.edilmilan.ge360.agenda.AgendaEntry
import it.edilmilan.ge360.cantieri.JobsitesActivity
import it.edilmilan.ge360.planimetrie.FloorPlansActivity
import it.edilmilan.ge360.preventivi.EstimatesActivity
import it.edilmilan.ge360.scanner.ScannerActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.giornata.DailyWorkActivity
import it.edilmilan.ge360.giornata.CompensationActivity
import it.edilmilan.ge360.giornata.CollaboratorsActivity
import it.edilmilan.ge360.giornata.ExternalCollaboratorsActivity
import it.edilmilan.ge360.giornata.JobsiteLaborActivity
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.centrocantiere.JobsiteHubActivity
import it.edilmilan.ge360.agenda.OperationalDayActivity
import it.edilmilan.ge360.agenda.OperationsPlanningActivity
import it.edilmilan.ge360.agenda.WeeklySitePlannerActivity
import it.edilmilan.ge360.attrezzi.ToolsHubActivity
import it.edilmilan.ge360.jarvis.JarvisActivity
import it.edilmilan.ge360.backup.BackupActivity
import it.edilmilan.ge360.fisco.FiscalActivity
import it.edilmilan.ge360.marketing.MarketingActivity
import it.edilmilan.ge360.messaggi.MessagesActivity

/**
 * Single route table for primary module tabs and explicit creation actions.
 * Constructing an intent never creates, changes or saves business records.
 */
internal object SmartNavigation {
    enum class Route {
        JOBSITES, ESTIMATES, FLOOR_PLANS,
        NEW_JOBSITE, NEW_ESTIMATE, NEW_FLOOR_PLAN, NEW_EXPENSE, NEW_INCOME,
        SCAN, NOTE, TASK, APPOINTMENT,
        CLIENTS, EXPENSES, PERSONNEL, HOURS, GALLERY, AGENDA, CALENDAR, DOCUMENTS, TOOLS, JARVIS, BACKUP,
        COLLABORATORS, EXTERNAL, WEEK_PLAN, DAY_PLAN, FISCAL, MARKETING, MESSAGES, DIAGNOSTICS,
        JOBSITE_HUB, JOBSITE_LABOR, SCAN_RECEIPT
    }

    data class QuickAction(val label: String, val route: Route)

    val quickActions = listOf(
        QuickAction("Nuovo preventivo", Route.NEW_ESTIMATE),
        QuickAction("Nuovo cantiere", Route.NEW_JOBSITE),
        QuickAction("Nuovo rilievo", Route.NEW_FLOOR_PLAN),
        QuickAction("Registra spesa", Route.NEW_EXPENSE),
        QuickAction("Registra entrata", Route.NEW_INCOME),
        QuickAction("Scansiona documento", Route.SCAN),
        QuickAction("Nota veloce", Route.NOTE),
        QuickAction("Attività", Route.TASK),
        QuickAction("Appuntamento", Route.APPOINTMENT)
    )

    data class Destination(val label: String, val aliases: String, val route: Route)
    val destinations = listOf(
        Destination("Cantieri", "lavori commesse centro cantiere", Route.JOBSITES),
        Destination("Preventivi", "offerte prezzario computo", Route.ESTIMATES),
        Destination("Rilievi", "misure planimetrie", Route.FLOOR_PLANS),
        Destination("Clienti", "contatti rubrica crm", Route.CLIENTS),
        Destination("Spese", "uscite entrate scontrini costi", Route.EXPENSES),
        Destination("Personale e paghe", "dipendenti compensi cottimo stipendi squadra", Route.PERSONNEL),
        Destination("Giornata e ore", "timer rapportino manodopera", Route.HOURS),
        Destination("Foto", "galleria immagini", Route.GALLERY),
        Destination("Calendario", "agenda appuntamenti mese settimana giorno scadenze squadra", Route.CALENDAR),
        Destination("Note e attività", "agenda taccuino appunti promemoria", Route.AGENDA),
        Destination("Scanner e documenti", "fatture pdf ocr fir", Route.DOCUMENTS),
        Destination("Attrezzi e materiali", "magazzino furgone", Route.TOOLS),
        Destination("Jarvis", "assistente ia", Route.JARVIS),
        Destination("Backup", "ripristino sicurezza", Route.BACKUP),
        Destination("Collaboratori", "squadra dipendenti operai pagamenti settimana promemoria", Route.COLLABORATORS),
        Destination("Collaboratori esterni", "artigiani idraulici elettricisti subappalti", Route.EXTERNAL),
        Destination("Settimana cantieri", "calendario squadre pianificazione", Route.WEEK_PLAN),
        Destination("La mia giornata", "priorità oggi impegni", Route.DAY_PLAN),
        Destination("Fisco", "regimi simulazioni", Route.FISCAL),
        Destination("Marketing", "lead seo", Route.MARKETING),
        Destination("Messaggi", "template prompt", Route.MESSAGES),
        Destination("Diagnostica", "integrità sistema", Route.DIAGNOSTICS),
        Destination("Scansiona scontrino", "foto ricevuta nuova spesa", Route.SCAN_RECEIPT)
    )

    val jobsiteActions = listOf(
        QuickAction("Apri centro cantiere", Route.JOBSITE_HUB),
        QuickAction("Registra spesa", Route.NEW_EXPENSE),
        QuickAction("Scansiona scontrino", Route.SCAN_RECEIPT),
        QuickAction("Scansiona documento", Route.SCAN),
        QuickAction("Ore e squadra", Route.JOBSITE_LABOR),
        QuickAction("Preventivi", Route.ESTIMATES),
        QuickAction("Nuovo preventivo", Route.NEW_ESTIMATE),
        QuickAction("Foto", Route.GALLERY),
        QuickAction("Compensi", Route.PERSONNEL),
        QuickAction("Registro spese", Route.EXPENSES),
        QuickAction("Nota", Route.NOTE),
        QuickAction("Attività", Route.TASK)
    )

    fun acceptsJobsite(route: Route): Boolean = jobsiteActions.any { it.route == route }

    fun jobsiteIntent(context: Context, route: Route, uuid: String): Intent {
        require(uuid.isNotBlank() && acceptsJobsite(route)) { "Contesto cantiere non valido" }
        return intent(context, route).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, uuid)
    }

    fun tabRoute(id: Int): Route? = when (id) {
        R.id.nav_cantieri -> Route.JOBSITES
        R.id.nav_preventivi -> null // Dashboard interna. Archivio disponibile da Tutti i preventivi.
        R.id.nav_rilievi -> Route.FLOOR_PLANS
        else -> null
    }

    fun intent(context: Context, route: Route): Intent = when (route) {
        Route.CLIENTS -> Intent(context, ClientsActivity::class.java)
        Route.EXPENSES -> Intent(context, ExpensesActivity::class.java)
        Route.PERSONNEL -> Intent(context, CompensationActivity::class.java)
        Route.HOURS -> Intent(context, DailyWorkActivity::class.java)
        Route.GALLERY -> Intent(context, GalleryActivity::class.java)
        Route.AGENDA -> Intent(context, AgendaActivity::class.java)
        Route.CALENDAR -> Intent(context, OperationsPlanningActivity::class.java)
        Route.DOCUMENTS -> Intent(context, ScannerActivity::class.java)
        Route.TOOLS -> Intent(context, ToolsHubActivity::class.java)
        Route.JARVIS -> Intent(context, JarvisActivity::class.java)
        Route.BACKUP -> Intent(context, BackupActivity::class.java)
        Route.COLLABORATORS -> Intent(context, CollaboratorsActivity::class.java)
        Route.EXTERNAL -> Intent(context, ExternalCollaboratorsActivity::class.java)
        Route.WEEK_PLAN -> Intent(context, WeeklySitePlannerActivity::class.java)
        Route.DAY_PLAN -> Intent(context, OperationalDayActivity::class.java)
        Route.FISCAL -> Intent(context, FiscalActivity::class.java)
        Route.MARKETING -> Intent(context, MarketingActivity::class.java)
        Route.MESSAGES -> Intent(context, MessagesActivity::class.java)
        Route.DIAGNOSTICS -> Intent(context, DiagnosticsActivity::class.java)
        Route.JOBSITE_HUB -> Intent(context, JobsiteHubActivity::class.java)
        Route.JOBSITE_LABOR -> Intent(context, JobsiteLaborActivity::class.java)
        Route.SCAN_RECEIPT -> Intent(Ge360Contracts.ACTION_SCAN_EXPENSE).setPackage(context.packageName)
        Route.JOBSITES -> Intent(context, JobsitesActivity::class.java)
        Route.ESTIMATES -> Intent(context, EstimatesActivity::class.java)
        Route.FLOOR_PLANS -> Intent(context, FloorPlansActivity::class.java)
        Route.NEW_JOBSITE -> Intent(context, JobsitesActivity::class.java)
            .putExtra(JobsitesActivity.EXTRA_CREATE_NEW, true)
        Route.NEW_ESTIMATE -> it.edilmilan.ge360.preventivi.SimpleEstimateActivity.newIntent(context)
        Route.NEW_FLOOR_PLAN -> Intent(context, FloorPlansActivity::class.java)
            .putExtra(FloorPlansActivity.EXTRA_CREATE_NEW, true)
        Route.NEW_EXPENSE -> Intent(context, ExpensesActivity::class.java)
            .putExtra(ExpensesActivity.EXTRA_NEW_EXPENSE, true)
        Route.NEW_INCOME -> Intent(context, ExpensesActivity::class.java)
            .putExtra(ExpensesActivity.EXTRA_NEW_EXPENSE, true)
            .putExtra(ExpensesActivity.EXTRA_AS_INCOME, true)
        Route.SCAN -> Intent(context, ScannerActivity::class.java)
            .putExtra(ScannerActivity.EXTRA_SCAN_NOW, true)
        Route.NOTE -> Intent(context, AgendaActivity::class.java)
            .putExtra(AgendaActivity.EXTRA_CREATE_KIND, AgendaEntry.NOTE)
        Route.TASK -> Intent(context, AgendaActivity::class.java)
            .putExtra(AgendaActivity.EXTRA_CREATE_KIND, AgendaEntry.TASK)
        Route.APPOINTMENT -> Intent(context, AgendaActivity::class.java)
            .putExtra(AgendaActivity.EXTRA_CREATE_KIND, AgendaEntry.EVENT)
    }
}
