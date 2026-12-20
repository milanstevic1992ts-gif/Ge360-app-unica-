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

/** Read-only restore validation; coordinator still owns mutation and recovery order. */
internal class BackupRestorePreflight(private val context: Context, private val archive: BackupArchive) {
    fun preflightDocumentArchiveLinks(file: File, manifest: JSONObject) {
        fun verify(
            indexKey: String, modulePath: String, arrayKey: String,
            idKey: String, expectedPath: (String) -> String
        ) {
            val map = manifest.optJSONObject(indexKey) ?: return
            val module = runCatching { JSONObject(archive.readText(file, modulePath)) }.getOrNull()
                ?: error("Manifest $indexKey senza modulo documentale $modulePath")
            val rows = module.getJSONArray(arrayKey)
            val identities = mutableSetOf<String>()
            for (i in 0 until rows.length()) {
                val id = rows.getJSONObject(i).optString(idKey)
                if (id.isNotBlank()) identities += id
            }
            val keys = map.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                require(id in identities) {
                    "Backup incoerente: indice $indexKey con documento senza record ($id)"
                }
                val zipPath = map.getString(id)
                require(zipPath == expectedPath(id)) {
                    "Backup incoerente: documento $indexKey collegato a percorso inatteso ($id)"
                }
                archive.openEntry(file, zipPath).use { input ->
                    require(input.read() != -1) {
                        "Backup incoerente: documento $indexKey vuoto ($id)"
                    }
                }
            }
        }
        verify(
            "scannerFiles", "modules/scanner.json", "documents", "ge360_id"
        ) { id -> "files/scanner/${safe(id)}.pdf" }
        verify(
            "jobsiteArchiveFiles", "modules/jobsite-archive.json", "files", "ge360Id"
        ) { id -> "files/jobsite-archive/${safe(id)}.pdf" }
    }

    /**
     * Fail before any destructive restore: every V13 attribution must refer to
     * a real Scanner FATTURA/DDT, stock material and optional jobsite, with the
     * source document kind and material unit unchanged. OCR text is NEVER proof.
     */
    /**
     * V15: validate money-only evidence against the EXACT canonical V13 invoice
     * line and confirmed plan revision before any destructive restore/import.
     * Avoid treating a corrupt declared module as an older unsupported backup.
     */
    fun preflightMaterialCostsV15(file: File, replaceAll: Boolean) {
        val path = "modules/material-cost-v15.json"
        val manifest = archive.readManifest(file)
        val declaredModules = manifest.optJSONArray("modules")
        val declared = declaredModules?.let { arr ->
            (0 until arr.length()).any { arr.optString(it) == path }
        } == true
        val json = runCatching { archive.readText(file, path) }.getOrNull()
        if (json == null) {
            require(!declared) { "Backup dichiara costi materiali V15 illeggibili" }
            if (replaceAll) {
                val local = MaterialCostStoreV15(context)
                try {
                    require(local.invoiceCosts().isEmpty() && local.budgets().isEmpty()) {
                        "Backup senza V15: Sostituisci rifiutato per preservare prezzi e budget storici"
                    }
                } finally { local.close() }
            }
            return
        }
        val root = JSONObject(json)
        require(root.optString("schema") == MaterialCostStoreV15.SCHEMA) {
            "Formato prezzi V15 non riconosciuto"
        }
        val invoiceRows = root.getJSONArray("invoiceCosts")
        val budgetRows = root.getJSONArray("budgets")
        val incomingCosts = (0 until invoiceRows.length()).map {
            MaterialCostStoreV15.costFromJson(invoiceRows.getJSONObject(it))
        }
        val incomingBudgets = (0 until budgetRows.length()).map {
            MaterialCostStoreV15.budgetFromJson(budgetRows.getJSONObject(it))
        }
        require(incomingCosts.map { it.ge360Id }.distinct().size == incomingCosts.size &&
            incomingBudgets.map { it.ge360Id }.distinct().size == incomingBudgets.size) {
            "Backup V15 con UUID duplicati"
        }
        val evidence = JSONObject(archive.readText(file, "modules/material-evidence-v13.json"))
        val v13 = evidence.getJSONArray("lines")
        val evidenceLines = (0 until v13.length()).map {
            MaterialDocumentEvidenceStoreV13.parse(v13.getJSONObject(it))
        }.associateBy { it.ge360Id }.toMutableMap()
        val planRoot = JSONObject(archive.readText(file, "modules/material-plans-v1.json"))
        val revisions = planRoot.getJSONArray("revisions")
        val plans = (0 until revisions.length()).associate { i ->
            val x = revisions.getJSONObject(i)
            x.getString("ge360Id") to x
        }.toMutableMap()
        if (!replaceAll) {
            val localEvidence = MaterialDocumentEvidenceStoreV13(context)
            val localPlans = MaterialPlanStore(context)
            try {
                localEvidence.all().forEach { evidenceLines.putIfAbsent(it.ge360Id, it) }
                localPlans.all().forEach { plan ->
                    plans.putIfAbsent(plan.ge360Id, JSONObject()
                        .put("ge360Id", plan.ge360Id)
                        .put("materialGe360Id", plan.materialGe360Id)
                        .put("jobsiteGe360Id", plan.jobsiteGe360Id.orEmpty())
                        .put("unit", plan.unit).put("quantity", plan.quantity))
                }
            } finally { closeAll(localEvidence, localPlans) }
        }
        incomingCosts.filter { it.active }.forEach { cost ->
            val line = evidenceLines[cost.invoiceLineGe360Id]
                ?: error("V15: importo con riga fattura V13 inesistente")
            require(line.active && line.documentKind == "FATTURA") {
                "V15: importo collegato a riga annullata o non fattura"
            }
        }
        incomingBudgets.forEach { budget ->
            val plan = plans[budget.planRevisionGe360Id]
                ?: error("V15: revisione piano budget mancante")
            require(plan.optString("materialGe360Id") == budget.materialGe360Id &&
                plan.optString("jobsiteGe360Id") == budget.jobsiteGe360Id &&
                plan.optString("unit").trim().equals(budget.unit.trim(), ignoreCase = true)) {
                "V15: piano, materiale, cantiere o unità budget discordanti"
            }
            require(plan.getDouble("quantity").isFinite()) { "Quantità budget non valida" }
            val qty = plan.getDouble("quantity")
            require(qty >= 0) { "Quantità budget negativa" }
            val cents = java.math.BigDecimal.valueOf(qty)
                .multiply(java.math.BigDecimal.valueOf(budget.unitNetCents))
                .setScale(0, java.math.RoundingMode.HALF_UP)
                .longValueExact()
            require(cents >= 0) { "Budget V15 numericamente non valido" }
        }
        // Validate merge collision and single active price per invoice line
        // without writing any record before the restore safety snapshot.
        val localStore = if (replaceAll) null else MaterialCostStoreV15(context)
        try {
            val existingCosts = localStore?.invoiceCosts().orEmpty()
            val existingBudgets = localStore?.budgets().orEmpty()
            incomingCosts.forEach { row ->
                existingCosts.singleOrNull { it.ge360Id == row.ge360Id }?.let {
                    require(it == row) { "V15: UUID costo già presente ma diverso" }
                }
            }
            incomingBudgets.forEach { row ->
                existingBudgets.singleOrNull { it.ge360Id == row.ge360Id }?.let {
                    require(it == row) { "V15: UUID budget già presente ma diverso" }
                }
            }
            val effective = (existingCosts + incomingCosts)
                .associateBy { it.ge360Id }.values.filter { it.active }
            require(effective.map { it.invoiceLineGe360Id }.distinct().size == effective.size) {
                "V15: prezzi attivi duplicati per la stessa riga"
            }
        } finally { localStore?.close() }
    }

    fun preflightMaterialEvidenceV13(file: File, replaceAll: Boolean) {
        val evidencePath = "modules/material-evidence-v13.json"
        val declaredModules = archive.readManifest(file).optJSONArray("modules")
        val declared = declaredModules?.let { modules ->
            (0 until modules.length()).any { modules.optString(it) == evidencePath }
        } == true
        val attempted = runCatching { archive.readText(file, evidencePath) }
        val json = attempted.getOrNull()
        if (json == null) {
            require(!declared) {
                "Backup dichiara modulo materiali V13, ma non è leggibile"
            }
            // A replace-all with old Scanner data could leave modern invoice
            // allocations referring to PDFs that disappeared from the archive.
            // Abort BEFORE mutation instead of silently orphaning evidence.
            if (replaceAll) {
                val current = MaterialDocumentEvidenceStoreV13(context)
                try {
                    require(current.all().none { it.active }) {
                        "Backup legacy senza V13: ripristino Sostituisci bloccato. " +
                            "Esportare prima un backup aggiornato o usare Unisci."
                    }
                } finally { current.close() }
            }
            return
        }
        val stockJson = archive.readText(file, "modules/material-inventory-v2.json")
        val planJson = archive.readText(file, "modules/material-plans-v1.json")
        require(JSONObject(stockJson).optString("schema") == "ge360.materials.v2" &&
            JSONObject(planJson).optString("schema") == "ge360.material-plans.v1") {
            "Backup V13 senza magazzino/piani materiali coerenti"
        }
        val evidence = JSONObject(json)
        require(evidence.optString("schema") ==
            MaterialDocumentEvidenceStoreV13.SCHEMA) { "Modulo V13 non riconosciuto" }
        val source = evidence.getJSONArray("lines")
        val lines = (0 until source.length()).map {
            MaterialDocumentEvidenceStoreV13.parse(source.getJSONObject(it))
        }
        require(lines.map { it.ge360Id }.distinct().size == lines.size) {
            "Righe V13 duplicate nel backup"
        }
        // V14: a match only certifies an operator-confirmed overlap between
        // two original V13 lines; no double-counted invoice/DDT quantities.
        val matchesArray = evidence.optJSONArray("reconciliations") ?: JSONArray()
        val incomingMatches = (0 until matchesArray.length()).map {
            MaterialDocumentEvidenceStoreV13.matchFromJson(matchesArray.getJSONObject(it))
        }
        require(incomingMatches.map { it.ge360Id }.distinct().size == incomingMatches.size) {
            "Backup V14: UUID riconciliazioni duplicati"
        }
        val locallyExistingLines = if (replaceAll) emptyList() else {
            val store = MaterialDocumentEvidenceStoreV13(context)
            try { store.all() } finally { store.close() }
        }
        val locallyExistingMatches = if (replaceAll) emptyList() else {
            val store = MaterialDocumentEvidenceStoreV13(context)
            try { store.matches() } finally { store.close() }
        }
        val availableLines = (locallyExistingLines + lines).associateBy { it.ge360Id }
            .values.toList()
        val accumulated = locallyExistingMatches.toMutableList()
        incomingMatches.forEach { match ->
            val existing = locallyExistingMatches.firstOrNull { it.ge360Id == match.ge360Id }
            if (existing != null) require(existing == match) {
                "Backup V14: UUID riconciliazione già presente ma divergente"
            } else {
                if (match.active) {
                    MaterialReconciliationRulesV14.validate(availableLines, accumulated, match)
                }
                accumulated += match
            }
        }
        val activeBusinessKeys = lines.filter { it.active }.map {
            Triple(it.documentGe360Id, it.materialGe360Id, it.jobsiteGe360Id)
        }
        require(activeBusinessKeys.distinct().size == activeBusinessKeys.size) {
            "Backup V13: attribuzioni attive duplicate"
        }
        val scannerRows = JSONObject(archive.readText(file, "modules/scanner.json"))
            .getJSONArray("documents")
        val documents = (0 until scannerRows.length()).associate { i ->
            val row = scannerRows.getJSONObject(i)
            row.getString("ge360_id") to (
                row.optString("type").uppercase(java.util.Locale.ROOT) to
                    row.optString("jobsite_id"))
        }.toMutableMap()
        val materialRows = JSONObject(stockJson).getJSONArray("materials")
        val materials = (0 until materialRows.length()).associate { i ->
            val item = materialRows.getJSONObject(i)
            item.getString("ge360Id") to item.optString("unit")
        }.toMutableMap()
        val jobRows = JSONObject(archive.readText(file, "modules/cantieri.json"))
            .getJSONArray("jobsites")
        val jobIds = (0 until jobRows.length()).map {
            jobRows.getJSONObject(it).getString("ge360Id")
        }.toMutableSet()
        if (!replaceAll) {
            val ds = DocumentStore(context)
            val ms = MaterialInventoryStore(context)
            val js = JobsiteStore(context)
            try {
                ds.list().forEach {
                    documents.putIfAbsent(it.ge360Id,
                        it.type.uppercase(java.util.Locale.ROOT) to it.jobsiteId)
                }
                ms.list().forEach { materials.putIfAbsent(it.ge360Id, it.unit) }
                jobIds += js.list().map { it.ge360Id }
            } finally { closeAll(ds, ms, js) }
        }
        val scannerFiles = archive.readManifest(file).optJSONObject("scannerFiles")
            ?: JSONObject()
        lines.filter { it.active }.forEach { row ->
            require(scannerFiles.has(row.documentGe360Id)) {
                "Backup V13: PDF della fattura/DDT confermata assente dal pacchetto"
            }
        }
        // Voided historical rows may legitimately outlive their source PDF.
        // Only ACTIVE attribution is required to have live referential proof.
        lines.filter { it.active }.forEach { row ->
            val doc = documents[row.documentGe360Id]
                ?: error("Backup V13: fattura/DDT senza documento Scanner")
            require(doc.first == row.documentKind) {
                "Backup V13: tipologia documento diversa dalla riga confermata"
            }
            require(doc.second.isBlank() || doc.second == row.jobsiteGe360Id) {
                "Backup V13: cantiere diverso da quello sul documento Scanner"
            }
            val unit = materials[row.materialGe360Id]
                ?: error("Backup V13: materiale non presente")
            require(unit.trim().equals(row.unit.trim(), ignoreCase = true)) {
                "Backup V13: unità materiale diversa dalla riga attribuita"
            }
            require(row.jobsiteGe360Id.isBlank() || row.jobsiteGe360Id in jobIds) {
                "Backup V13: cantiere associato non presente"
            }
        }
    }

    fun preflightCrossModuleLinks(
        file: File, replaceAll: Boolean
    ): RestoreLinksV10.Report {
        val incoming = RestoreGraphV11.Data(
            links = RestoreLinksV10.Snapshot(
                clients = archive.readText(file, "modules/clienti.json"),
                jobs = archive.readText(file, "modules/cantieri.json"),
                estimates = archive.readText(file, "modules/preventivi.json"),
                scanner = archive.readText(file, "modules/scanner.json"),
                gallery = archive.readText(file, "modules/galleria.json"),
                floorPlans = readOptionalModule(file, "modules/planimetrie.json"),
                jobsiteArchive = readOptionalModule(file, "modules/jobsite-archive.json")
            ),
            daily = readOptionalModule(file, "modules/giornata.json"),
            finances = archive.readText(file, "modules/spese.json")
        )
        val clients = ClientStore(context)
        val jobs = JobsiteStore(context)
        val estimates = EstimateStore(context)
        val plans = FloorPlanStore(context)
        val documents = DocumentStore(context)
        val gallery = GalleryStore(context)
        val daily = DailyStore(context)
        val finances = FinanceStore(context)
        val jobsiteArchive = JobsiteArchiveStore(context)
        try {
            val local = RestoreGraphV11.Data(
                links = RestoreLinksV10.Snapshot(
                    clients = clients.exportJson(),
                    jobs = jobs.exportJson(),
                    estimates = estimates.exportJson(),
                    scanner = documents.exportJson(),
                    gallery = gallery.exportJson(),
                    floorPlans = plans.exportJson(),
                    jobsiteArchive = jobsiteArchive.exportJson()
                ),
                daily = daily.exportJson(prepareCatalog = false),
                finances = finances.exportJson()
            )
            JobsiteWorkflowStore(context).use { workflow ->
                OperationsRestorePolicy.check(workflow.exportJson(), readOptionalModule(file,"modules/centro-cantiere.json"),
                    local.daily,incoming.daily,replaceAll)
            }
            return RestoreGraphV11.check(incoming, local, replaceAll)
        } finally {
            closeAll(clients, jobs, estimates, plans, documents, gallery, daily, finances, jobsiteArchive)
        }
    }

    fun preflightRestore(file: File) {
        java.util.zip.ZipFile(file).use { zip ->
            if (zip.getEntry(InvoiceAllocationStore.BACKUP_PATH) != null) {
                InvoiceAllocationStore.decode(archive.readText(file, InvoiceAllocationStore.BACKUP_PATH))
            }
        }
        val required = listOf(
            "modules/clienti.json",
            "modules/cantieri.json",
            "modules/messaggi.json",
            "modules/spese.json",
            "modules/scanner.json",
            "modules/preventivi.json",
            "modules/attrezzi.json",
            "modules/galleria.json",
            "modules/fisco-settings.json"
        )
        required.forEach { path ->
            val parsed = JSONObject(archive.readText(file, path))
            require(parsed.length() > 0) { "Modulo backup vuoto o non valido: $path" }
        }
        runCatching { archive.readText(file, "modules/giornata.json") }.getOrNull()?.let {
            require(JSONObject(it).length() > 0) { "Modulo Giornata non valido" }
        }
        runCatching { archive.readText(file, "modules/fir.json") }.getOrNull()?.let {
            require(JSONObject(it).length() > 0) { "Modulo FIR non valido" }
        }
        runCatching { archive.readText(file, "modules/centro-cantiere.json") }.getOrNull()?.let {
            require(JSONObject(it).length() > 0) { "Modulo Centro Cantiere non valido" }
        }
        runCatching { archive.readText(file, "modules/jobsite-archive.json") }.getOrNull()?.let {
            require(JSONObject(it).length() > 0) { "Modulo Cartella Cantiere non valido" }
        }
        runCatching { archive.readText(file, "modules/planimetrie.json") }.getOrNull()?.let {
            val parsed = JSONObject(it)
            require(parsed.optString("schema") == FloorPlanStore.BACKUP_SCHEMA) { "Modulo Planimetrie non valido" }
        }
        val optionalSchemas = mapOf(
            "modules/preventivi-rooms.json" to EstimateRoomStore.BACKUP_SCHEMA,
            "modules/preventivi-lifecycle.json" to EstimateLifecycleStore.BACKUP_SCHEMA,
            "modules/preventivi-customizations.json" to PreventiviCustomizationStore.FULL_BACKUP_SCHEMA,
            "modules/attrezzi-custom-packs.json" to CustomWorkPackStore.BACKUP_SCHEMA,
            "modules/compensi.json" to CompensationStore.SCHEMA,
            "modules/agenda.json" to AgendaStore.SCHEMA,
            "modules/furgone.json" to VanPreparationStore.BACKUP_SCHEMA
        )
        optionalSchemas.forEach { (path, schema) ->
            runCatching { archive.readText(file, path) }.getOrNull()?.let { json ->
                require(JSONObject(json).optString("schema") == schema) { "Modulo backup non valido: $path" }
            }
        }
    }

    /**
     * All *incoming* agreement attachments must exist in the backup and match
     * their own SHA/size/MIME before touching any local module database.
     * Existing local attachments absent from older ZIPs remain checked during
     * merge by restoreMetricAgreementFiles().
     */
    fun preflightAgreementEvidence(file: File, manifest: JSONObject) {
        val json = JSONObject(archive.readText(file, "modules/preventivi.json"))
        if (json.has("metricAgreementAttachments")) require(
            json.optJSONArray("metricAgreementAttachments") != null
        ) { "Elenco documenti degli accordi non valido" }
        if (manifest.has("metricAgreementFiles")) require(
            manifest.optJSONObject("metricAgreementFiles") != null
        ) { "Indice documentale nel manifest non valido" }
        val list = json.optJSONArray("metricAgreementAttachments") ?: JSONArray()
        val map = manifest.optJSONObject("metricAgreementFiles") ?: JSONObject()
        val ids = mutableSetOf<String>()
        for (i in 0 until list.length()) {
            val record = MetricAgreementAttachmentV5.fromJson(list.getJSONObject(i))
            require(record.valid() && ids.add(record.ge360Id)) {
                "Backup con documento di accordo duplicato o non valido"
            }
            val expected = "files/metric-agreements/" +
                MetricAgreementFilesV5.fileFor(context, record).name
            val actual = map.optString(record.ge360Id)
            require(actual == expected) {
                "File accordo mancante o percorso non coerente: ${record.fileName}"
            }
            val valid = archive.openEntry(file, actual).use { input ->
                MetricAgreementFilesV5.matchesBackupStream(record, input)
            }
            require(valid) {
                "Backup non ripristinabile: documento diverso dal registro SHA-256 (${record.fileName})"
            }
        }
        val keys = map.keys()
        while (keys.hasNext()) {
            require(keys.next() in ids) {
                "Manifest con allegato accordo senza metadati corrispondenti"
            }
        }
    }

    private fun readOptionalModule(file: File, path: String): String? =
        java.util.zip.ZipFile(file).use { zip ->
            val entry = zip.getEntry(path) ?: return@use null
            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }


    private fun safe(value: String) = value.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { UUID.randomUUID().toString() }

    private fun closeAll(vararg closeables: AutoCloseable) = closeables.forEach { runCatching { it.close() } }
}
