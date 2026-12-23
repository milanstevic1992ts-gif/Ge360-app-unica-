package it.edilmilan.ge360.sync

import it.edilmilan.ge360.AssistantLink
import it.edilmilan.ge360.home.HomeJarvisChatView
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import it.edilmilan.ge360.core.bridge.BridgeHttpException
import it.edilmilan.ge360.core.backup.BackupBusyException
import java.net.SocketTimeoutException
import java.io.IOException
import it.edilmilan.ge360.core.backup.BackupOperationGate
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import it.edilmilan.ge360.agenda.AgendaStore
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.attrezzi.CustomWorkPackStore
import it.edilmilan.ge360.attrezzi.MaterialCostStoreV15
import it.edilmilan.ge360.attrezzi.MaterialDocumentEvidenceStoreV13
import it.edilmilan.ge360.attrezzi.VanPreparationPlan
import it.edilmilan.ge360.attrezzi.VanPreparationStore
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteArchiveStore
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.fisco.RegistroFiscoSync
import it.edilmilan.ge360.galleria.GalleryStore
import it.edilmilan.ge360.giornata.DailyStore
import it.edilmilan.ge360.giornata.CompensationStore
import it.edilmilan.ge360.messaggi.TemplateStore
import it.edilmilan.ge360.messaggi.MessagePullSnapshot
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.EstimateLifecycleStore
import it.edilmilan.ge360.preventivi.EstimateRoomStore
import it.edilmilan.ge360.preventivi.PreventiviCustomizationStore
import it.edilmilan.ge360.preventivi.WorkProgressStore
import it.edilmilan.ge360.planimetrie.FloorPlanStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.FirStore
import it.edilmilan.ge360.scanner.InvoiceAllocationStore
import it.edilmilan.ge360.spese.FinanceStore
import org.json.JSONArray
import it.edilmilan.ge360.scanner.PanelDecisions
import it.edilmilan.ge360.scanner.SecretaryAnswers
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Sincronizzazione leggera App Unica -> GE360 Data Hub.
 *
 * Il telefono resta offline-first e continua a salvare nei propri store locali. Quando il
 * backend configurato per Jarvis e' raggiungibile, gli stessi export JSON usati dal backup
 * vengono pubblicati come snapshot di modulo su /api/v1/sync/push.
 *
 * Non esegue merge automatici: un dispositivo senza revisione nota può inizializzare soltanto
 * moduli server vuoti; in seguito ogni divergenza viene segnalata e non viene sovrascritta.
 */
object DataHubSyncCoordinator {
    data class SyncSummary(
        val configured: Boolean,
        val pushed: Int,
        val unchanged: Int,
        val conflicts: Int,
        val failed: Int,
        val message: String,
        val uncertain: Int = 0,
        val skipped: Boolean = false,
        val pending: Int = 0,
        val offline: Boolean = false
    ) {
        val ok: Boolean get() = configured && !skipped && !offline && failed == 0 && conflicts == 0 &&
            uncertain == 0 && pending == 0 && pushed + unchanged > 0
    }

    private data class ModuleSnapshot(
        val name: String,
        val schema: String,
        val clientUpdatedAt: Long,
        val payload: JSONObject
    )

    private const val PREFS = "ge360_datahub_sync"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_LAST_ATTEMPT = "last_attempt_at"
    private const val KEY_LAST_SUCCESS = "last_success_at"
    private const val KEY_LAST_STATUS = "last_status"
    private const val KEY_REV_PREFIX = "revision_"
    private const val KEY_CHECKSUM_PREFIX = "checksum_"
    private const val KEY_SERVER_URL = "revision_server_url"
    private const val KEY_LOCAL_HASH = "local_hash_v1_"
    private const val KEY_PENDING = "pending_v1_"
    private const val KEY_ATTEMPT_PROOF = "attempt_wire_checksum_v1_"
    private const val KEY_PULL = "pull_inflight_messaggi_v1"
    private const val PULL_MODULE = "messaggi"

    data class PullPreview(
        val endpoint: String, val revision: Int, val checksum: String,
        val before: String, val target: String, val remoteCount: Int, val localCount: Int,
        val recovering: Boolean, val otherChanged: List<String>
    )

    private data class PullMarker(val endpoint: String, val revision: Int, val checksum: String,
                                  val before: String, val target: String) {
        fun encode() = JSONObject().put("endpoint", endpoint).put("revision", revision)
            .put("checksum", checksum).put("before", before).put("target", target).toString()
        companion object {
            fun decode(raw: String): PullMarker {
                val o = JSONObject(raw)
                val entry = PullMarker(o.getString("endpoint"), o.getInt("revision"),
                    o.getString("checksum"), o.getString("before"), o.getString("target"))
                require(entry.revision > 0 && listOf(entry.checksum, entry.before, entry.target)
                    .all { it.matches(Regex("^[0-9a-f]{64}$")) })
                return entry
            }
        }
    }

    fun pullRecoveryPending(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_PULL)

    private fun <T> pullAsync(context: Context, callback: (Result<T>) -> Unit, work: (Context) -> T) {
        val app = context.applicationContext
        fun deliverPull(result: Result<T>) {
            Handler(Looper.getMainLooper()).post { callback(result) }
        }
        if (persistenceUncertain || !running.compareAndSet(false, true)) {
            deliverPull(Result.failure(IllegalStateException("Data Hub occupato o salvataggio non confermato")))
            return
        }
        try {
            thread(name = "ge360-datahub-pull", isDaemon = true) {
                val result = try {
                    runCatching {
                        BackupOperationGate.runExclusive {
                            RestoreRecoveryState.journal(app).requireIdle()
                            work(app)
                        }
                    }
                } finally { running.set(false) }
                deliverPull(result)
            }
        } catch (_: Exception) {
            running.set(false)
            deliverPull(Result.failure(IllegalStateException("Impossibile avviare ricezione")))
        }
    }

    fun previewPull(context: Context, callback: (Result<PullPreview>) -> Unit) =
        pullAsync(context, callback) { app -> preparePull(app).first }

    fun applyPull(context: Context, preview: PullPreview, callback: (Result<String>) -> Unit) =
        pullAsync(context, callback) { app ->
            // Re-read both server and local data after explicit confirmation.
            val (fresh, remote) = preparePull(app)
            require(fresh.copy(otherChanged = emptyList()) == preview.copy(otherChanged = emptyList())) {
                "Dati cambiati dopo anteprima: ripeti la verifica"
            }
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val marker = PullMarker(fresh.endpoint, fresh.revision, fresh.checksum, fresh.before, fresh.target)
            check(persist(prefs.edit().putString(KEY_PULL, marker.encode()))) { "Registro ricezione non salvato" }
            val store = TemplateStore(app)
            try {
                val local = JSONObject(store.exportJson()).apply { remove("exportedAt") }
                val actual = MessagePullSnapshot.checksum(local)
                when (PullSafety.recover(actual, marker.before, marker.target)) {
                    PullSafety.Recovery.NOT_APPLIED -> store.applyVerifiedPull(remote.payload, marker.before, marker.target)
                    PullSafety.Recovery.APPLIED -> Unit
                    PullSafety.Recovery.BLOCKED -> error("Messaggi cambiati: ricezione sospesa")
                }
                val after = JSONObject(store.exportJson()).apply { remove("exportedAt") }
                check(MessagePullSnapshot.checksum(after) == marker.target) { "Verifica locale non riuscita" }
                // Atomic preferences commit: if the process dies between DB commit
                // and this commit, the marker blocks push and allows exact recovery.
                check(persist(prefs.edit()
                    .putInt(KEY_REV_PREFIX + PULL_MODULE, marker.revision)
                    .putString(KEY_CHECKSUM_PREFIX + PULL_MODULE, marker.checksum)
                    .putString(KEY_LOCAL_HASH + PULL_MODULE, LocalSnapshotFingerprint.calculate(MessagePullSnapshot.SCHEMA, after))
                    .remove(KEY_PULL))) { "Ricezione applicata, conferma locale non salvata: riavvia GE360" }
            } finally { store.close() }
            "Messaggi ricevuti: ${fresh.remoteCount} modelli · revisione ${fresh.revision}"
        }

    private fun preparePull(context: Context): Pair<PullPreview, MessagePullProtocol.Remote> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val config = SecureBridgeSettings(context).get(BridgeService.JARVIS)
        val endpoint = config.baseUrl.trimEnd('/')
        require(config.configured && prefs.getString(KEY_SERVER_URL, null) == endpoint) {
            "Ricezione bloccata: inizializza prima la sincronizzazione con questo server"
        }
        require(!prefs.contains(KEY_PENDING + PULL_MODULE)) { "Messaggi con modifiche o invii in coda: ricezione bloccata" }
        val http = JsonHttpClient()
        val state = DataHubProtocol.state(http.request(config, "/api/v1/sync/state",
            timeoutMs = STATE_TIMEOUT_MS, followRedirects = false).jsonObject())
        val changed = state.filter { (name, value) ->
            name != PULL_MODULE && (value.revision != prefs.getInt(KEY_REV_PREFIX + name, 0) ||
                value.checksum != prefs.getString(KEY_CHECKSUM_PREFIX + name, null))
        }.keys.sorted()
        val remoteState = state[PULL_MODULE] ?: error("Messaggi non presenti sul server")
        val remote = MessagePullProtocol.parse(http.request(config, "/api/v1/sync/module/messaggi",
            timeoutMs = MODULE_TIMEOUT_MS, followRedirects = false,
            maxResponseChars = JsonHttpClient.MAX_MODULE_CHARS).jsonObject(), remoteState)
        val store = TemplateStore(context)
        val local = try { JSONObject(store.exportJson()).apply { remove("exportedAt") } }
            finally { store.close() }
        val actual = MessagePullSnapshot.checksum(local)
        val localHash = LocalSnapshotFingerprint.calculate(MessagePullSnapshot.SCHEMA, local)
        val marker = prefs.getString(KEY_PULL, null)?.let(PullMarker.Companion::decode)
        val before = if (marker != null) {
            require(marker.endpoint == endpoint && marker.revision == remote.revision &&
                marker.checksum == remote.checksum && marker.target == remote.checksum &&
                PullSafety.recover(actual, marker.before, marker.target) != PullSafety.Recovery.BLOCKED) {
                "Ricezione precedente non riconciliabile: dati conservati"
            }
            marker.before
        } else {
            // The previously acknowledged server checksum must also describe
            // the actual clean local payload, not merely a syntactically valid ACK.
            require(actual == prefs.getString(KEY_CHECKSUM_PREFIX + PULL_MODULE, null)) {
                "Baseline Messaggi non verificabile: sincronizzazione o riconciliazione necessaria"
            }
            require(PullSafety.eligible(prefs.getInt(KEY_REV_PREFIX + PULL_MODULE, 0),
                remote.revision, prefs.getString(KEY_LOCAL_HASH + PULL_MODULE, null), localHash,
                prefs.getString(KEY_CHECKSUM_PREFIX + PULL_MODULE, null), remote.checksum, false)) {
                "Ricezione bloccata: baseline assente, nessuna nuova versione o modifiche locali non sincronizzate"
            }
            actual
        }
        return PullPreview(endpoint, remote.revision, remote.checksum, before, remote.checksum,
            remote.count, local.getJSONArray("templates").length(), marker != null, changed) to remote
    }
    data class ConflictRow(val name: String, val kind: String, val knownRevision: Int?, val remoteRevision: Int)
    data class ConflictPreview(
        val endpoint: String, val row: ConflictRow, val remoteChecksum: String,
        val remoteFingerprint: String, val localFingerprint: String,
        val queueRecord: String?, val knownChecksum: String?, val attemptProof: String?,
        val differences: List<String>, val totalDifferences: Int,
        val checksumVerified: Boolean, val canReconcile: Boolean, val converged: Boolean
    )

    private data class ConflictContext(
        val prefs: android.content.SharedPreferences,
        val config: it.edilmilan.ge360.core.bridge.BridgeServiceConfig,
        val endpoint: String, val server: Map<String, DataHubProtocol.State>,
        val snapshots: List<ModuleSnapshot>
    )

    private fun conflictContext(context: Context): ConflictContext {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val config = SecureBridgeSettings(context).get(BridgeService.JARVIS)
        val endpoint = config.baseUrl.trimEnd('/')
        require(config.configured && prefs.getString(KEY_SERVER_URL, null) == endpoint) {
            "Endpoint non riconosciuto"
        }
        val server = DataHubProtocol.state(JsonHttpClient().request(config, "/api/v1/sync/state",
            timeoutMs = STATE_TIMEOUT_MS, followRedirects = false).jsonObject())
        return ConflictContext(prefs, config, endpoint, server, collectSnapshots(context))
    }

    private fun classifyConflict(c: ConflictContext, snapshot: ModuleSnapshot): ConflictRow {
        val name = snapshot.name
        val knownKey = KEY_REV_PREFIX + name
        val known = if (c.prefs.contains(knownKey)) c.prefs.getInt(knownKey, 0) else null
        val remote = c.server[name]
        val entry = c.prefs.getString(KEY_PENDING + name, null)?.let(SyncQueueEntry.Companion::decode)
        val kind = ConflictResolutionPolicy.classify(known, c.prefs.getString(KEY_CHECKSUM_PREFIX + name, null),
            c.prefs.getString(KEY_LOCAL_HASH + name, null),
            LocalSnapshotFingerprint.calculate(snapshot.schema, snapshot.payload),
            remote?.revision ?: 0, remote?.checksum, entry?.uncertain == true,
            name == PULL_MODULE && c.prefs.contains(KEY_PULL))
        return ConflictRow(name, kind.name, known, remote?.revision ?: 0)
    }

    fun inspectConflicts(context: Context, callback: (Result<List<ConflictRow>>) -> Unit) =
        pullAsync(context, callback) { app ->
            val c = conflictContext(app)
            val rows = c.snapshots.map { classifyConflict(c, it) }
            rows.sortedWith(compareBy<ConflictRow> { it.kind == "CLEAN" }.thenBy { it.name })
        }

    fun compareConflict(context: Context, name: String, callback: (Result<ConflictPreview>) -> Unit) =
        pullAsync(context, callback) { app -> prepareConflict(app, name) }

    private fun prepareConflict(context: Context, name: String): ConflictPreview {
        val c = conflictContext(context)
        val local = c.snapshots.single { it.name == name }
        val row = classifyConflict(c, local)
        val remote = c.server[name] ?: error("Modulo assente sul server: nessuna sostituzione consentita")
        // Name is taken only from the known local module list.
        val wire = JsonHttpClient().request(c.config, "/api/v1/sync/module/$name",
            timeoutMs = MODULE_TIMEOUT_MS, followRedirects = false,
            maxResponseChars = JsonHttpClient.MAX_MODULE_CHARS).jsonObject()
        require(wire.get("name") == name && wire.get("schema") == local.schema &&
            wire.get("serverRevision") is Number &&
            wire.get("serverRevision").toString() == remote.revision.toString() &&
            wire.get("checksum") == remote.checksum) { "Snapshot remoto cambiato o incompatibile" }
        val remotePayload = wire.getJSONObject("payload")
        val verified = if (name == PULL_MODULE) {
            MessagePullProtocol.parse(wire, remote)
            true
        } else WireChecksumCandidate.candidate(remotePayload) == remote.checksum
        val remoteHash = LocalSnapshotFingerprint.calculate(local.schema, remotePayload)
        val localHash = LocalSnapshotFingerprint.calculate(local.schema, local.payload)
        val rawQueue = c.prefs.getString(KEY_PENDING + name, null)
        val entry = rawQueue?.let(SyncQueueEntry.Companion::decode)
        val knownChecksum = c.prefs.getString(KEY_CHECKSUM_PREFIX + name, null)
        val proof = c.prefs.getString(KEY_ATTEMPT_PROOF + name, null)
        val matchingProof = ConflictResolutionPolicy.proofMatches(entry, proof, remote.checksum)
        // Old outbox entries have no exact wire proof. Only the strict
        // integer/string Messaggi schema can reconcile those legacy entries.
        val pullPending = c.prefs.contains(KEY_PULL)
        val attempted = !pullPending && (matchingProof || (name == PULL_MODULE && proof == null)) &&
            ConflictResolutionPolicy.canReconcile(entry, row.knownRevision, knownChecksum,
                remote.revision, remoteHash, verified,
                unchangedProof = matchingProof && remote.checksum == entry?.attemptedServerChecksum)
        val converged = !pullPending && ConflictResolutionPolicy.canAdoptConverged(
            row.knownRevision, knownChecksum, c.prefs.getString(KEY_LOCAL_HASH + name, null),
            remote.revision, localHash, remoteHash,
            verified && WireChecksumCandidate.outbound(local.payload) == remote.checksum,
            entry?.uncertain == true)
        val differences = ConflictSnapshotComparison.compare(local.payload, remotePayload)
        return ConflictPreview(c.endpoint, row, remote.checksum, remoteHash, localHash,
            rawQueue, knownChecksum, proof, differences.take(30).map { diff ->
                // Display field names, never row values. Arrays compared as multisets;
                // unequal records are not asserted to be edits of the same identity.
                val field = diff.field.take(80).replace(Regex("[^A-Za-z0-9_.-]"), "?")
                when {
                    diff.orderOnly -> "$field: stesso contenuto, ordine diverso"
                    diff.onlyLocal != null -> "$field: Android ${diff.localCount}, server ${diff.remoteCount} · solo Android ${diff.onlyLocal}, solo server ${diff.onlyRemote}"
                    else -> "$field: contenuto o struttura differente"
                }
            }, differences.size, verified, attempted || converged, converged)
    }

    fun reconcileConflict(context: Context, preview: ConflictPreview, callback: (Result<String>) -> Unit) =
        pullAsync(context, callback) { app ->
            require(preview.canReconcile)
            val fresh = prepareConflict(app, preview.row.name)
            require(fresh == preview && fresh.canReconcile) { "Versioni cambiate: ripeti il confronto" }
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val entry = fresh.queueRecord?.let(SyncQueueEntry.Companion::decode)
            require(fresh.converged || entry?.uncertain == true)
            val editor = prefs.edit()
                .putInt(KEY_REV_PREFIX + fresh.row.name, fresh.row.remoteRevision)
                .putString(KEY_CHECKSUM_PREFIX + fresh.row.name, fresh.remoteChecksum)
                .putString(KEY_LOCAL_HASH + fresh.row.name, fresh.remoteFingerprint)
                .remove(KEY_ATTEMPT_PROOF + fresh.row.name)
            // Do not touch the business database. A newer local edit remains
            // queued; even edits after this scan are detected by the next push.
            val remaining = SyncQueueEntry.capture(entry?.clearAttempt(), fresh.remoteFingerprint,
                fresh.localFingerprint, System.currentTimeMillis())
            if (remaining == null) editor.remove(KEY_PENDING + fresh.row.name)
            else editor.putString(KEY_PENDING + fresh.row.name, remaining.encode())
            check(persist(editor)) { "Riconciliazione non salvata" }
            if (remaining == null) "Contenuto server verificato e revisione riconciliata"
            else "Versione server verificata; ulteriori modifiche Android conservate in coda"
        }

    private const val MIN_INTERVAL_MS = 15_000L
    private const val STATE_TIMEOUT_MS = 10_000
    private const val MODULE_TIMEOUT_MS = 30_000
    private const val PUSH_TIMEOUT_MS = 60_000
    private const val WAKE_PAUSE_MS = 2_000L
    private val running = AtomicBoolean(false)
    @Volatile private var lastAttemptElapsed: Long? = null
    // A failed synchronous preferences commit may still mutate the in-memory
    // SharedPreferences instance. Do not trust it for any later POST this process.
    @Volatile private var persistenceUncertain = false
    @Volatile private var unreadable = emptySet<String>()

    private fun deliver(callback: ((SyncSummary) -> Unit)?, result: SyncSummary) {
        if (callback != null) Handler(Looper.getMainLooper()).post { callback(result) }
    }

    private fun skipped(message: String) = SyncSummary(true, 0, 0, 0, 0, message, skipped = true)

    private fun failureMessage(error: Throwable, writing: Boolean): String = when (error) {
        is BackupBusyException -> "Altra operazione di backup o ripristino in corso"
        is SocketTimeoutException -> if (writing) "Timeout durante invio: esito non confermato" else "Timeout lettura stato server"
        is BridgeHttpException -> when (error.code) {
            401, 403 -> "Accesso Data Hub rifiutato (HTTP ${error.code})"
            422 -> "Modulo o richiesta non supportata (HTTP 422)"
            else -> "Data Hub HTTP ${error.code}"
        }
        is IOException -> if (writing) "Connessione interrotta: esito non confermato" else "Data Hub non raggiungibile"
        else -> if (writing) "Conferme server non valide" else "Stato o dati Data Hub non validi"
    }

    fun syncAsync(
        context: Context,
        force: Boolean = false,
        callback: ((SyncSummary) -> Unit)? = null
    ) {
        val app = context.applicationContext
        if (persistenceUncertain) {
            deliver(callback, skipped("Salvataggio revisioni non confermato: riavvia GE360 prima di riprovare"))
            return
        }
        if (!running.compareAndSet(false, true)) {
            deliver(callback, skipped("Sincronizzazione già in corso"))
            return
        }
        val elapsed = SystemClock.elapsedRealtime()
        val previous = lastAttemptElapsed
        if (!force && previous != null && elapsed - previous < MIN_INTERVAL_MS) {
            running.set(false)
            deliver(callback, skipped("Sincronizzazione rinviata: richiesta troppo ravvicinata"))
            return
        }
        lastAttemptElapsed = elapsed
        try {
            thread(name = "ge360-datahub-sync", isDaemon = true) {
                deliver(callback, runClaimed(app))
            }
        } catch (_: Exception) {
            running.set(false)
            deliver(callback, SyncSummary(true, 0, 0, 0, 1, "Impossibile avviare sincronizzazione"))
        }
    }

    /** Background entry point: same rules as [syncAsync], on the caller's worker thread. */
    fun syncBlocking(context: Context): SyncSummary {
        if (persistenceUncertain) return skipped("Salvataggio revisioni non confermato: riavvia GE360 prima di riprovare")
        if (!running.compareAndSet(false, true)) return skipped("Sincronizzazione già in corso")
        lastAttemptElapsed = SystemClock.elapsedRealtime()
        return runClaimed(context.applicationContext)
    }

    /** The caller already owns [running]; it is always released here. */
    private fun runClaimed(app: Context): SyncSummary {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return try {
            prefs.edit().putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis()).apply()
            val result = try {
                BackupOperationGate.runExclusive {
                    RestoreRecoveryState.journal(app).requireIdle()
                    syncNow(app)
                }
            } catch (error: Exception) {
                SyncSummary(true, 0, 0, 0, 1, failureMessage(error, false))
            }
            val editor = prefs.edit().putString(KEY_LAST_STATUS, result.message)
            if (result.ok) editor.putLong(KEY_LAST_SUCCESS, System.currentTimeMillis())
            editor.apply()
            result
        } catch (_: Exception) {
            SyncSummary(true, 0, 0, 0, 1, "Errore salvataggio stato sincronizzazione")
        } finally {
            running.set(false)
        }
    }

    fun lastStatus(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_STATUS, "").orEmpty()

    fun lastSuccessAt(context: Context): Long =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_SUCCESS, 0L)

    fun pendingCount(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .all.keys.count { it.startsWith(KEY_PENDING) }

    private fun persist(editor: android.content.SharedPreferences.Editor): Boolean {
        val saved = runCatching { editor.commit() }.getOrDefault(false)
        if (!saved) persistenceUncertain = true
        return saved
    }

    private fun syncNow(context: Context): SyncSummary {
        val config = SecureBridgeSettings(context).get(BridgeService.JARVIS)
        if (!config.configured) {
            return SyncSummary(
                configured = false,
                pushed = 0,
                unchanged = 0,
                conflicts = 0,
                failed = 0,
                message = "Data Hub non configurato: usa lo stesso backend impostato in Jarvis"
            )
        }

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_PULL)) return SyncSummary(true, 0, 0, 1, 0,
            "Ricezione Messaggi incompleta: completa la verifica di recupero prima di inviare dati",
            pending = pendingCount(context))
        val endpoint = config.baseUrl.trimEnd('/')
        val storedEndpoint = prefs.getString(KEY_SERVER_URL, null)
        val http = JsonHttpClient()
        if (storedEndpoint != null && storedEndpoint != endpoint) {
            val remote = try { readState(http, config) } catch (error: Exception) { return stateFailure(context, error) }
            if (!DataHubSyncSafety.sameServer(confirmedStates(prefs), remote)) return SyncSummary(true, 0, 0, 1, 0,
                "Indirizzo Data Hub cambiato e archivio diverso: coda conservata, riconciliazione necessaria",
                pending = pendingCount(context))
            if (!persist(prefs.edit().putString(KEY_SERVER_URL, endpoint))) return SyncSummary(true, 0, 0, 0, 1,
                "Nuovo indirizzo non salvato: invio sospeso", pending = pendingCount(context))
        }

        // Capture local changes BEFORE contacting the server. No network is
        // required to persist the queue. No business payload is copied to prefs.
        val snapshots = collectSnapshots(context)
        require(snapshots.isNotEmpty() && snapshots.distinctBy { it.name }.size == snapshots.size)
        val fingerprints = snapshots.associate { it.name to LocalSnapshotFingerprint.calculate(it.schema, it.payload) }
        val queue = linkedMapOf<String, SyncQueueEntry>()
        val capture = prefs.edit().putString(KEY_SERVER_URL, endpoint)
        snapshots.forEach { snapshot ->
            val name = snapshot.name
            val previous = prefs.getString(KEY_PENDING + name, null)?.let(SyncQueueEntry.Companion::decode)
            val confirmed = prefs.getString(KEY_LOCAL_HASH + name, null)
            val entry = SyncQueueEntry.capture(previous, confirmed, fingerprints.getValue(name), System.currentTimeMillis())
            if (entry == null) capture.remove(KEY_PENDING + name).remove(KEY_ATTEMPT_PROOF + name)
            else {
                queue[name] = entry
                capture.putString(KEY_PENDING + name, entry.encode())
            }
        }
        if (!persist(capture)) return SyncSummary(true, 0, 0, 0, 1,
            "Salvataggio coda non confermato: invio sospeso", pending = queue.size)

        // Unknown/retired module intents must never disappear silently.
        val retired = prefs.all.keys.filter { it.startsWith(KEY_PENDING) }
            .map { it.removePrefix(KEY_PENDING) }.filter { it !in fingerprints }
        val server = try { readState(http, config) } catch (error: Exception) { return stateFailure(context, error) }

        // Ask what this server accepts: one unknown module would reject the whole request.
        val capabilities = runCatching { http.request(config, "/api/v1/capabilities", timeoutMs = STATE_TIMEOUT_MS,
            followRedirects = false).jsonObject() }.getOrNull()
        val supported = DataHubProtocol.supported(capabilities, fingerprints.keys)
        val appliesOnce = DataHubProtocol.appliesOnce(capabilities)
        if (!settleLostReplies(prefs, queue, fingerprints, server)) return SyncSummary(true, 0, 0, 0, 1,
            "Conferme recuperate ma non salvate: riavvia GE360", pending = pendingCount(context))
        val unsupported = fingerprints.keys.filter { it !in supported && it !in server }.sorted()

        val ready = linkedMapOf<String, JSONObject>()
        val bases = linkedMapOf<String, Int>()
        val conflictNames = linkedSetOf<String>()
        val issues = linkedSetOf<String>()
        var unchanged = 0
        var pushed = 0
        var failed = 0
        var uncertain = 0
        snapshots.filter { it.name !in unsupported }.forEach { snapshot ->
            val name = snapshot.name
            val current = server[name]
            val revision = current?.revision ?: 0
            val checksum = current?.checksum.orEmpty()
            val knownKey = KEY_REV_PREFIX + name
            val known = prefs.getInt(knownKey, 0)
            val knownChecksum = prefs.getString(KEY_CHECKSUM_PREFIX + name, null)
            val entry = queue[name]
            val localHash = prefs.getString(KEY_LOCAL_HASH + name, null)
            val invalidBaseline = localHash != null && (!prefs.contains(knownKey) ||
                known <= 0 || knownChecksum.isNullOrBlank())
            // Also verify clean modules remotely: skipping an upload must not hide
            // an external edit, server reset, or ambiguous previous POST.
            if (invalidBaseline || !DataHubSyncSafety.canPush(prefs.contains(knownKey), known, revision) ||
                (knownChecksum != null && knownChecksum != checksum) ||
                (entry != null && !entry.canRetryAgainst(revision, checksum))) {
                conflictNames += name
            } else if (entry == null) {
                unchanged++
            } else if (!ConflictResolutionPolicy.mayRetryUncertain(entry, appliesOnce)) {
                // Reading the old state is not proof that the previous POST
                // finished. Preserve its evidence rather than send a new write.
                uncertain++
                issues += "Invio precedente non confermato: apri Centro conflitti"
            } else {
                bases[name] = revision
                ready[name] = JSONObject()
                    .put("name", name)
                    .put("schema", snapshot.schema)
                    .put("baseRevision", revision)
                    .put("clientUpdatedAt", snapshot.clientUpdatedAt)
                    .put("payload", snapshot.payload)
            }
        }

        if (ready.isNotEmpty() && !persistenceUncertain) {
            val device = deviceId(prefs)
            // Older backends may reject either new module. Do not lose legacy acknowledgements.
            val batches = DataHubProtocol.pushBatches(ready.keys)
            for (names in batches) {
                if (persistenceUncertain || Thread.currentThread().isInterrupted) {
                    failed += names.size
                    issues += "Invio sospeso: operazioni mantenute in coda"
                    continue
                }
                val body = JSONObject().put("deviceId", device)
                    .put("modules", JSONArray().apply { names.forEach { put(ready.getValue(it)) } })
                // Write ahead: if Android dies after POST begins, the next sync
                // will know the exact pre-attempt server state.
                val marking = prefs.edit()
                val beforeAttempt = names.associateWith { queue.getValue(it) }
                val proofBefore = names.associateWith { prefs.getString(KEY_ATTEMPT_PROOF + it, null) }
                // A definite refusal says nothing about an older lost reply: keep that older evidence.
                fun restoreProof(editor: android.content.SharedPreferences.Editor, name: String, uncertain: Boolean) {
                    val older = proofBefore.getValue(name)
                    if (uncertain && older != null) editor.putString(KEY_ATTEMPT_PROOF + name, older)
                    else editor.remove(KEY_ATTEMPT_PROOF + name)
                }
                names.forEach { name ->
                    val entry = queue.getValue(name).markAttempt(bases.getValue(name), server[name]?.checksum.orEmpty())
                    queue[name] = entry
                    marking.putString(KEY_PENDING + name, entry.encode())
                    val checksum = WireChecksumCandidate.outbound(ready.getValue(name).getJSONObject("payload"))
                    if (checksum == null) marking.remove(KEY_ATTEMPT_PROOF + name)
                    else marking.putString(KEY_ATTEMPT_PROOF + name, ConflictResolutionPolicy.encodeProof(entry, checksum))
                }
                if (!persist(marking)) {
                    failed += names.size
                    issues += "Coda invio non salvata: richiesta non spedita"
                    continue
                }
                val acks = try {
                    val response = http.request(config, "/api/v1/sync/push", "POST", body,
                        timeoutMs = PUSH_TIMEOUT_MS, followRedirects = false)
                    DataHubProtocol.acknowledgements(response.jsonObject(), device,
                        names.associateWith { bases.getValue(it) },
                        names.mapNotNull { name -> server[name]?.let { name to it.checksum } }.toMap())
                } catch (error: Exception) {
                    if (error is BridgeHttpException && error.code in setOf(401, 403, 422)) {
                        failed += names.size
                        val rejected = prefs.edit()
                        names.forEach { name ->
                            val remaining = queue.getValue(name).afterRejectedRetry(beforeAttempt.getValue(name))
                            rejected.putString(KEY_PENDING + name, remaining.encode())
                            restoreProof(rejected, name, remaining.uncertain)
                        }
                        if (!persist(rejected)) issues += "Stato rifiuto non salvato"
                    } else {
                        uncertain += names.size
                    }
                    issues += failureMessage(error, true)
                    continue
                }
                val accepted = acks.filter { it.accepted }
                val editor = prefs.edit()
                accepted.forEach {
                    editor.putInt(KEY_REV_PREFIX + it.name, it.revision)
                    editor.putString(KEY_CHECKSUM_PREFIX + it.name, it.checksum)
                    editor.putString(KEY_LOCAL_HASH + it.name, fingerprints.getValue(it.name))
                    editor.remove(KEY_PENDING + it.name).remove(KEY_ATTEMPT_PROOF + it.name)
                }
                acks.filterNot { it.accepted }.forEach {
                    val remaining = queue.getValue(it.name).afterRejectedRetry(beforeAttempt.getValue(it.name))
                    editor.putString(KEY_PENDING + it.name, remaining.encode())
                    restoreProof(editor, it.name, remaining.uncertain)
                }
                if (persist(editor)) {
                    pushed += accepted.count { it.status != "unchanged" }
                    unchanged += accepted.count { it.status == "unchanged" }
                } else {
                    uncertain += accepted.size
                    issues += "Conferme ricevute ma coda/revisioni non salvate; riavvia GE360"
                }
                acks.filterNot { it.accepted }.forEach {
                    if (it.status == "conflict") conflictNames += it.name
                    else {
                        failed++
                        issues += "Checksum rifiutato dal server"
                    }
                }
            }
        } else if (ready.isNotEmpty()) {
            failed += ready.size
            issues += "Invio sospeso: persistenza non confermata"
        }

        check(pushed + unchanged + failed + uncertain + conflictNames.size + unsupported.size == snapshots.size)
        val pending = pendingCount(context)
        // A courtesy to the panel on the server: its outcome never changes this sync.
        if (DataHubProtocol.acceptsReport(capabilities) && !persistenceUncertain) runCatching {
            http.request(config, "/api/v1/sync/report", "POST",
                DataHubProtocol.report(deviceId(prefs), pending, conflictNames),
                timeoutMs = STATE_TIMEOUT_MS, followRedirects = false)
        }
        // What Milan chose on the panel. Changes made here leave with the next sync.
        val decided = if (!DataHubProtocol.hasDecisions(capabilities) || persistenceUncertain) 0 else runCatching {
            PanelDecisions.receive(context, http.request(config, "/api/v1/invoices/decisions",
                timeoutMs = STATE_TIMEOUT_MS, followRedirects = false).jsonObject())
        }.getOrDefault(0)
        val completed = if (!DataHubProtocol.hasSecretary(capabilities) || persistenceUncertain) 0 else runCatching {
            SecretaryAnswers.receive(context, http.request(config, "/api/v1/secretary/decisions",
                timeoutMs = STATE_TIMEOUT_MS, followRedirects = false).jsonObject())
        }.getOrDefault(0)
        // What ULTRON asked to write in the lists: it leaves for the server with the next sync.
        val ordered = if (!DataHubProtocol.hasAssistant(capabilities) || persistenceUncertain) emptyList() else runCatching {
            AssistantLink.orders(context).onEach { HomeJarvisChatView.leave(context, it.text) }
        }.getOrDefault(emptyList())
        val message = buildString {
            append("Data Hub: $pushed aggiornati, $unchanged invariati · $pending in coda")
            if (conflictNames.isNotEmpty()) append(" · ${conflictNames.size} conflitti [${conflictNames.sorted().joinToString(", ")}]")
            if (unsupported.isNotEmpty()) append(" · server da aggiornare per: ${unsupported.joinToString(", ")}")
            if (failed > 0) append(" · $failed errori")
            if (uncertain > 0) append(" · $uncertain esiti non confermati")
            if (unreadable.isNotEmpty()) append(" · non leggibili, non inviati: ${unreadable.joinToString()}")
            if (retired.isNotEmpty()) append(" · moduli in coda non più disponibili")
            if (issues.isNotEmpty()) append(" · ${issues.joinToString("; ")}")
            if (decided > 0) append(if (decided == 1) " · 1 scelta del pannello applicata" else " · $decided scelte del pannello applicate")
            if (ordered.isNotEmpty()) append(" · ${ordered.size} segnati da Jarvis")
            if (completed > 0) append(if (completed == 1) " · 1 dato completato dalla Segretaria" else " · $completed dati completati dalla Segretaria")
        }
        return SyncSummary(true, pushed, unchanged, conflictNames.size, failed, message, uncertain, pending = pending)
    }

    /** The first packet after a pause also has to wake the VPN: one more read-only attempt. */
    private fun readState(http: JsonHttpClient,
                          config: it.edilmilan.ge360.core.bridge.BridgeServiceConfig): Map<String, DataHubProtocol.State> {
        fun read() = DataHubProtocol.state(http.request(config, "/api/v1/sync/state",
            timeoutMs = STATE_TIMEOUT_MS, followRedirects = false).jsonObject())
        return try { read() } catch (error: IOException) {
            if (error is BridgeHttpException && !error.isServerError) throw error
            Thread.sleep(WAKE_PAUSE_MS)
            read()
        }
    }

    private fun stateFailure(context: Context, error: Exception): SyncSummary {
        val offline = error is IOException && (error !is BridgeHttpException || error.isServerError)
        val pending = pendingCount(context)
        return SyncSummary(true, 0, 0, 0, if (offline) 0 else 1,
            "Data Hub: ${failureMessage(error, false)} · $pending moduli in coda", pending = pending, offline = offline)
    }

    /** Revisions the server confirmed to this phone; modules with an unknown outcome are left out. */
    private fun confirmedStates(prefs: android.content.SharedPreferences): Map<String, DataHubProtocol.State> =
        prefs.all.keys.filter { it.startsWith(KEY_REV_PREFIX) && it != KEY_SERVER_URL }.map { it.removePrefix(KEY_REV_PREFIX) }
            .filter { prefs.getString(KEY_PENDING + it, null)?.let(SyncQueueEntry.Companion::decode)?.uncertain != true }
            .associateWith { DataHubProtocol.State(prefs.getInt(KEY_REV_PREFIX + it, 0),
                prefs.getString(KEY_CHECKSUM_PREFIX + it, null).orEmpty()) }

    /** Adopts the attempts the server did store. The business databases are not touched. */
    private fun settleLostReplies(prefs: android.content.SharedPreferences, queue: MutableMap<String, SyncQueueEntry>,
                                  fingerprints: Map<String, String>, server: Map<String, DataHubProtocol.State>): Boolean {
        val editor = prefs.edit()
        var settled = 0
        queue.toMap().forEach { (name, entry) ->
            val remote = server[name] ?: return@forEach
            val knownKey = KEY_REV_PREFIX + name
            val known = if (prefs.contains(knownKey)) prefs.getInt(knownKey, 0) else null
            if (!ConflictResolutionPolicy.provenCommitted(entry, known, prefs.getString(KEY_CHECKSUM_PREFIX + name, null),
                    remote.revision, remote.checksum, prefs.getString(KEY_ATTEMPT_PROOF + name, null))) return@forEach
            val sent = requireNotNull(entry.attemptedFingerprint)
            editor.putInt(knownKey, remote.revision).putString(KEY_CHECKSUM_PREFIX + name, remote.checksum)
                .putString(KEY_LOCAL_HASH + name, sent).remove(KEY_ATTEMPT_PROOF + name)
            val remaining = SyncQueueEntry.capture(entry.clearAttempt(), sent, fingerprints.getValue(name), System.currentTimeMillis())
            if (remaining == null) { queue.remove(name); editor.remove(KEY_PENDING + name) }
            else { queue[name] = remaining; editor.putString(KEY_PENDING + name, remaining.encode()) }
            settled++
        }
        return settled == 0 || persist(editor)
    }

    private fun collectSnapshots(context: Context): List<ModuleSnapshot> {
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
        val customWorkPacks = CustomWorkPackStore(context)
        val gallery = GalleryStore(context)

        val failed = mutableSetOf<String>()
        return try {
            listOfNotNull(
                snapshot("clienti", clients.exportJson()),
                snapshot("cantieri", jobs.exportJson(forSync = true)),
                snapshot("centrocantiere", workflow.exportJson(forSync = true)),
                snapshot("jobsite_archive", jobsiteArchive.exportJson()),
                snapshot("giornata", daily.exportJson()),
                snapshot("compensi", compensiSnapshot(compensi, daily)),
                snapshot("messaggi", messages.exportJson()),
                snapshot("spese", finances.exportForSyncJson()),
                snapshot("scanner", documents.exportJson()),
                snapshot("fir", fir.exportJson()),
                snapshot("preventivi", estimates.exportJson()),
                snapshot("preventivi_rooms", estimateRooms.exportJson()),
                snapshot("preventivi_lifecycle", estimateLifecycle.exportJson()),
                snapshot("preventivi_customizations", estimateCustomizations.exportFullJson()),
                snapshot("planimetrie", floorPlans.exportJson()),
                snapshot("attrezzi", toolsPayload(tools.exportJson(forSync = true), VanPreparationStore(context).list())),
                snapshot("attrezzi_custom_packs", customWorkPacks.exportJson()),
                snapshot("galleria", gallery.exportJson()),
                snapshot("fisco_settings", fiscalSettingsJson(context)),
                // Only WORK entries: private ones never leave the phone.
                snapshot("agenda", AgendaStore(context).exportForSyncJson()),
                optional("fisco_registro", failed) { RegistroFiscoSync.esporta(context) },
                optional("materiali_prove", failed) {
                    MaterialDocumentEvidenceStoreV13(context).use { it.exportJson() }.unlessUnused(context, "materiali_prove", "lines")
                },
                optional("materiali_costi", failed) {
                    MaterialCostStoreV15(context).use { it.exportJson() }
                        .unlessUnused(context, "materiali_costi", "invoiceCosts", "budgets")
                },
                optional("ripartizioni", failed) {
                    InvoiceAllocationStore(context).use { it.exportJson() }.unlessUnused(context, "ripartizioni", "rows")
                },
                optional("avanzamento", failed) {
                    WorkProgressStore(context).use { it.exportForSyncJson() }.unlessUnused(context, "avanzamento", "items")
                }
            )
        } finally {
            unreadable = failed
            clients.close()
            jobs.close()
            workflow.close()
            jobsiteArchive.close()
            daily.close()
            compensi.close()
            messages.close()
            finances.close()
            documents.close()
            fir.close()
            estimates.close()
            estimateRooms.close()
            estimateLifecycle.close()
            floorPlans.close()
            tools.close()
            gallery.close()
        }
    }

    /** One unreadable archive must not stop clients, jobsites and the other modules. */
    private fun optional(name: String, failed: MutableSet<String>, export: () -> String?): ModuleSnapshot? =
        runCatching { export()?.let { snapshot(name, it) } }.onFailure { failed += name }.getOrNull()

    /** An archive never used and never sent is skipped; once sent, even an empty one must be updated. */
    private fun String.unlessUnused(context: Context, name: String, vararg lists: String): String? {
        val root = JSONObject(this)
        val sent = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_REV_PREFIX + name)
        return takeIf { sent || lists.any { root.getJSONArray(it).length() > 0 } }
    }

    private fun compensiSnapshot(compensi: CompensationStore, daily: DailyStore): String {
        val root = JSONObject(compensi.exportJson())
        // Display-only projection. Personnel remain authoritative in Giornata.
        root.put("collaborators", JSONArray().apply {
            daily.personnel(false).forEach { person ->
                put(JSONObject()
                    .put("ge360Id", person.ge360Id)
                    .put("name", person.name))
            }
        })
        return root.toString()
    }

    private fun snapshot(name: String, json: String): ModuleSnapshot {
        val root = JSONObject(json)
        val exportedAt = when {
            root.has("exportedAt") -> root.optLong("exportedAt", System.currentTimeMillis())
            root.has("exported_at") -> root.optLong("exported_at", System.currentTimeMillis())
            else -> System.currentTimeMillis()
        }
        // Il timestamp di export cambia a ogni serializzazione e non rappresenta una modifica dei dati.
        root.remove("exportedAt")
        root.remove("exported_at")
        return ModuleSnapshot(
            name = name,
            schema = root.optString("schema").ifBlank { "ge360.$name.v1" },
            clientUpdatedAt = exportedAt,
            payload = root
        )
    }

    private fun toolsPayload(json: String, plans: List<VanPreparationPlan>): String {
        val root = JSONObject(json)
        root.put("vanPreparations", JSONArray().apply {
            plans.forEach { plan ->
                put(
                    JSONObject()
                        .put("id", plan.id)
                        .put("jobsiteId", plan.jobsiteId)
                        .put("jobsiteCode", plan.jobsiteCode)
                        .put("jobsiteTitle", plan.jobsiteTitle)
                        .put("date", plan.date)
                        .put("note", plan.note)
                        .put("toolCount", plan.toolCount)
                        .put("materialCount", plan.materialCount)
                        .put("missingCount", plan.missingCount)
                        .put("completed", plan.completed)
                        .put("updatedAt", plan.updatedAt)
                )
            }
        })
        return root.toString()
    }

    private fun fiscalSettingsJson(context: Context): String {
        val prefs = context.getSharedPreferences("ge360_fisco_settings", Context.MODE_PRIVATE)
        return JSONObject()
            .put("schema", "ge360.fisco.settings.v1")
            .put("inps35", prefs.getBoolean("inps35", false))
            .put("passVat", prefs.getBoolean("passVat", true))
            .put("rate", prefs.getInt("rate", 15))
            .put("privateShare", prefs.getFloat("privateShare", 95f).toDouble())
            .put("stamps", prefs.getInt("stamps", 0))
            .put("exportedAt", System.currentTimeMillis())
            .toString()
    }

    private fun deviceId(prefs: android.content.SharedPreferences): String {
        val current = prefs.getString(KEY_DEVICE_ID, "").orEmpty()
        if (current.isNotBlank()) return current
        val created = "android-${UUID.randomUUID()}"
        if (!runCatching { prefs.edit().putString(KEY_DEVICE_ID, created).commit() }.getOrDefault(false)) {
            persistenceUncertain = true
            error("Identità dispositivo non salvata")
        }
        return created
    }
}
