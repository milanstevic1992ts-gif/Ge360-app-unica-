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

/**
 * Single route table for primary module tabs and explicit creation actions.
 * Constructing an intent never creates, changes or saves business records.
 */
internal object SmartNavigation {
    enum class Route {
        JOBSITES, ESTIMATES, FLOOR_PLANS,
        NEW_JOBSITE, NEW_ESTIMATE, NEW_FLOOR_PLAN, NEW_EXPENSE, NEW_INCOME,
        SCAN, NOTE, TASK, APPOINTMENT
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

    fun tabRoute(id: Int): Route? = when (id) {
        R.id.nav_cantieri -> Route.JOBSITES
        R.id.nav_preventivi -> Route.ESTIMATES
        R.id.nav_rilievi -> Route.FLOOR_PLANS
        else -> null
    }

    fun intent(context: Context, route: Route): Intent = when (route) {
        Route.JOBSITES -> Intent(context, JobsitesActivity::class.java)
        Route.ESTIMATES -> Intent(context, EstimatesActivity::class.java)
        Route.FLOOR_PLANS -> Intent(context, FloorPlansActivity::class.java)
        Route.NEW_JOBSITE -> Intent(context, JobsitesActivity::class.java)
            .putExtra(JobsitesActivity.EXTRA_CREATE_NEW, true)
        Route.NEW_ESTIMATE -> Intent(context, EstimatesActivity::class.java)
            .putExtra(EstimatesActivity.EXTRA_CREATE_NEW, true)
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
