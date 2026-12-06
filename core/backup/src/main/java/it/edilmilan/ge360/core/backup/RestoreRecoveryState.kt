package it.edilmilan.ge360.core.backup

import android.content.Context
import android.system.Os
import android.system.OsConstants
import java.io.File

object RestoreRecoveryState {
    fun journal(context: Context) =
        RestoreRecoveryJournal(File(context.applicationContext.filesDir, "ge360-restore-recovery")) { directory ->
            val fd = Os.open(directory.absolutePath, OsConstants.O_RDONLY, 0)
            try {
                // O_DIRECTORY is not exposed by the Android SDK. Verify the opened
                // descriptor itself before syncing; errors still propagate.
                check(OsConstants.S_ISDIR(Os.fstat(fd).st_mode)) { "Registro recupero non è una directory" }
                Os.fsync(fd)
            } finally {
                Os.close(fd)
            }
        }

    // Unreadable state is treated as pending, not as permission to use data.
    fun hasPending(context: Context): Boolean =
        runCatching { journal(context).hasPending() }.getOrDefault(true)
}
