package it.edilmilan.ge360.backup

/** Outcomes are independent: a valid local ZIP is not proof of an external copy. */
internal enum class BackupDestination {
    NOT_CONFIGURED, COPIED, FAILED, INTERRUPTED, PROTECTION_REQUIRED
}

internal fun automaticBackupStatus(
    drive: BackupDestination,
    persistentLocal: BackupDestination,
    skippedPhotos: Int
): String {
    val complete = skippedPhotos == 0 &&
        listOf(drive, persistentLocal).all {
            it == BackupDestination.COPIED || it == BackupDestination.NOT_CONFIGURED
        }
    fun label(value: BackupDestination): String = when (value) {
        BackupDestination.NOT_CONFIGURED -> "non configurato"
        BackupDestination.COPIED -> "OK"
        BackupDestination.FAILED -> "ERRORE"
        BackupDestination.INTERRUPTED -> "interrotto"
        BackupDestination.PROTECTION_REQUIRED -> "bloccato: attiva cifratura"
    }
    return buildString {
        append(if (complete) "Backup automatico riuscito" else "Backup automatico parziale")
        append(" · Archivio interno: OK")
        append(" · Cartella telefono: ").append(label(persistentLocal))
        append(" · Drive: ").append(label(drive))
        if (skippedPhotos > 0) append(" · Foto saltate: ").append(skippedPhotos)
    }
}
