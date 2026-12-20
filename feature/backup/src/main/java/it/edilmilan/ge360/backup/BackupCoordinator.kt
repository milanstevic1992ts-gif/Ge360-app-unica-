package it.edilmilan.ge360.backup

import android.content.Context
import android.net.Uri
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.attrezzi.MaterialInventoryStore
import it.edilmilan.ge360.attrezzi.MaterialPlanStore
import it.edilmilan.ge360.attrezzi.MaterialDocumentEvidenceStoreV13
import it.edilmilan.ge360.attrezzi.MaterialCostStoreV15
import it.edilmilan.ge360.attrezzi.MaterialCostRulesV15
import it.edilmilan.ge360.attrezzi.MaterialReconciliationRulesV14
import it.edilmilan.ge360.attrezzi.CustomWorkPackStore
import it.edilmilan.ge360.attrezzi.VanPreparationStore
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteArchiveStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.backup.BackupArchive
import it.edilmilan.ge360.core.backup.BackupOperationGate
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import it.edilmilan.ge360.core.backup.BackupEntrySource
import it.edilmilan.ge360.core.backup.BackupFileInfo
import it.edilmilan.ge360.core.backup.EncryptedBackupV8
import it.edilmilan.ge360.core.backup.BackupPassphraseStoreV8
import it.edilmilan.ge360.galleria.GalleryArchive
import it.edilmilan.ge360.galleria.GalleryPhoto
import it.edilmilan.ge360.galleria.GalleryStore
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.CompensationStore
import it.edilmilan.ge360.messaggi.TemplateStore
import it.edilmilan.ge360.planimetrie.FloorPlanStore
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.MetricAgreementFilesV5
import it.edilmilan.ge360.preventivi.MetricAgreementAttachmentV5
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.EstimateRoomStore
import it.edilmilan.ge360.preventivi.PreventiviCustomizationStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.InvoiceAllocationStore
import it.edilmilan.ge360.scanner.FirStore
import it.edilmilan.ge360.scanner.ScannerDocument
import it.edilmilan.ge360.scanner.ToolWarrantyArchive
import it.edilmilan.ge360.spese.FinanceStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

class BackupCoordinator(private val context: Context) {
    val archive = BackupArchive(context)
    private val preflight = BackupRestorePreflight(context, archive)

    data class CreateResult(
        val info: BackupFileInfo,
        val copiedToDrive: Boolean,
        val galleryFilesIncluded: Int,
        val galleryFilesSkipped: Int,
        val scannerFilesIncluded: Int
    )

    data class RestoreResult(
        val counts: Map<String, Int>,
        val scannerFiles: Int,
        val galleryFiles: Int,
        val warnings: List<String>
    )

    fun createBackup(includeGalleryFiles: Boolean, copyToDrive: Boolean): CreateResult =
        BackupOperationGate.runExclusive {
            RestoreRecoveryState.journal(context).requireIdle()
            createBackupLocked(includeGalleryFiles, copyToDrive)
        }

    private fun createBackupLocked(includeGalleryFiles: Boolean, copyToDrive: Boolean, requireCompleteMedia: Boolean = false): CreateResult {
        val clients = ClientStore(context)
        val jobs = JobsiteStore(context)
        val workflow = JobsiteWorkflowStore(context)
        val jobsiteArchive = JobsiteArchiveStore(context)
        val daily = DailyStore(context)
        val compensi = CompensationStore(context)
        val messages = TemplateStore(context)
        val finances = FinanceStore(context)
        val documents = DocumentStore(context)
        val fir = FirStore(context)
        val estimates = EstimateStore(context)
        val estimateRooms = EstimateRoomStore(context)
        val estimateLifecycle = EstimateLifecycleStore(context)
        val estimateCustomizations = PreventiviCustomizationStore(context)
        val floorPlans = FloorPlanStore(context)
        val tools = ToolsStore(context)
        val inventory = MaterialInventoryStore(context)
        val materialPlans = MaterialPlanStore(context)
        val materialEvidence = MaterialDocumentEvidenceStoreV13(context)
        val materialCosts = MaterialCostStoreV15(context)
        val customWorkPacks = CustomWorkPackStore(context)
        val vanPreparations = VanPreparationStore(context)
        val gallery = GalleryStore(context)
        try {
            val textEntries = linkedMapOf(
                "modules/clienti.json" to clients.exportJson(),
                "modules/cantieri.json" to jobs.exportJson(),
                "modules/centro-cantiere.json" to workflow.exportJson(),
                "modules/jobsite-archive.json" to jobsiteArchive.exportJson(),
                "modules/giornata.json" to daily.exportJson(),
                "modules/agenda.json" to AgendaStore(context).exportJson(),
                "modules/compensi.json" to compensi.exportJson(),
                "modules/messaggi.json" to messages.exportJson(),
                "modules/spese.json" to finances.exportJson(),
                "modules/scanner.json" to documents.exportJson(),
                InvoiceAllocationStore.BACKUP_PATH to InvoiceAllocationStore(context).use { it.exportJson() },
                "modules/fir.json" to fir.exportJson(),
                "modules/preventivi.json" to estimates.exportJson(),
                "modules/preventivi-rooms.json" to estimateRooms.exportJson(),
                "modules/preventivi-lifecycle.json" to estimateLifecycle.exportJson(),
                "modules/preventivi-customizations.json" to estimateCustomizations.exportFullJson(),
                "modules/planimetrie.json" to floorPlans.exportJson(),
                "modules/attrezzi.json" to tools.exportJson(),
                "modules/material-inventory-v2.json" to inventory.exportJson(),
                "modules/material-plans-v1.json" to materialPlans.exportJson(),
                "modules/material-evidence-v13.json" to materialEvidence.exportJson(),
                "modules/material-cost-v15.json" to materialCosts.exportJson(),
                "modules/attrezzi-custom-packs.json" to customWorkPacks.exportJson(),
                "modules/furgone.json" to vanPreparations.exportJson(),
                "modules/galleria.json" to gallery.exportJson(),
                "modules/fisco-settings.json" to fiscalPrefsJson()
            )
            val entries = mutableListOf<BackupEntrySource>()
            textEntries.forEach { (path, value) ->
                val bytes = value.toByteArray(Charsets.UTF_8)
                entries += BackupEntrySource(path) { ByteArrayInputStream(bytes) }
            }

            // All private agreement evidence is included even in automatic backups:
            // missing or corrupted evidence fails the backup instead of producing
            // a seemingly complete but unusable archive.
            val evidenceMap = JSONObject()
            estimates.list().forEach { quote ->
                estimates.agreementAttachments(quote.ge360Id).forEach { attachment ->
                    require(MetricAgreementFilesV5.existsAndMatches(context, attachment)) {
                        "Backup sospeso: allegato accordo mancante o alterato (${attachment.fileName})"
                    }
                    val original = MetricAgreementFilesV5.fileFor(context, attachment)
                    val archivePath = "files/metric-agreements/${attachment.ge360Id}." +
                        attachment.mimeType.substringAfter('/').let {
                            when (it) { "pdf" -> "pdf"; "jpeg" -> "jpg"; "png" -> "png"
                                else -> error("Tipo allegato non supportato") }
                        }
                    evidenceMap.put(attachment.ge360Id, archivePath)
                    entries += BackupEntrySource(archivePath) { FileInputStream(original) }
                }
            }

            val scannerMap = JSONObject()
            var scannerFiles = 0
            documents.list().forEach { doc ->
                val source = doc.pdfPath.takeIf { it.isNotBlank() }?.let(::File)
                if (requireCompleteMedia && source != null) {
                    check(source.isFile && source.canRead()) { "PDF Scanner non leggibile: ripristino annullato" }
                }
                if (source != null && source.exists() && source.isFile) {
                    val path = "files/scanner/${safe(doc.ge360Id)}.pdf"
                    scannerMap.put(doc.ge360Id, path)
                    entries += BackupEntrySource(path) { FileInputStream(source) }
                    scannerFiles++
                }
            }

            val jobsiteArchiveMap = JSONObject()
            jobsiteArchive.allFiles().forEach { item ->
                val source = item.filePath.takeIf { it.isNotBlank() }?.let(::File)
                if (requireCompleteMedia && source != null) {
                    check(source.isFile && source.canRead()) { "PDF Cartella Cantiere non leggibile: ripristino annullato" }
                }
                if (source != null && source.exists() && source.isFile) {
                    val path = "files/jobsite-archive/${safe(item.ge360Id)}.pdf"
                    jobsiteArchiveMap.put(item.ge360Id, path)
                    entries += BackupEntrySource(path) { FileInputStream(source) }
                }
            }

            val galleryMap = JSONObject()
            var galleryIncluded = 0
            var gallerySkipped = 0
            if (includeGalleryFiles) {
                val photos = gallery.list()
                if (requireCompleteMedia && photos.isNotEmpty()) {
                    check(GalleryArchive(context).localReady()) { "Configura la cartella Galleria prima del ripristino" }
                    check(photos.all { jobs.getByGe360Id(it.jobsiteId) != null }) {
                        "Foto senza cantiere valido: impossibile garantire il recupero"
                    }
                }
                photos.forEach { photo ->
                    val uri = runCatching { Uri.parse(photo.localUri) }.getOrNull()
                    val canOpen = uri != null && runCatching {
                        context.contentResolver.openInputStream(uri).use { it != null }
                    }.getOrDefault(false)
                    if (uri != null && canOpen) {
                        val ext = photo.fileName.substringAfterLast('.', "bin").lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "bin" }
                        val path = "files/gallery/${safe(photo.ge360Id)}.$ext"
                        galleryMap.put(photo.ge360Id, path)
                        entries += BackupEntrySource(path) {
                            context.contentResolver.openInputStream(uri) ?: error("Foto non leggibile: ${photo.fileName}")
                        }
                        galleryIncluded++
                    } else gallerySkipped++
                }
            }

            if (requireCompleteMedia) {
                check(gallerySkipped == 0) { "Fotografie non leggibili: ripristino annullato prima di modificare i dati" }
            }
            val manifest = JSONObject()
                .put("schema", "ge360.backup.v1")
                .put("createdAt", System.currentTimeMillis())
                .put("appVersion", installedVersion())
                .put("automaticMediaPolicy", "daily=allData+scannerPDF+jobsiteArchivePDF+galleryFiles")
                .put("includesGalleryFiles", includeGalleryFiles)
                .put("scannerFiles", scannerMap)
                .put("metricAgreementFiles", evidenceMap)
                .put("jobsiteArchiveFiles", jobsiteArchiveMap)
                .put("galleryFiles", galleryMap)
                .put("galleryFilesSkipped", gallerySkipped)
                .put("modules", JSONArray(textEntries.keys.toList()))

            val info = archive.create(
                entries, manifest, if (includeGalleryFiles) "GE360_FULL" else "GE360_AUTO"
            ) { candidate ->
                preflight.preflightAgreementEvidence(candidate, archive.readManifest(candidate))
                preflight.preflightMaterialEvidenceV13(candidate, replaceAll = true)
                preflight.preflightMaterialCostsV15(candidate, replaceAll = true)
            }
            val driveDone = copyToDrive && archive.driveReady() && runCatching { archive.copyToDrive(info.file) }.isSuccess
            return CreateResult(info, driveDone, galleryIncluded, gallerySkipped, scannerFiles)
        } finally {
            closeAll(clients, jobs, workflow, jobsiteArchive, daily, compensi, messages, finances, documents, fir, estimates, estimateRooms, estimateLifecycle, floorPlans, tools, inventory, materialPlans, materialEvidence, materialCosts, gallery)
        }
    }

    /** Read only the header; use a background thread for cloud SAF providers. */
    fun requiresRecoveryPassword(uri: Uri): Boolean =
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Backup non leggibile" }
            val prefix = ByteArray(8)
            val stream = java.io.DataInputStream(input)
            val matched = runCatching { stream.readFully(prefix); true }.getOrDefault(false)
            matched && prefix.contentEquals("GE360ENC".toByteArray(Charsets.US_ASCII))
        }

    /**
     * Legacy .ge360.zip and authenticated V8 .ge360.enc are both accepted.
     * Decryption happens in private cache, with the GCM tag validated before
     * any database mutation. Callers MUST delete the returned temporary ZIP.
     */
    fun importFromUri(uri: Uri, recoveryPassword: CharArray? = null): File =
        BackupOperationGate.runExclusive { importFromUriLocked(uri, recoveryPassword) }

    private fun importFromUriLocked(uri: Uri, recoveryPassword: CharArray?): File {
        val inputCopy = File(context.cacheDir,
            "ge360-restore-source-" + UUID.randomUUID().toString() + ".tmp")
        var decoded: File? = null
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Backup non leggibile" }
                FileOutputStream(inputCopy).use { output ->
                    input.copyTo(output, 64 * 1024)
                    output.fd.sync()
                }
            }
            if (EncryptedBackupV8.isEncrypted(inputCopy)) {
                require(recoveryPassword != null && recoveryPassword.isNotEmpty()) {
                    "Password di recupero richiesta per questo backup"
                }
                val clear = File(context.cacheDir,
                    "ge360-restore-" + UUID.randomUUID().toString() + ".ge360.zip")
                decoded = clear
                EncryptedBackupV8.decrypt(inputCopy, clear, recoveryPassword)
                archive.inspect(clear, verifyHashes = true)
                return clear
            }
            // Compatibility: old ZIP archives need no passphrase.
            archive.inspect(inputCopy, verifyHashes = true)
            return inputCopy
        } catch (error: Throwable) {
            decoded?.delete()
            inputCopy.delete()
            throw error
        } finally {
            if (decoded != null) inputCopy.delete()
        }
    }

    fun restore(file: File, replaceAll: Boolean): RestoreResult =
        BackupOperationGate.runExclusive {
            val journal = RestoreRecoveryState.journal(context)
            journal.requireIdle()
            var mutationAuthorized = false
            val result = try {
                restoreInternal(file, replaceAll, guardRollback = true) { mutationAuthorized = true }
            } catch (error: Throwable) {
                // Publication errors have not authorized writes. In particular,
                // never start a rollback if fsync of the pending marker failed.
                if (!mutationAuthorized || !journal.hasPending()) throw error
                val rollback = runCatching { recoverInterruptedRestore() }
                if (rollback.isFailure) {
                    throw IllegalStateException(
                        "Ripristino interrotto. Recupero non completato: copia di sicurezza conservata. " +
                            "Riprova il recupero prima di usare GE360. Motivo: ${rollback.exceptionOrNull()?.message}",
                        error
                    )
                }
                throw IllegalStateException("Ripristino interrotto; recupero dello stato precedente completato.", error)
            }
            // The journal is closed only after the restore and its store cleanup returned.
            journal.complete(journal.verifiedPending())
            result
        }

    fun recoverInterruptedRestore(password: CharArray? = null) =
        BackupOperationGate.runExclusive {
            val journal = RestoreRecoveryState.journal(context)
            val snapshot = journal.prepareReplay()
            restoreSafetySnapshot(snapshot, password)
            journal.complete(snapshot)
        }

    private fun readOptionalModule(file: File, path: String): String? =
        java.util.zip.ZipFile(file).use { zip ->
            val entry = zip.getEntry(path) ?: return@use null
            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }

    private fun restoreInternal(
        file: File,
        replaceAll: Boolean,
        guardRollback: Boolean,
        onReadyToMutate: () -> Unit = {}
    ): RestoreResult {
        archive.inspect(file, verifyHashes = true)
        val manifest = archive.readManifest(file)
        require(manifest.optString("schema") == "ge360.backup.v1") { "Versione backup non supportata" }
        preflight.preflightRestore(file)
        // Fail before ANY database or file mutation if the agreement evidence
        // advertised by this archive disagrees with its V5/V6 metadata.
        preflight.preflightAgreementEvidence(file, manifest)
        preflight.preflightDocumentArchiveLinks(file, manifest)
        // V10: check the UUID graph BEFORE saving clients, jobs, estimates,
        // documents or taking a destructive path through the module importers.
        // During emergency rollback, restore the PREVIOUS state even if it
        // already contained historical or dangling links; never let a new
        // strict policy prevent recovery of the operator's safety snapshot.
        val linkReport = if (guardRollback) preflight.preflightCrossModuleLinks(file, replaceAll)
            else null
        if (guardRollback) {
            preflight.preflightMaterialEvidenceV13(file, replaceAll)
            preflight.preflightMaterialCostsV15(file, replaceAll)
        }

        val counts = linkedMapOf<String, Int>()
        val warnings = mutableListOf<String>()
        if (linkReport != null && linkReport.historicalLinksSkipped > 0) {
            warnings += "Controllo riferimenti V10: ${linkReport.historicalLinksSkipped} collegamenti storici senza UUID canonico non reinterpretati automaticamente."
        }
        if ((manifest.optJSONObject("galleryFiles")?.length() ?: 0) > 0) {
            check(GalleryArchive(context).localReady()) { "Configura la cartella Galleria prima del ripristino delle fotografie" }
        }
        if (guardRollback) {
            val safety = createBackupLocked(includeGalleryFiles = true, copyToDrive = false, requireCompleteMedia = true)
            // Publish the durable marker BEFORE opening/importing destination stores.
            RestoreRecoveryState.journal(context).publish(safety.info.file, safety.info.sha256)
            onReadyToMutate()
            warnings += "Backup completo di sicurezza creato prima del ripristino: ${safety.info.file.name}"
        }

        val clients = ClientStore(context)
        val jobs = JobsiteStore(context)
        val workflow = JobsiteWorkflowStore(context)
        val jobsiteArchive = JobsiteArchiveStore(context)
        val daily = DailyStore(context)
        val compensi = CompensationStore(context)
        val messages = TemplateStore(context)
        val finances = FinanceStore(context)
        val documents = DocumentStore(context)
        val fir = FirStore(context)
        val estimates = EstimateStore(context)
        val estimateRooms = EstimateRoomStore(context)
        val estimateLifecycle = EstimateLifecycleStore(context)
        val estimateCustomizations = PreventiviCustomizationStore(context)
        val floorPlans = FloorPlanStore(context)
        val tools = ToolsStore(context)
        val inventory = MaterialInventoryStore(context)
        val materialPlans = MaterialPlanStore(context)
        val materialEvidence = MaterialDocumentEvidenceStoreV13(context)
        val materialCosts = MaterialCostStoreV15(context)
        val customWorkPacks = CustomWorkPackStore(context)
        val vanPreparations = VanPreparationStore(context)
        val gallery = GalleryStore(context)
        try {
            counts["Clienti"] = clients.importJson(archive.readText(file, "modules/clienti.json"), replaceAll)
            val clientIds = clients.search().filter { it.ge360Id.isNotBlank() }.associate { it.ge360Id to it.id }

            val jobsJson = remapJobsiteClientIds(archive.readText(file, "modules/cantieri.json"), clientIds)
            counts["Cantieri"] = jobs.importJson(jobsJson, replaceAll)

            val workflowJson = readOptionalModule(file, "modules/centro-cantiere.json")
            if (workflowJson != null) counts["Centro Cantiere"] = workflow.importJson(workflowJson, replaceAll)
            else warnings += "Backup precedente al Centro Cantiere operativo: checklist e note operative non presenti nel pacchetto."

            val jobsiteArchiveJson = readOptionalModule(file, "modules/jobsite-archive.json")
            if (jobsiteArchiveJson != null) {
                counts["Cartella Cantiere"] = restoreJobsiteArchive(file, manifest, jobsiteArchiveJson, jobsiteArchive, replaceAll, warnings)
            } else {
                warnings += "Backup precedente a Planimetrie/Appunti cliente: nessun dato Cartella Cantiere da ripristinare."
            }

            val dailyJson = readOptionalModule(file, "modules/giornata.json")
            if (dailyJson != null) counts["Giornata"] = daily.importJson(dailyJson, replaceAll)
            else warnings += "Backup precedente a Giornata: nessun dato ore/rapportini da ripristinare."

            val compensiJson = readOptionalModule(file, "modules/compensi.json")
            if (compensiJson != null) counts["Compensi"] = compensi.importJson(compensiJson, replaceAll)
            else warnings += "Backup precedente al nuovo registro Compensi: archivio Compensi attuale conservato, nessun pagamento storico dedotto."

            val agendaJson = readOptionalModule(file, "modules/agenda.json")
            if (agendaJson != null) counts["Note e Agenda"] = AgendaStore(context).importJson(agendaJson, replaceAll)
            else warnings += "Backup precedente al modulo Note e Agenda: eventuali dati locali conservati."

            counts["Messaggi"] = messages.importJson(archive.readText(file, "modules/messaggi.json"), replaceAll)
            counts["Spese"] = finances.importJson(archive.readText(file, "modules/spese.json"), replaceAll, allowArchiveReplacement = true)

            val estimatesJson = remapEstimateClientIds(archive.readText(file, "modules/preventivi.json"), clientIds)
            // Metadata of agreements is imported first; every file must then be
            // restored from a ZIP entry and SHA-256 verified before continuing.
            counts["Preventivi"] = estimates.importJson(
                estimatesJson, replaceAll, allowEvidenceBytesFromZip = true
            )
            restoreMetricAgreementFiles(file, manifest, estimates)

            val roomsJson = readOptionalModule(file, "modules/preventivi-rooms.json")
            if (roomsJson != null) counts["Ambienti preventivo"] = estimateRooms.importJson(roomsJson, replaceAll)
            else warnings += "Backup precedente agli ambienti completi del preventivo: ricostruzione disponibile solo dai metadati delle voci."

            val lifecycleJson = readOptionalModule(file, "modules/preventivi-lifecycle.json")
            if (lifecycleJson != null) counts["Cronologia preventivi"] = estimateLifecycle.importJson(lifecycleJson, replaceAll)
            else warnings += "Backup precedente alla cronologia preventivi: revisioni e snapshot accettati non presenti."

            val customizationsJson = readOptionalModule(file, "modules/preventivi-customizations.json")
            if (customizationsJson != null) counts["Personalizzazioni preventivi"] = estimateCustomizations.importFullJson(customizationsJson, replaceAll)
            else warnings += "Backup precedente alle personalizzazioni complete dei preventivi."

            val floorPlansJson = readOptionalModule(file, "modules/planimetrie.json")
            if (floorPlansJson != null) counts["Planimetrie"] = floorPlans.importJson(floorPlansJson, replaceAll)
            else warnings += "Backup precedente al modulo Rilievi / Planimetrie: nessun rilievo da ripristinare."

            counts["Attrezzi"] = tools.importJson(archive.readText(file, "modules/attrezzi.json"), replaceAll)

            // V13: preserve inventory and confirmed plans in the SAME backup.
            fun optionalModule(path: String): String? =
                readOptionalModule(file, path)
            optionalModule("modules/material-inventory-v2.json")?.let {
                counts["Magazzino materiali"] = inventory.importJson(it, replaceAll)
            } ?: run { warnings += "Backup legacy senza magazzino V2: dati locali conservati." }
            optionalModule("modules/material-plans-v1.json")?.let {
                counts["Piani materiali"] = materialPlans.importJson(it, replaceAll)
            } ?: run { warnings += "Backup legacy senza piani materiali V1: dati locali conservati." }

            val customPacksJson = readOptionalModule(file, "modules/attrezzi-custom-packs.json")
            if (customPacksJson != null) counts["Pacchetti personalizzati"] = customWorkPacks.importJson(customPacksJson, replaceAll)
            else warnings += "Backup precedente ai pacchetti Attrezzi/Materiali personalizzati."

            val vanJson = readOptionalModule(file, "modules/furgone.json")
            if (vanJson != null) counts["Preparazioni furgone"] = vanPreparations.importJson(vanJson, replaceAll)
            else warnings += "Backup precedente alle preparazioni Furgone."

            val scannerRestored = restoreScanner(file, manifest, documents, replaceAll)
            counts["Scanner"] = scannerRestored.first
            val allocations = readOptionalModule(file, InvoiceAllocationStore.BACKUP_PATH)
            if (allocations != null) {
                counts["Ripartizioni fatture"] = InvoiceAllocationStore(context).use {
                    it.restoreJson(allocations, replaceAll)
                }
            } else warnings += "Backup senza ripartizioni fatture. Le ripartizioni locali sono state conservate."
            if (scannerRestored.second < scannerRestored.first) warnings += "Alcuni record Scanner non avevano il PDF nel pacchetto."
            optionalModule("modules/material-evidence-v13.json")?.let {
                counts["Fatture DDT materiali"] = materialEvidence.importJson(it, replaceAll)
            } ?: run { warnings += "Backup legacy senza attribuzioni V13: registro locale conservato." }
            optionalModule("modules/material-cost-v15.json")?.let {
                counts["Costi materiali V15"] = materialCosts.importJson(it, replaceAll)
            } ?: run { warnings += "Backup legacy senza costi V15: registro locale conservato." }

            val firJson = readOptionalModule(file, "modules/fir.json")
            if (firJson != null) counts["FIR"] = fir.importJson(firJson, replaceAll)
            else warnings += "Backup precedente al modulo FIR: nessun formulario rifiuti da ripristinare."

            val galleryRestored = restoreGallery(file, manifest, gallery, jobs, replaceAll, warnings)
            counts["Galleria"] = galleryRestored.first
            if (!guardRollback) {
                check(galleryRestored.second == (manifest.optJSONObject("galleryFiles")?.length() ?: 0)) {
                    "Recupero fotografie incompleto: copia di sicurezza conservata"
                }
                check(scannerRestored.second == (manifest.optJSONObject("scannerFiles")?.length() ?: 0)) {
                    "Recupero PDF incompleto: copia di sicurezza conservata"
                }
            }
            restoreFiscalPrefs(archive.readText(file, "modules/fisco-settings.json"))
            return RestoreResult(counts, scannerRestored.second, galleryRestored.second, warnings.distinct())
        } finally {
            closeAll(clients, jobs, workflow, jobsiteArchive, daily, compensi, messages, finances, documents, fir, estimates, estimateRooms, estimateLifecycle, floorPlans, tools, inventory, materialPlans, materialEvidence, materialCosts, gallery)
        }
    }

    /**
     * Used ONLY after a failed restore. Read the locally wrapped recovery
     * password (not the password of the incoming foreign backup), authenticate
     * the complete safety archive, and remove the temporary clear ZIP.
     * Rollback still spans independent stores, therefore is compensating rather
     * than an ACID transaction.
     */
    private fun restoreSafetySnapshot(file: File, password: CharArray? = null) {
        if (!EncryptedBackupV8.isEncrypted(file)) {
            restoreInternal(file, replaceAll = true, guardRollback = false)
            return
        }
        val secret = password?.copyOf() ?: BackupPassphraseStoreV8(context).readForBackup()
        val plain = File(context.cacheDir,
            "ge360-rollback-" + UUID.randomUUID().toString() + ".ge360.zip")
        try {
            EncryptedBackupV8.decrypt(file, plain, secret)
            restoreInternal(plain, replaceAll = true, guardRollback = false)
        } finally {
            secret.fill('\u0000')
            plain.delete()
        }
    }

    /**
     * Validate a snapshot of the cross-module UUID graph before any restore
     * writes. In merge mode, existing UUIDs are allowed as link targets;
     * replace-all mode relies only on records arriving in this backup.
     */
    /**
     * The ZIP's own hash manifest is not sufficient: the scanner/archive
     * index must point to the document row that really owns the bytes.
     * This check runs before ANY module import, including replacement.
     *
     * Legacy packages without optional files keep their existing metadata-
     * only restore behavior; declared files may never be orphaned or aliased.
     */
    private fun restoreMetricAgreementFiles(
        file: File, manifest: JSONObject, estimates: EstimateStore
    ) {
        val paths = manifest.optJSONObject("metricAgreementFiles") ?: JSONObject()
        estimates.list().forEach { quote ->
            estimates.agreementAttachments(quote.ge360Id).forEach { attachment ->
                val target = MetricAgreementFilesV5.fileFor(context, attachment)
                val zipPath = paths.optString(attachment.ge360Id)
                if (zipPath.isBlank()) {
                    // Merge of old archives: existing attachments are retained
                    // ONLY if their current bytes match the database snapshot.
                    require(MetricAgreementFilesV5.existsAndMatches(context, attachment)) {
                        "Backup privo del file dell'accordo: ${attachment.fileName}"
                    }
                } else {
                    val exactPath = "files/metric-agreements/" + target.name
                    require(zipPath == exactPath) {
                        "Percorso allegato non attendibile o formato differente"
                    }
                    if (!MetricAgreementFilesV5.existsAndMatches(context, attachment)) {
                        require(target.parentFile?.mkdirs() == true ||
                            target.parentFile?.isDirectory == true)
                        val nonce = UUID.randomUUID().toString()
                        val temp = File(target.parentFile, "${attachment.ge360Id}.$nonce.restore-partial")
                        val previous = File(target.parentFile, "${attachment.ge360Id}.$nonce.restore-previous")
                        var hadPrevious = false
                        var installed = false
                        try {
                            archive.extractEntry(file, zipPath, temp)
                            require(temp.isFile && temp.length() == attachment.sizeBytes &&
                                FileInputStream(temp).use {
                                    MetricAgreementFilesV5.matchesBackupStream(attachment, it)
                                }) {
                                "Documento di backup non corrisponde all'accordo"
                            }
                            if (target.exists()) {
                                check(target.renameTo(previous)) {
                                    "Impossibile custodire il documento precedente"
                                }
                                hadPrevious = true
                            }
                            check(temp.renameTo(target)) {
                                "Impossibile installare il documento verificato"
                            }
                            installed = true
                            check(MetricAgreementFilesV5.existsAndMatches(context, attachment)) {
                                "Documento ripristinato non verificabile"
                            }
                            if (hadPrevious) check(previous.delete()) {
                                "Impossibile eliminare la copia precedente riservata"
                            }
                        } catch (error: Throwable) {
                            if (installed) check(target.delete()) {
                                "Ripristino non completato: documento provvisorio da recuperare"
                            }
                            if (hadPrevious) check(previous.renameTo(target)) {
                                "Ripristino non completato: documento precedente conservato in ${previous.name}"
                            }
                            throw error
                        } finally {
                            temp.delete()
                        }
                    }
                }
            }
        }
    }

    private fun remapJobsiteClientIds(json: String, clientIds: Map<String, Long>): String =
        BackupClientIdRemapper.remap(json, "jobsites", clientIds)

    private fun remapEstimateClientIds(json: String, clientIds: Map<String, Long>): String =
        BackupClientIdRemapper.remap(json, "estimates", clientIds)

    private fun restoreScanner(
        file: File,
        manifest: JSONObject,
        store: DocumentStore,
        replaceAll: Boolean
    ): Pair<Int, Int> {
        if (replaceAll) store.list().forEach { old ->
            if (old.pdfPath.isNotBlank()) runCatching { File(old.pdfPath).takeIf { it.exists() }?.delete() }
            store.delete(old.id)
        }
        val root = JSONObject(archive.readText(file, "modules/scanner.json"))
        val rows = root.optJSONArray("documents") ?: JSONArray()
        val paths = manifest.optJSONObject("scannerFiles") ?: JSONObject()
        var count = 0
        var files = 0
        val current = store.list().associateBy { it.ge360Id }.toMutableMap()
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val id = o.optString("ge360_id", UUID.randomUUID().toString())
            val type = o.optString("type", "ALTRO")
            val purchaseDate = o.optString("document_date", "")
            val toolName = o.optString("tool_name", "")
            val existing = current[id]
            var pdfPath = existing?.pdfPath.orEmpty()
            val zipPath = paths.optString(id, "")
            if (zipPath.isNotBlank()) {
                val target = if (type.equals(ToolWarrantyArchive.DOCUMENT_TYPE, ignoreCase = true)) {
                    ToolWarrantyArchive.targetFile(context, purchaseDate, toolName, id)
                } else {
                    File(context.filesDir, "scanner/restored_${safe(id)}.pdf")
                }
                archive.extractEntry(file, zipPath, target)
                pdfPath = target.absolutePath
                files++
            }
            val d = ScannerDocument(
                id = existing?.id ?: 0,
                ge360Id = id,
                type = type,
                documentDate = purchaseDate,
                documentNumber = o.optString("document_number", ""),
                supplier = o.optString("supplier", ""),
                category = o.optString("category", ""),
                taxableAmount = o.optNullableDouble("taxable_amount"),
                vatAmount = o.optNullableDouble("vat_amount"),
                totalAmount = o.optNullableDouble("total_amount"),
                confidence = o.optDouble("confidence", 0.0),
                ocrText = o.optString("ocr_text", ""),
                pdfPath = pdfPath,
                jobsiteId = o.optString("jobsite_id", ""),
                jobsiteCode = o.optString("jobsite_code", ""),
                jobsiteTitle = o.optString("jobsite_title", ""),
                expenseGe360Id = o.optString("expense_ge360_id", ""),
                status = o.optString("status", ScannerDocument.STATUS_REVIEWED),
                createdAt = o.optLong("created_at", System.currentTimeMillis()),
                updatedAt = o.optLong("updated_at", System.currentTimeMillis()),
                toolName = toolName,
                warrantyYears = o.optInt("warranty_years", existing?.warrantyYears ?: 0),
                toolType = o.optString("tool_type", ""),
                supplierVat = if (o.has("supplier_vat")) o.optString("supplier_vat", "")
                    else existing?.takeIf { it.supplier == o.optString("supplier", "") }?.supplierVat.orEmpty(),
                ddtReconciliation = if (o.has("ddt_reconciliation")) o.optString("ddt_reconciliation", "")
                    else existing?.ddtReconciliation.orEmpty()
            )
            store.save(d, restoreDocumentLinks = true)
            current[id] = d
            count++
        }
        ToolWarrantyArchive.writeIndex(context, store.list())
        return count to files
    }

    private fun restoreJobsiteArchive(
        file: File,
        manifest: JSONObject,
        json: String,
        store: JobsiteArchiveStore,
        replaceAll: Boolean,
        warnings: MutableList<String>
    ): Int {
        val root = JSONObject(json)
        val rows = root.optJSONArray("files") ?: JSONArray()
        val paths = manifest.optJSONObject("jobsiteArchiveFiles") ?: JSONObject()
        val restoredPaths = mutableMapOf<String, String>()

        if (replaceAll) {
            store.allFiles().forEach { old ->
                if (old.filePath.isNotBlank()) runCatching { File(old.filePath).takeIf { it.exists() }?.delete() }
            }
        }

        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val id = row.optString("ge360Id", "")
            if (id.isBlank()) continue
            restoredPaths[id] = ""
            val zipPath = paths.optString(id, "")
            if (zipPath.isBlank()) {
                warnings += "Cartella Cantiere: file ${row.optString("title", id)} non presente nel backup; metadati conservati."
                continue
            }
            val target = File(context.filesDir, "scanner/jobsite_archive/restored_${safe(id)}.pdf")
            archive.extractEntry(file, zipPath, target)
            restoredPaths[id] = target.absolutePath
        }
        return store.importJson(json, replaceAll, restoredPaths)
    }

    private fun restoreGallery(
        file: File,
        manifest: JSONObject,
        store: GalleryStore,
        jobs: JobsiteStore,
        replaceAll: Boolean,
        warnings: MutableList<String>
    ): Pair<Int, Int> {
        val galleryJson = archive.readText(file, "modules/galleria.json")
        val root = JSONObject(galleryJson)
        val rows = root.optJSONArray("photos") ?: JSONArray()
        val fileMap = manifest.optJSONObject("galleryFiles") ?: JSONObject()
        val hasFiles = manifest.optBoolean("includesGalleryFiles", false) && fileMap.length() > 0
        val galleryArchive = GalleryArchive(context)

        if (hasFiles && !galleryArchive.localReady()) {
            warnings += "Il backup contiene le fotografie originali, ma la cartella archivio Galleria non è configurata. Galleria è stata lasciata invariata: configura la cartella locale e riesegui il restore per non perdere i file."
            return 0 to 0
        }

        if (!hasFiles) {
            val sanitized = sanitizeGalleryMetadata(galleryJson, galleryArchive, warnings)
            return store.importMetadata(sanitized, replaceAll) to 0
        }

        if (replaceAll) {
            val empty = JSONObject().put("schema", "ge360.galleria.v1").put("photos", JSONArray()).toString()
            store.importMetadata(empty, true)
        }
        var records = 0
        var files = 0
        val existingById = store.list().associateBy { it.ge360Id }.toMutableMap()
        for (i in 0 until rows.length()) {
            val o = rows.getJSONObject(i)
            val id = o.optString("ge360Id", UUID.randomUUID().toString())
            val jobId = o.optString("jobsiteId", "")
            val job = jobs.getByGe360Id(jobId)
            val zipPath = fileMap.optString(id, "")
            val existing = existingById[id]
            if (job != null && zipPath.isNotBlank()) {
                val stored = archive.openEntry(file, zipPath).use { input ->
                    galleryArchive.copyStreamToLocal(
                        input,
                        job,
                        o.optString("phase", "DURANTE"),
                        o.optString("fileName", "foto.jpg"),
                        o.optString("mimeType", "image/jpeg")
                    )
                }
                val photo = GalleryPhoto(
                    id = existing?.id ?: 0,
                    ge360Id = id,
                    jobsiteId = jobId,
                    jobsiteCode = o.optString("jobsiteCode", job.code),
                    jobsiteTitle = o.optString("jobsiteTitle", job.displayTitle()),
                    phase = o.optString("phase", "DURANTE"),
                    localUri = stored.uri,
                    fileName = stored.fileName,
                    mimeType = stored.mimeType,
                    sizeBytes = stored.sizeBytes,
                    sha256 = stored.sha256,
                    note = o.optString("note", ""),
                    tags = o.optString("tags", ""),
                    favorite = o.optBoolean("favorite", false),
                    driveUri = "",
                    driveStatus = GalleryPhoto.DRIVE_PENDING,
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                )
                store.save(photo)
                existingById[id] = photo
                files++
            } else {
                if (job == null && jobId.isNotBlank()) warnings += "Foto ${o.optString("fileName")}: cantiere GE360 non trovato; ripristinati solo i metadati disponibili."
                if (zipPath.isBlank()) warnings += "Foto ${o.optString("fileName")}: originale non presente nel pacchetto completo."
                val sanitizedOne = sanitizeGalleryMetadata(
                    JSONObject().put("schema", "ge360.galleria.v1").put("photos", JSONArray().put(o)).toString(),
                    galleryArchive,
                    warnings
                )
                store.importMetadata(sanitizedOne, false)
            }
            records++
        }
        return records to files
    }

    private fun sanitizeGalleryMetadata(
        json: String,
        galleryArchive: GalleryArchive,
        warnings: MutableList<String>
    ): String {
        val root = JSONObject(json)
        val rows = root.optJSONArray("photos") ?: JSONArray()
        var unavailableLocal = 0
        var unavailableDrive = 0
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val localUri = row.optString("localUri", "")
            if (!galleryArchive.readable(localUri)) {
                if (localUri.isNotBlank()) unavailableLocal++
                row.put("localUri", "")
            }
            val driveUri = row.optString("driveUri", "")
            if (!galleryArchive.readable(driveUri)) {
                if (driveUri.isNotBlank()) unavailableDrive++
                row.put("driveUri", "")
                row.put("driveStatus", GalleryPhoto.DRIVE_PENDING)
            }
        }
        if (unavailableLocal > 0) {
            warnings += "$unavailableLocal riferimenti foto locali appartenevano a un archivio non accessibile su questo dispositivo: note/tag sono stati conservati, ma il file locale è segnato come mancante."
        }
        if (unavailableDrive > 0) {
            warnings += "$unavailableDrive riferimenti Drive non sono accessibili su questo dispositivo e sono stati rimessi in attesa di sincronizzazione."
        }
        return root.toString()
    }

    private fun fiscalPrefsJson(): String {
        val p = context.getSharedPreferences("ge360_fisco_settings", Context.MODE_PRIVATE)
        return JSONObject()
            .put("schema", "ge360.fisco.settings.v1")
            .put("inps35", p.getBoolean("inps35", false))
            .put("passVat", p.getBoolean("passVat", true))
            .put("rate", p.getInt("rate", 15))
            .put("privateShare", p.getFloat("privateShare", 95f).toDouble())
            .put("stamps", p.getInt("stamps", 0))
            .toString(2)
    }

    private fun restoreFiscalPrefs(json: String) {
        val o = JSONObject(json)
        context.getSharedPreferences("ge360_fisco_settings", Context.MODE_PRIVATE).edit()
            .putBoolean("inps35", o.optBoolean("inps35", false))
            .putBoolean("passVat", o.optBoolean("passVat", true))
            .putInt("rate", o.optInt("rate", 15))
            .putFloat("privateShare", o.optDouble("privateShare", 95.0).toFloat())
            .putInt("stamps", o.optInt("stamps", 0))
            .apply()
    }

    private fun installedVersion(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("").ifBlank { "unknown" }

    private fun JSONObject.optNullableDouble(key: String): Double? = if (has(key) && !isNull(key)) optDouble(key) else null
    private fun safe(value: String) = value.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { UUID.randomUUID().toString() }
    private fun closeAll(vararg closeables: AutoCloseable) = closeables.forEach { runCatching { it.close() } }
}
