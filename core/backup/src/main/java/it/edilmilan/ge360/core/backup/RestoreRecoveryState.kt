package it.edilmilan.ge360.core.backup

import android.content.Context
import java.io.File

object RestoreRecoveryState {
    fun journal(context: Context) =
        RestoreRecoveryJournal(File(context.applicationContext.filesDir, "ge360-restore-recovery"))

    // Unreadable state is treated as pending, not as permission to use data.
    fun hasPending(context: Context): Boolean =
        runCatching { journal(context).hasPending() }.getOrDefault(true)
}
