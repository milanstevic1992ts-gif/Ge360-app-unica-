package it.edilmilan.ge360.agenda

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.clienti.ClientsActivity
import it.edilmilan.ge360.core.common.Ge360Contracts

/** What a person needs in front of an appointment: who, where, how to call. */
internal data class LinkedContact(
    val clientName: String = "", val phone: String = "", val address: String = "", val siteTitle: String = ""
) {
    val summary: String get() = listOf(clientName, siteTitle).filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

/** Read-only names resolved from Clienti and Cantieri. Nothing is copied into Agenda. */
internal class ContactBook(clients: List<ClientRecord>, jobs: List<JobsiteRecord>) {
    private val clientsById = clients.filter { it.ge360Id.isNotBlank() }.associateBy { it.ge360Id }
    private val jobsById = jobs.filter { it.ge360Id.isNotBlank() }.associateBy { it.ge360Id }

    fun of(clientUuid: String, jobsiteUuid: String): LinkedContact {
        val job = jobsById[jobsiteUuid]
        val client = clientsById[clientUuid] ?: job?.let { clientsById[it.clientGe360Id] }
        return LinkedContact(
            clientName = client?.fullName() ?: job?.clientName?.trim().orEmpty(),
            phone = client?.phone?.trim().orEmpty(),
            // The work happens at the jobsite: its address wins over the client's home.
            address = job?.address?.trim()?.ifBlank { null } ?: client?.address?.trim().orEmpty(),
            siteTitle = job?.displayTitle().orEmpty()
        )
    }

    companion object {
        val EMPTY = ContactBook(emptyList(), emptyList())

        fun read(context: Context): ContactBook {
            val clientStore = ClientStore(context)
            val clients = try { clientStore.search() } finally { clientStore.close() }
            val jobStore = JobsiteStore(context)
            val jobs = try { jobStore.list() } finally { jobStore.close() }
            return ContactBook(clients, jobs)
        }
    }
}

/** External actions: each one opens the phone's own app, nothing starts by itself. */
internal object ContactActions {
    fun dial(activity: Activity, phone: String) =
        launch(activity, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))), "Telefono non disponibile")

    fun whatsapp(activity: Activity, phone: String) {
        val number = ClientStore.normalizePhone(phone)
        // wa.me needs the country code: an Italian mobile saved without it starts with 3.
        val full = if (number.startsWith("+")) number.drop(1)
            else if (number.startsWith("3") && number.length in 9..10) "39$number" else number
        launch(activity, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$full")), "WhatsApp non disponibile")
    }

    fun navigate(activity: Activity, address: String) =
        launch(activity, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address))), "Nessuna app di mappe disponibile")

    private fun launch(activity: Activity, intent: Intent, failure: String) {
        runCatching { activity.startActivity(intent) }
            .onFailure { Toast.makeText(activity, failure, Toast.LENGTH_LONG).show() }
    }
}

/** A deadline is edited only in the screen that owns it. */
internal fun Activity.openAgendaSource(source: AgendaSourceDeadline) {
    val destination = if (source.sourceType == AgendaSourceDeadline.CLIENT_FACT) {
        Intent(this, ClientsActivity::class.java).putExtra(Ge360Contracts.EXTRA_CLIENT_ID, source.clientGe360Id)
    } else Intent(Ge360Contracts.ACTION_OPEN_JOBSITE).setPackage(packageName)
        .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, source.jobsiteGe360Id)
    if (destination.resolveActivity(packageManager) != null) startActivity(destination)
    else Toast.makeText(this, "Scheda originale non disponibile in questa versione", Toast.LENGTH_LONG).show()
}
