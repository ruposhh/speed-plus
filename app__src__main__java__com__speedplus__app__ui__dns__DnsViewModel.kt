package com.speedplus.app.ui.dns

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedplus.app.core.dns.DnsAdvice
import com.speedplus.app.core.dns.DnsBenchmark
import com.speedplus.app.core.dns.DnsRecommender
import com.speedplus.app.core.dns.DnsRowResult
import com.speedplus.app.core.network.NetworkMonitor
import com.speedplus.app.core.network.NetworkSnapshot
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

sealed interface DnsUiState {
    data object Idle : DnsUiState
    data class Running(
        val done: Int,
        val total: Int,
        val label: String,
        val rows: List<DnsRowResult>
    ) : DnsUiState

    data class Done(val rows: List<DnsRowResult>, val advice: DnsAdvice) : DnsUiState
    data class Error(val message: String) : DnsUiState
}

class DnsViewModel(app: Application) : AndroidViewModel(app) {

    /** null means the first reading has not arrived yet. */
    val network: StateFlow<NetworkSnapshot?> = NetworkMonitor(app).snapshots
        .stateIn<NetworkSnapshot?>(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            null
        )

    private val _state = MutableStateFlow<DnsUiState>(DnsUiState.Idle)
    val state: StateFlow<DnsUiState> = _state.asStateFlow()

    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _state.value = DnsUiState.Error("No internet, mate. Nothing to test.")
            return
        }

        job = viewModelScope.launch {
            var interrupted = false
            _state.value = DnsUiState.Running(0, 1, "Starting", emptyList())
            try {
                val rows = coroutineScope {
                    val work = async {
                        DnsBenchmark().run(begin.dnsServers, begin.privateDnsHost) { done, total, label, soFar ->
                            _state.value = DnsUiState.Running(done, total, label, soFar)
                        }
                    }
                    // Results from two different networks must not be mixed.
                    val watcher = launch {
                        network.collect { now ->
                            if (now != null &&
                                (!now.connected || now.transport != begin.transport)
                            ) {
                                interrupted = true
                                work.cancel()
                            }
                        }
                    }
                    try {
                        work.await()
                    } finally {
                        watcher.cancel()
                    }
                }
                val advice = DnsRecommender.recommend(
                    rows = rows,
                    privateDnsActive = begin.privateDnsActive,
                    privateDnsHost = begin.privateDnsHost
                )
                _state.value = DnsUiState.Done(rows, advice)
            } catch (e: CancellationException) {
                if (interrupted) {
                    _state.value = DnsUiState.Error(
                        "Network changed mid-test, so that result got binned."
                    )
                } else {
                    _state.value = DnsUiState.Idle
                    throw e
                }
            } catch (e: Exception) {
                _state.value = DnsUiState.Error(
                    e.message ?: "The DNS test flopped. Check your line and give it another go."
                )
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }
}
