package com.speedplus.app.ui.speed

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedplus.app.data.HistoryRecorder
import com.speedplus.app.data.HistoryStore
import com.speedplus.app.core.network.NetworkMonitor
import com.speedplus.app.core.network.NetworkSnapshot
import com.speedplus.app.core.network.SpeedPreset
import com.speedplus.app.core.network.SpeedProgress
import com.speedplus.app.core.network.SpeedResult
import com.speedplus.app.core.network.SpeedStage
import com.speedplus.app.core.network.SpeedTestEngine
import com.speedplus.app.core.network.SpeedTestException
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

sealed interface SpeedUiState {
    data object Idle : SpeedUiState
    data class Running(val progress: SpeedProgress) : SpeedUiState
    data class Done(val result: SpeedResult) : SpeedUiState
    data class Error(val message: String) : SpeedUiState
}

class SpeedViewModel(app: Application) : AndroidViewModel(app) {

    /** null means the first reading has not arrived yet. */
    val network: StateFlow<NetworkSnapshot?> = NetworkMonitor(app).snapshots
        .stateIn<NetworkSnapshot?>(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            null
        )

    private val _state = MutableStateFlow<SpeedUiState>(SpeedUiState.Idle)
    val state: StateFlow<SpeedUiState> = _state.asStateFlow()

    private val _preset = MutableStateFlow(SpeedPreset.LIGHT)
    val preset: StateFlow<SpeedPreset> = _preset.asStateFlow()

    private var job: Job? = null

    fun selectPreset(p: SpeedPreset) {
        if (job?.isActive != true) _preset.value = p
    }

    fun start() {
        if (job?.isActive == true) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _state.value = SpeedUiState.Error("No internet connection to test.")
            return
        }
        val chosen = _preset.value

        job = viewModelScope.launch {
            var interrupted = false
            _state.value = SpeedUiState.Running(SpeedProgress(SpeedStage.LATENCY, null, 0L, null))
            try {
                val result = coroutineScope {
                    val work = async {
                        SpeedTestEngine(chosen).run { progress ->
                            _state.value = SpeedUiState.Running(progress)
                        }
                    }
                    // Numbers from two different networks must not be mixed.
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
                _state.value = SpeedUiState.Done(result)
                HistoryStore.get(getApplication<Application>())
                    .add(HistoryRecorder.speed(result, begin.transport))
            } catch (e: CancellationException) {
                if (interrupted) {
                    _state.value = SpeedUiState.Error(
                        "The network changed during the test, so the result was discarded."
                    )
                } else {
                    _state.value = SpeedUiState.Idle
                    throw e
                }
            } catch (e: SpeedTestException) {
                _state.value = SpeedUiState.Error(e.message ?: "The speed test failed.")
            } catch (e: Exception) {
                _state.value = SpeedUiState.Error(
                    "The speed test failed. Check your connection and try again."
                )
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }
}
