package com.proxdash.data

import android.os.SystemClock
import com.proxdash.network.ConnectionProblem
import com.proxdash.network.ConnectionTester
import com.proxdash.network.EndpointAddress
import com.proxdash.network.ProxmoxSession
import com.proxdash.network.TlsPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap

data class DashboardState(
    val snapshot: LiveSnapshot? = null,
    val history: List<LiveSnapshot> = emptyList(),
    val loading: Boolean = true,
    val stale: Boolean = false,
    val error: String? = null,
)

/** One foreground poll loop and one snapshot shared by every dashboard section. */
class LiveDashboard(private val connectionStore: ConnectionStore, private val settings: SettingsRepository) {
    private val mutableState = MutableStateFlow(DashboardState())
    val state: StateFlow<DashboardState> = mutableState
    private val mutableDetail = MutableStateFlow(GuestDetailState())
    val detailState: StateFlow<GuestDetailState> = mutableDetail
    private val mutablePower = MutableStateFlow<PowerProgress?>(null)
    val powerState: StateFlow<PowerProgress?> = mutablePower
    private val powerLock = Mutex()
    private val mutableTaskLog = MutableStateFlow(TaskLogState())
    val taskLogState: StateFlow<TaskLogState> = mutableTaskLog
    private val mutableRrd = MutableStateFlow(RrdState())
    val rrdState: StateFlow<RrdState> = mutableRrd
    private var job: Job? = null
    private var cachedConfig: ServerConfig? = null
    private var previousSample: LiveSnapshot? = null
    private var previousSampleElapsedMillis: Long? = null
    private var lastAuxAttemptElapsedMillis = 0L
    private var storageCache: List<StorageSnapshot>? = null
    private var tasksCache: List<TaskSnapshot>? = null
    private var storageUpdatedAtMillis: Long? = null
    private var tasksUpdatedAtMillis: Long? = null
    private var auxEndpoint: EndpointKind? = null
    private var hostRrdCache: RrdPoint? = null
    private var disksCache: List<DiskSnapshot>? = null
    private var clusterCache: ClusterSnapshot? = null
    private val sessions = ConcurrentHashMap<EndpointKind, ProxmoxSession>()
    private val poller = LivePoller<LiveSnapshot>()

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            combine(connectionStore.config, settings.settings) { config, prefs -> config to prefs.refreshSeconds }
                .collectLatest { (config, seconds) ->
                    poller.stop()
                    if (!config.completed || config.kind != ServerKind.PROXMOX || config.nodeName.isBlank()) return@collectLatest
                    if (config.copy(lastActive = null) != cachedConfig) {
                        cachedConfig = config.copy(lastActive = null)
                        sessions.clear()
                        previousSample = null
                        previousSampleElapsedMillis = null
                        lastAuxAttemptElapsedMillis = 0
                        storageCache = null
                        tasksCache = null
                        storageUpdatedAtMillis = null
                        tasksUpdatedAtMillis = null
                        auxEndpoint = null
                        hostRrdCache = null
                        disksCache = null
                        clusterCache = null
                        poller.clear()
                        mutableState.value = DashboardState()
                        mutableRrd.value = RrdState()
                        mutableTaskLog.value = TaskLogState()
                    }
                    coroutineScope {
                        poller.start(this, seconds * 1000L, fetch = {
                            val raw = fetch(config)
                            val sampledAt = SystemClock.elapsedRealtime()
                            val snapshot = GuestRateCalculator.addRates(raw, previousSample,
                                previousSampleElapsedMillis?.let { sampledAt - it } ?: 0)
                            previousSample = raw
                            previousSampleElapsedMillis = sampledAt
                            snapshot
                        }, onSuccess = { snapshot ->
                            mutableState.value = DashboardState(snapshot = snapshot, history = poller.history.value, loading = false)
                        }, onFailure = { failure ->
                            mutableState.value = mutableState.value.copy(
                                loading = false, stale = mutableState.value.snapshot != null,
                                error = ConnectionTester.mapFailure(failure).message,
                            )
                        })
                        awaitCancellation()
                    }
                }
        }
    }

    fun stop() {
        poller.stop()
        job?.cancel()
        job = null
    }

    suspend fun runPower(target: PowerTarget, action: PowerAction) = withContext(Dispatchers.IO) {
        if (!powerLock.tryLock()) return@withContext
        mutablePower.value = PowerProgress(action, target, null, "Submitting")
        try {
            val endpoint = mutableState.value.snapshot?.endpoint
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val session = sessions[endpoint]
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            ProxmoxPowerProvider(session).run(target, action) { mutablePower.value = it }
            if (!target.isHost && mutablePower.value?.state == "Complete") {
                mutableState.value.snapshot?.guests?.firstOrNull { it.type == target.guestType && it.vmid == target.vmid }
                    ?.let { loadDetail(it) }
            }
        } catch (cancelled: CancellationException) {
            mutablePower.value = PowerProgress(action, target, mutablePower.value?.upid, "Unknown",
                "Tracking was interrupted. Check recent tasks before retrying.")
            throw cancelled
        } catch (failure: Exception) {
            mutablePower.value = PowerProgress(action, target, mutablePower.value?.upid, "Failed",
                ConnectionTester.mapFailure(failure).message)
        } finally {
            powerLock.unlock()
        }
    }

    suspend fun loadTaskLog(upid: String) = withContext(Dispatchers.IO) {
        mutableTaskLog.value = TaskLogState(upid = upid, loading = true)
        try {
            val endpoint = mutableState.value.snapshot?.endpoint
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val session = sessions[endpoint]
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val node = connectionStore.config.first().nodeName
            mutableTaskLog.value = TaskLogState(upid, TaskLogParser.parse(session.get("nodes/$node/tasks/$upid/log")))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutableTaskLog.value = TaskLogState(upid, error = ConnectionTester.mapFailure(failure).message)
        }
    }

    suspend fun loadHistory(range: HistoryRange, guest: GuestSnapshot? = null, storage: String? = null) = withContext(Dispatchers.IO) {
        if (range == HistoryRange.LIVE) return@withContext
        val node = guest?.node ?: connectionStore.config.first().nodeName
        val path = when {
            guest != null -> "nodes/$node/${guest.type}/${guest.vmid}/rrddata"
            storage != null -> "nodes/$node/storage/$storage/rrddata"
            else -> "nodes/$node/rrddata"
        }
        if (mutableRrd.value.path == path && mutableRrd.value.range == range && mutableRrd.value.points != null) return@withContext
        mutableRrd.value = RrdState(path, range, loading = true)
        try {
            val endpoint = mutableState.value.snapshot?.endpoint
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val session = sessions[endpoint]
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val reply = session.get(path, mapOf("timeframe" to range.apiValue!!, "cf" to "AVERAGE"))
            mutableRrd.value = RrdState(path, range, RrdHistoryParser.parse(reply))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            mutableRrd.value = RrdState(path, range, error = ConnectionTester.mapFailure(failure).message)
        }
    }

    suspend fun loadDetail(guest: GuestSnapshot) = withContext(Dispatchers.IO) {
        val key = "${guest.type}-${guest.vmid}"
        mutableDetail.value = GuestDetailState(guestKey = key, loading = true)
        try {
            val config = connectionStore.config.first()
            val endpoint = mutableState.value.snapshot?.endpoint
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val session = sessions[endpoint]
                ?: throw IllegalArgumentException("Wait for the server to reconnect.")
            val node = guest.node ?: config.nodeName
            val base = "nodes/$node/${guest.type}/${guest.vmid}"
            val current = session.get("$base/status/current")
            suspend fun optional(path: String, query: Map<String, String> = emptyMap()): kotlinx.serialization.json.JsonObject? =
                try { session.get(path, query) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            val guestConfig = optional("$base/config")
            val snapshots = optional("$base/snapshot")
            val tasks = optional("nodes/$node/tasks", mapOf("vmid" to guest.vmid.toString()))
            val agentBase = "$base/agent"
            val network = if (guest.type == "qemu" && guest.status == "running") optional("$agentBase/network-get-interfaces") else null
            val os = if (network != null) optional("$agentBase/get-osinfo") else null
            val fs = if (network != null) optional("$agentBase/get-fsinfo") else null
            mutableDetail.value = GuestDetailState(key, GuestDetailParser.parse(current, guestConfig, snapshots, tasks, network, os, fs))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutableDetail.value = GuestDetailState(key, error = ConnectionTester.mapFailure(failure).message)
        }
    }

    private suspend fun fetch(config: ServerConfig): LiveSnapshot {
        var lastFailure: Exception? = null
        val candidates = EndpointAddress.candidates(config)
        for ((kind, base) in candidates) {
            try {
                val session = sessions[kind] ?: run {
                    val secret = connectionStore.secretFor(config)
                        ?: throw IllegalArgumentException("Saved credential is unavailable. Edit the connection.")
                    ProxmoxSession.create(TlsPolicy.client(config, kind), base, config, secret)
                        .also { sessions[kind] = it }
                }
                val node = config.nodeName
                val host = session.get("nodes/$node/status")
                val resources = session.get("cluster/resources")
                if (auxEndpoint != kind) {
                    auxEndpoint = kind
                    lastAuxAttemptElapsedMillis = 0
                    storageCache = null
                    tasksCache = null
                    storageUpdatedAtMillis = null
                    tasksUpdatedAtMillis = null
                    hostRrdCache = null
                    disksCache = null
                    clusterCache = null
                }
                val nowElapsed = SystemClock.elapsedRealtime()
                if (lastAuxAttemptElapsedMillis == 0L || nowElapsed - lastAuxAttemptElapsedMillis >= 30_000L) {
                    lastAuxAttemptElapsedMillis = nowElapsed
                    try {
                        storageCache = LiveSnapshotParser.storage(session.get("nodes/$node/storage"))
                        storageUpdatedAtMillis = System.currentTimeMillis()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Optional endpoint must not hide live host metrics. */ }
                    try {
                        tasksCache = LiveSnapshotParser.tasks(session.get("nodes/$node/tasks"))
                        tasksUpdatedAtMillis = System.currentTimeMillis()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Task permissions can differ from node status permissions. */ }
                    try {
                        hostRrdCache = RrdHistoryParser.parse(session.get("nodes/$node/rrddata",
                            mapOf("timeframe" to "hour", "cf" to "AVERAGE"))).lastOrNull()
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* RRD can be unavailable on a fresh node. */ }
                    try { disksCache = LiveSnapshotParser.disks(session.get("nodes/$node/disks/list")) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Disk health requires a separate permission and may be unavailable. */ }
                    try { clusterCache = LiveSnapshotParser.cluster(session.get("cluster/status")) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* Standalone or restricted nodes may not expose cluster status. */ }
                }
                if (config.lastActive != kind) connectionStore.recordActive(kind)
                return LiveSnapshotParser.parse(host, resources, kind, System.currentTimeMillis()).copy(
                    storage = storageCache, tasks = tasksCache,
                    storageUpdatedAtMillis = storageUpdatedAtMillis, tasksUpdatedAtMillis = tasksUpdatedAtMillis,
                    hostRrd = hostRrdCache,
                    disks = disksCache, cluster = clusterCache,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                lastFailure = failure
                val type = ConnectionTester.mapFailure(failure).kind
                val transport = type in setOf(ConnectionProblem.DNS, ConnectionProblem.TIMEOUT, ConnectionProblem.UNREACHABLE)
                if (config.addressMode != AddressMode.AUTOMATIC || kind == EndpointKind.REMOTE || !transport) break
            }
        }
        throw lastFailure ?: IllegalArgumentException("No server address is configured.")
    }
}
