package com.speedplus.app.ui.optimize

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedplus.app.data.HistoryRecorder
import com.speedplus.app.data.HistoryStore
import com.speedplus.app.core.dns.DnsAdvice
import com.speedplus.app.core.dns.DnsBenchmark
import com.speedplus.app.core.dns.DnsRecommender
import com.speedplus.app.core.dns.DnsRowResult
import com.speedplus.app.core.network.LatencyProbe
import com.speedplus.app.core.network.LatencyResult
import com.speedplus.app.core.network.NetworkMonitor
import com.speedplus.app.core.network.NetworkSnapshot
import com.speedplus.app.core.network.SpeedPreset
import com.speedplus.app.core.network.SpeedResult
import com.speedplus.app.core.network.SpeedStage
import com.speedplus.app.core.network.SpeedTestEngine
import com.speedplus.app.core.network.SpeedTestException
import com.speedplus.app.core.optimize.Finding
import com.speedplus.app.core.optimize.MetricChange
import com.speedplus.app.core.optimize.Metrics
import com.speedplus.app.core.optimize.OptimizeMath
import com.speedplus.app.core.optimize.Overall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class RunKind { BASELINE, VERIFY }

/** Everything measured in one run (before or after). */
data class RunData(
    val network: NetworkSnapshot,
    val metrics: Metrics,
    val latency: LatencyResult,
    val dnsRows: List<DnsRowResult>,
    val speed: SpeedResult?
)

sealed interface OptUiState {
    data object Idle : OptUiState

    data class Measuring(val kind: RunKind, val label: String) : OptUiState

    /** Baseline is done. [notice] shows a problem from a later action, if any. */
    data class Report(
        val baseline: RunData,
        val advice: DnsAdvice,
        val findings: List<Finding>,
        val includeSpeed: Boolean,
        val notice: String?
    ) : OptUiState

    data class Compared(
        val baseline: RunData,
        val after: RunData,
        val changes: List<MetricChange>,
        val overall: Overall,
        /** null when no change was suggested, true/false when it could be checked. */
        val dnsApplied: Boolean?,
        val advice: DnsAdvice,
        val restoreText: String
    ) : OptUiState

    data class Error(val message: String) : OptUiState
}

/** Thrown when the network type changes in the middle of a run. */
private class NetworkChangedException : Exception()

/** An error whose message is meant to be shown as it is. */
private class OptimizeException(message: String) : Exception(message)

class OptimizeViewModel(app: Application) : AndroidViewModel(app) {

    /** null means the first reading has not arrived yet. */
    val network: StateFlow<NetworkSnapshot?> = NetworkMonitor(app).snapshots
        .stateIn<NetworkSnapshot?>(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            null
        )

    private val _state = MutableStateFlow<OptUiState>(OptUiState.Idle)
    val state: StateFlow<OptUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var generation = 0

    /** Same size for the before and the after run, so they are comparable. */
    private val preset = SpeedPreset.LIGHT

    fun isBusy(): Boolean = job?.isActive == true

    fun start(includeSpeed: Boolean) {
        if (isBusy()) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _state.value = OptUiState.Error("No internet, mate. Nothing to test.")
            return
        }

        job = viewModelScope.launch {
            _state.value = OptUiState.Measuring(RunKind.BASELINE, "Starting")
            try {
                val run = measure(begin, includeSpeed, RunKind.BASELINE)
                val advice = DnsRecommender.recommend(
                    rows = run.dnsRows,
                    privateDnsActive = begin.privateDnsActive,
                    privateDnsHost = begin.privateDnsHost
                )
                val findings = OptimizeMath.diagnose(begin, run.metrics, advice)
                _state.value = OptUiState.Report(run, advice, findings, includeSpeed, null)
            } catch (e: CancellationException) {
                _state.value = OptUiState.Idle
                throw e
            } catch (e: Exception) {
                _state.value = OptUiState.Error(messageFor(e))
            }
        }
    }

    /** Runs the very same tests again and compares with the baseline. */
    fun verify() {
        if (isBusy()) return
        val report = _state.value as? OptUiState.Report ?: return
        val now = network.value
        if (now == null || !now.connected) {
            _state.value = report.copy(notice = "No internet, mate. Nothing to test.")
            return
        }
        if (now.transport != report.baseline.network.transport) {
            _state.value = report.copy(
                notice = "You are on a different kind of network than in the first run, " +
                    "so a comparison would not be fair. Go back to the same network or start again."
            )
            return
        }

        val gen = generation
        job = viewModelScope.launch {
            _state.value = OptUiState.Measuring(RunKind.VERIFY, "Starting")
            try {
                val after = measure(now, report.includeSpeed, RunKind.VERIFY)
                val changes = OptimizeMath.compare(report.baseline.metrics, after.metrics)
                val wanted = report.advice.privateDnsHost
                val applied: Boolean? =
                    if (wanted == null) null
                    else now.privateDnsActive && wanted.equals(now.privateDnsHost, ignoreCase = true)
                val compared = OptUiState.Compared(
                    baseline = report.baseline,
                    after = after,
                    changes = changes,
                    overall = OptimizeMath.overall(changes),
                    dnsApplied = applied,
                    advice = report.advice,
                    restoreText = describeRestore(report.baseline.network)
                )
                _state.value = compared
                HistoryStore.get(getApplication<Application>()).add(
                    HistoryRecorder.optimize(
                        compared.overall, compared.changes, after.metrics, now.transport
                    )
                )
            } catch (e: CancellationException) {
                // Reset during verify must not resurrect the old report.
                if (gen == generation) {
                    _state.value = report.copy(notice = "The check was cancelled.")
                }
                throw e
            } catch (e: Exception) {
                if (gen == generation) {
                    _state.value = report.copy(notice = messageFor(e))
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** Called when the person leaves the screen while a test runs. */
    fun leave() {
        if (_state.value is OptUiState.Measuring) job?.cancel()
    }

    fun reset() {
        generation++
        job?.cancel()
        _state.value = OptUiState.Idle
    }

    private fun messageFor(e: Exception): String = when (e) {
        is NetworkChangedException ->
            "Network changed mid-test, so that result got binned."
        is OptimizeException -> e.message ?: "The test failed."
        is SpeedTestException -> e.message ?: "The speed test failed."
        else -> "That test flopped. Check your line and give it another go."
    }

    /** Words for undoing the change. Android does not let apps change Private DNS. */
    private fun describeRestore(before: NetworkSnapshot): String {
        val previous = when {
            before.privateDnsActive && !before.privateDnsHost.isNullOrEmpty() ->
                "\"Private DNS provider hostname\" with ${before.privateDnsHost}"
            before.privateDnsActive -> "Automatic"
            else -> "Off (or Automatic, if your network has no encrypted DNS)"
        }
        return "To undo: open network settings, go to Private DNS and set it back to $previous."
    }

    // ------------------------------------------------------------ measuring

    /** Runs one full set of tests and stops it if the network type changes. */
    private suspend fun measure(
        begin: NetworkSnapshot,
        includeSpeed: Boolean,
        kind: RunKind
    ): RunData = coroutineScope {
        var changed = false
        val work = async { doMeasure(begin, includeSpeed, kind) }
        val watcher = launch {
            network.collect { now ->
                if (now != null && (!now.connected || now.transport != begin.transport)) {
                    changed = true
                    work.cancel()
                }
            }
        }
        try {
            work.await()
        } catch (e: CancellationException) {
            if (changed) throw NetworkChangedException() else throw e
        } finally {
            watcher.cancel()
        }
    }

    private suspend fun doMeasure(
        begin: NetworkSnapshot,
        includeSpeed: Boolean,
        kind: RunKind
    ): RunData {
        val prefix = if (kind == RunKind.BASELINE) "Before" else "After"
        fun say(text: String) {
            _state.value = OptUiState.Measuring(kind, "$prefix: $text")
        }

        say("measuring latency")
        val latency = LatencyProbe().run()
        if (latency.stats.received == 0) {
            throw OptimizeException(
                "Test server said nothing. Check your line and give it another go."
            )
        }

        say("comparing DNS servers")
        val rows = DnsBenchmark().run(begin.dnsServers, begin.privateDnsHost) { done, total, label, _ ->
            say("DNS $done of $total ($label)")
        }

        var speed: SpeedResult? = null
        if (includeSpeed) {
            say("speed test")
            speed = SpeedTestEngine(preset).run { p ->
                val part = when (p.stage) {
                    SpeedStage.LATENCY -> "checking latency"
                    SpeedStage.DOWNLOAD -> "download"
                    SpeedStage.UPLOAD -> "upload"
                }
                say("speed test, $part")
            }
        }

        return RunData(
            network = begin,
            metrics = OptimizeMath.metrics(latency, rows, speed, begin),
            latency = latency,
            dnsRows = rows,
            speed = speed
        )
    }
}
