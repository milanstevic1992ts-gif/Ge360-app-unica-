package it.edilmilan.ge360

import android.content.Context
import androidx.appcompat.app.AlertDialog
import it.edilmilan.ge360.centrocantiere.OperationsCategory
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.QuickCapturePolicy
import it.edilmilan.ge360.centrocantiere.QuickCaptureRequest
import it.edilmilan.ge360.centrocantiere.OperationsQuickTaskDialog

/** Home and Jarvis adapt their read snapshot to the single shared task composer. */
internal class QuickCaptureDialog(
    private val context: Context,
    private val read: OperationsBoardRead,
    private val preferredScope: String?,
    private val defaultCategory: OperationsCategory = OperationsCategory.GENERAL,
    private val allowedCategories: Set<OperationsCategory> = OperationsCategory.values().toSet(),
    private val initialTitle: String = "",
    private val submit: (QuickCaptureRequest, (Result<Unit>) -> Unit) -> Unit
) {
    fun show(): AlertDialog = OperationsQuickTaskDialog(context,
        listOf(QuickCapturePolicy.GENERAL_SCOPE to "Attività aziendale generale") +
            read.jobs.filter { it.ge360Id.isNotBlank() && it.ge360Id != QuickCapturePolicy.GENERAL_SCOPE && it.status!=JobsiteStore.STATUS_ARCHIVED && it.status!=JobsiteStore.STATUS_COMPLETED }
                .distinctBy { it.ge360Id }.map { it.ge360Id to it.displayTitle() },
        read.suggestions,preferredScope,defaultCategory=defaultCategory,
        allowedCategories=allowedCategories,initialTitle=initialTitle,submit=submit).show()
}
