package com.speedplus.app.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedplus.app.core.network.LatencyProbe
import com.speedplus.app.data.HistoryRecord
import com.speedplus.app.data.HistoryStore
import com.speedplus.app.core.network.LatencyResult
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

sealed interface LatencyUiState {
    data object Idle : LatencyUiState
    data object Running : LatencyUiState
    data class Done(val result: LatencyResult) : LatencyUiState
    data class Error(val message: String) : LatencyUiState
}

class HomeViewModel(app: Application) : AndroidViewModel(app) {

    /** null means the first reading has not arrived yet. */
    val network: StateFlow<NetworkSnapshot?> = NetworkMonitor(app).snapshots
        .stateIn<NetworkSnapshot?>(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            null
        )

    /** Last finished speed test from history, so Home shows real numbers. */
    private val _lastSpeed = MutableStateFlow<HistoryRecord?>(null)
    val lastSpeed: StateFlow<HistoryRecord?> = _lastSpeed.asStateFlow()

    init {
        viewModelScope.launch {
            _lastSpeed.value = HistoryStore.get(app).all()
                .firstOrNull { it.kind == "speed" && it.downMbps != null }
        }
    }

    private val _latency = MutableStateFlow<LatencyUiState>(LatencyUiState.Idle)
    val latency: StateFlow<LatencyUiState> = _latency.asStateFlow()

    private var testJob: Job? = null

    fun measureLatency() {
        if (testJob?.isActive == true) return
        val start = network.value
        if (start == null || !start.connected) {
            _latency.value = LatencyUiState.Error("No internet, mate. Nothing to test.")
            return
        }

        testJob = viewModelScope.launch {
            _latency.value = LatencyUiState.Running
            var interrupted = false
            try {
                val result = coroutineScope {
                    val work = async { LatencyProbe().run() }
                    // If the network type changes mid-test, the numbers would mix
                    // two different connections, so the test is discarded.
                    val watcher = launch {
                        network.collect { now ->
                            if (now != null &&
                                (!now.connected || now.transport != start.transport)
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

                _latency.value = if (result.stats.received == 0) {
                    LatencyUiState.Error(
                        "Test server said nothing. Check your line and give it another go."
                    )
                } else {
                    LatencyUiState.Done(result)
                }
            } catch (e: CancellationException) {
                if (interrupted) {
                    _latency.value = LatencyUiState.Error(
                        "Network changed mid-test, so that result got binned."
                    )
                } else {
                    _latency.value = LatencyUiState.Idle
                    throw e
                }
            } catch (e: Exception) {
                _latency.value = LatencyUiState.Error(
                    "That check flopped. Give it another go."
                )
            }
        }
    }

    fun cancelMeasurement() {
        testJob?.cancel()
    }
}
