package it.edilmilan.ge360.core.backup

import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.File

object RestoreRecoveryState {
    fun journal(context: Context) =
        RestoreRecoveryJournal(File(context.applicationContext.filesDir, "ge360-restore-recovery")) { directory ->
            val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY or OsConstants.O_DIRECTORY, 0)
            try {
                Os.fsync(fd)
            } finally {
                Os.close(fd)
            }
        }

    // Unreadable state is treated as pending, not as permission to use data.
    fun hasPending(context: Context): Boolean =
        runCatching { journal(context).hasPending() }.getOrDefault(true)
}
