package com.v2ray.ang.vm

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SimpleModeSelector
import com.v2ray.ang.handler.SimpleServerSnapshot
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class SimpleModeUiState(
    val isBusy: Boolean = false,
    @StringRes val stageResId: Int? = null,
    val selectedRemark: String = "",
    val selectedDelayMillis: Long = 0L,
    val quality: SimpleModeSelector.Quality = SimpleModeSelector.Quality.NONE,
    val region: String = AppConfig.SIMPLE_REGION_AUTO,
    val availableRegions: List<String> = listOf(AppConfig.SIMPLE_REGION_AUTO),
    val logLines: List<String> = emptyList(),
    @StringRes val errorResId: Int? = null
)

class SimpleModeViewModel(application: Application) : BaseViewModel(application) {

    private val _simpleState = MutableStateFlow(
        SimpleModeUiState(region = loadRegion())
    )
    val simpleState: StateFlow<SimpleModeUiState> = _simpleState.asStateFlow()

    private var connectJob: Job? = null

    private fun loadRegion(): String {
        return MmkvManager.decodeSettingsString(AppConfig.PREF_SIMPLE_REGION, AppConfig.SIMPLE_REGION_AUTO)
            ?: AppConfig.SIMPLE_REGION_AUTO
    }

    fun setRegion(region: String) {
        val normalized = region.uppercase()
        MmkvManager.encodeSettings(AppConfig.PREF_SIMPLE_REGION, normalized)
        _simpleState.update { it.copy(region = normalized, errorResId = null) }
        refreshSnapshot()
    }

    fun setQuality(isRunning: Boolean) {
        _simpleState.update {
            it.copy(quality = SimpleModeSelector.qualityFor(it.selectedDelayMillis, isRunning))
        }
    }

    fun refreshSnapshot() {
        connectJob?.let { if (it.isActive) return }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val snapshots = readSnapshots()
                val regions = buildRegions(snapshots)
                val selectedGuid = MmkvManager.getSelectServer()
                val selected = snapshots.find { it.guid == selectedGuid }
                _simpleState.update {
                    it.copy(
                        availableRegions = regions,
                        selectedRemark = selected?.remark.orEmpty(),
                        selectedDelayMillis = selected?.delayMillis ?: 0L
                    )
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "SimpleMode: refresh snapshot failed", e)
            }
        }
    }

    private fun pushLog(line: String) {
        _simpleState.update {
            it.copy(logLines = (it.logLines + line).takeLast(6), errorResId = null)
        }
    }

    private fun fail(@StringRes resId: Int, e: Exception? = null) {
        if (e != null && e !is CancellationException) {
            LogUtil.e(AppConfig.TAG, "SimpleMode: failed", e)
        }
        _simpleState.update { it.copy(isBusy = false, stageResId = null, errorResId = resId) }
    }

    private suspend fun readSnapshots(): List<SimpleServerSnapshot> = withContext(Dispatchers.IO) {
        MmkvManager.decodeAllServerList().mapNotNull { guid ->
            val profile = MmkvManager.decodeServerConfig(guid) ?: return@mapNotNull null
            val delay = MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L
            SimpleServerSnapshot(
                guid = guid,
                remark = profile.remarks.orEmpty(),
                serverHost = profile.server.orEmpty(),
                delayMillis = delay
            )
        }
    }

    private fun buildRegions(snapshots: List<SimpleServerSnapshot>): List<String> {
        val present = snapshots.map { SimpleModeSelector.detectRegion(it.remark, it.serverHost) }.toSet()
        val ordered = SimpleModeSelector.regionOrder.filter {
            it == AppConfig.SIMPLE_REGION_AUTO || it in present
        }
        return ordered.ifEmpty { listOf(AppConfig.SIMPLE_REGION_AUTO) }
    }

    private fun shortRemark(remark: String): String {
        val clean = remark.trim().ifEmpty { "…" }
        return if (clean.length <= 28) clean else clean.take(27) + "…"
    }

    /**
     * Direct TCP ping of the region candidates, same semantics as the app's
     * "test all (tcping)": reachable hosts get their delay stored, the rest -1.
     * Runs off the main thread with bounded parallelism and a global timeout.
     */
    private suspend fun tcpPingScope(
        snapshots: List<SimpleServerSnapshot>,
        region: String
    ): List<SimpleServerSnapshot> {
        val inScope = SimpleModeSelector.filterByRegion(snapshots, region)
        val ordered = inScope.sortedWith(
            compareBy(
                { SimpleModeSelector.priorityOf(SimpleModeSelector.detectRegion(it.remark, it.serverHost)) },
                { if (it.delayMillis > 0) 0 else 1 }
            )
        ).take(MAX_TCP_PING)
        if (ordered.isEmpty()) return snapshots
        withTimeoutOrNull(TCP_PING_BUDGET_MS) {
            supervisorScope {
                val semaphore = Semaphore(TCP_PING_PARALLELISM)
                ordered.map { snap ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            MmkvManager.encodeServerTestDelayMillis(snap.guid, measureOne(snap.guid))
                        }
                    }
                }.forEach { job ->
                    runCatching { job.await() }
                }
            }
        }
        return withContext(Dispatchers.IO) { readSnapshots() }
    }

    private fun measureOne(guid: String): Long {
        val profile = MmkvManager.decodeServerConfig(guid) ?: return -1L
        if (profile.configType.isComplexType()) return -1L
        val host = profile.server.orEmpty()
        val port = profile.serverPort?.toIntOrNull() ?: return -1L
        if (host.isBlank() || port <= 0) return -1L
        return runCatching {
            SpeedtestManager.socketConnectTime(host, port, TCP_PING_TIMEOUT_MS)
        }.getOrDefault(-1L)
    }

    /**
     * The auto algorithm from the request:
     * 1. look for a working non-RU server, connect it;
     * 2. refresh subscriptions (proxy first, direct fallback is inside
     *    AngConfigManager.updateConfigViaSubAll);
     * 3. re-pick the fastest server in the chosen region (RU never in AUTO);
     * 4. verify and report.
     *
     * @param requestStart called on the main thread with the chosen guid so the
     * Activity can run the VPN permission flow before LauncherManager.startService.
     */
    fun smartConnect(
        context: Context,
        requestStart: (String) -> Unit,
        isRunning: () -> Boolean
    ) {
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            _simpleState.update {
                it.copy(
                    isBusy = true,
                    errorResId = null,
                    stageResId = R.string.simple_stage_checking,
                    logLines = emptyList()
                )
            }
            try {
                // 1. Pre-check: any working non-Russian server with a sane ping.
                var snapshots = withContext(Dispatchers.IO) { readSnapshots() }
                _simpleState.update { it.copy(availableRegions = buildRegions(snapshots)) }
                val region = _simpleState.value.region
                val preCandidate = withContext(Dispatchers.Default) {
                    SimpleModeSelector.firstUsable(snapshots)
                }
                if (preCandidate != null) {
                    pushLog(context.getString(R.string.simple_log_found, shortRemark(preCandidate.remark)))
                    withContext(Dispatchers.IO) { MmkvManager.setSelectServer(preCandidate.guid) }
                    _simpleState.update {
                        it.copy(
                            selectedRemark = preCandidate.remark,
                            selectedDelayMillis = preCandidate.delayMillis
                        )
                    }
                    requestStart(preCandidate.guid)
                    delay(1500)
                } else {
                    pushLog(context.getString(R.string.simple_log_no_working))
                }

                // 2. Refresh subscriptions (with proxy when connected, direct fallback inside).
                _simpleState.update { it.copy(stageResId = R.string.simple_stage_updating) }
                val updateResult = withContext(Dispatchers.IO) {
                    AngConfigManager.updateConfigViaSubAll()
                }
                if (updateResult.configCount <= 0 || updateResult.successCount <= 0) {
                    pushLog(context.getString(R.string.simple_log_update_failed))
                    fail(R.string.simple_error_update_failed)
                    return@launch
                }
                pushLog(context.getString(R.string.simple_log_updated, updateResult.configCount))

                // 3. Fresh TCP ping of the region candidates, then pick the fastest.
                _simpleState.update { it.copy(stageResId = R.string.simple_stage_pinging) }
                val inScopeCount = withContext(Dispatchers.Default) {
                    SimpleModeSelector.filterByRegion(snapshots, region).size
                }
                pushLog(context.getString(R.string.simple_log_pinging, inScopeCount))
                snapshots = tcpPingScope(snapshots, region)
                _simpleState.update { it.copy(availableRegions = buildRegions(snapshots)) }
                val best = withContext(Dispatchers.Default) {
                    SimpleModeSelector.pickBest(snapshots, region)
                }
                if (best == null) {
                    pushLog(context.getString(R.string.simple_log_no_server_region))
                    fail(
                        if (region == AppConfig.SIMPLE_REGION_AUTO) {
                            R.string.simple_error_no_servers
                        } else {
                            R.string.simple_error_region_unavailable
                        }
                    )
                    return@launch
                }
                withContext(Dispatchers.IO) { MmkvManager.setSelectServer(best.guid) }
                _simpleState.update {
                    it.copy(
                        selectedRemark = best.remark,
                        selectedDelayMillis = best.delayMillis,
                        stageResId = R.string.simple_stage_connecting
                    )
                }
                pushLog(
                    context.getString(
                        R.string.simple_log_connecting,
                        shortRemark(best.remark),
                        best.delayMillis
                    )
                )
                requestStart(best.guid)

                // 4. Final verify: selection kept + acceptable ping.
                delay(2500)
                val keptGuid = withContext(Dispatchers.IO) { MmkvManager.getSelectServer() }
                val fresh = withContext(Dispatchers.IO) { readSnapshots() }
                    .find { it.guid == best.guid }
                if (keptGuid == best.guid && fresh != null && fresh.delayMillis > 0) {
                    _simpleState.update {
                        it.copy(
                            isBusy = false,
                            stageResId = null,
                            errorResId = null,
                            selectedDelayMillis = fresh.delayMillis,
                            quality = SimpleModeSelector.qualityFor(fresh.delayMillis, isRunning())
                        )
                    }
                    pushLog(context.getString(R.string.simple_log_connected))
                } else {
                    _simpleState.update {
                        it.copy(
                            isBusy = false,
                            stageResId = null,
                            quality = SimpleModeSelector.qualityFor(best.delayMillis, isRunning())
                        )
                    }
                    pushLog(context.getString(R.string.simple_log_connected_unverified))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                fail(R.string.simple_error_generic, e)
            }
        }
    }

    fun cancelWork() {
        connectJob?.cancel()
        _simpleState.update { it.copy(isBusy = false, stageResId = null) }
    }

    private companion object {
        const val MAX_TCP_PING = 40
        const val TCP_PING_PARALLELISM = 16
        const val TCP_PING_TIMEOUT_MS = 1000
        const val TCP_PING_BUDGET_MS = 90_000L
    }
}
