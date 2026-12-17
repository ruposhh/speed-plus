package com.speedplus.app.ui.modes

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.speedplus.app.data.HistoryRecorder
import com.speedplus.app.data.HistoryStore
import com.speedplus.app.core.modes.GamingMath
import com.speedplus.app.core.modes.GamingProfile
import com.speedplus.app.core.modes.GamingProfiles
import com.speedplus.app.core.modes.GamingStats
import com.speedplus.app.core.modes.JavCheck
import com.speedplus.app.core.modes.JavResult
import com.speedplus.app.core.modes.JavRun
import com.speedplus.app.core.modes.BondResult
import com.speedplus.app.core.modes.Bonding
import com.speedplus.app.core.modes.LivePinger
import com.speedplus.app.core.modes.Readiness
import com.speedplus.app.core.modes.SmartVpn
import com.speedplus.app.core.modes.VpnEndpointResult
import com.speedplus.app.core.modes.StableService
import com.speedplus.app.core.modes.StableUi
import com.speedplus.app.core.modes.StreamMath
import com.speedplus.app.core.modes.StreamTarget
import com.speedplus.app.core.modes.StreamTargets
import com.speedplus.app.core.modes.StreamTestException
import com.speedplus.app.core.modes.StreamTester
import com.speedplus.app.core.network.NetworkMonitor
import com.speedplus.app.core.network.NetworkSnapshot
import com.speedplus.app.core.network.Transport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** State of the live gaming check. [samples] holds null for a failed request. */
data class GamingUi(
    val running: Boolean = false,
    val profile: GamingProfile = GamingProfiles.FAST_SHOOTER,
    val samples: List<Double?> = emptyList(),
    val stats: GamingStats? = null,
    val readiness: Readiness = Readiness.UNKNOWN,
    val reasons: List<String> = emptyList(),
    val elapsedSec: Int = 0,
    val message: String? = null
)

sealed interface StreamUi {
    data object Idle : StreamUi

    data class Running(
        val liveMbps: Double?,
        val usedBytes: Long,
        val elapsedSec: Double
    ) : StreamUi

    /** [slices] are the one-second speeds in Mbps after the warm-up. */
    data class Done(
        val slices: List<Double>,
        val usedBytes: Long,
        /** Which download server really sent the data. */
        val server: String = "Cloudflare"
    ) : StreamUi

    data class Error(val message: String) : StreamUi
}

/** State of the JAV site/server knock check. */
data class JavUi(
    val running: Boolean = false,
    val doneCount: Int = 0,
    val totalCount: Int = JavCheck.targets.size,
    val run: JavRun? = null,
    /** The run before this one, kept so VPN on/off runs can be compared. */
    val previous: JavRun? = null,
    val message: String? = null
)

/** State of the Smart VPN edge knock. */
data class VpnUi(
    val running: Boolean = false,
    val doneCount: Int = 0,
    val totalCount: Int = SmartVpn.candidates.size,
    val results: List<VpnEndpointResult> = emptyList(),
    val vpnActive: Boolean = false,
    val message: String? = null
)

/** State of the Wi-Fi + SIM dual check. */
data class BondUi(
    val running: Boolean = false,
    val phase: String? = null,
    val result: BondResult? = null,
    val message: String? = null
)

class ModesViewModel(app: Application) : AndroidViewModel(app) {

    /** null means the first reading has not arrived yet. */
    val network: StateFlow<NetworkSnapshot?> = NetworkMonitor(app).snapshots
        .stateIn<NetworkSnapshot?>(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            null
        )

    private val store = HistoryStore.get(app)

    private val _gaming = MutableStateFlow(GamingUi())
    val gaming: StateFlow<GamingUi> = _gaming.asStateFlow()

    private val _stream = MutableStateFlow<StreamUi>(StreamUi.Idle)
    val stream: StateFlow<StreamUi> = _stream.asStateFlow()

    private val _jav = MutableStateFlow(JavUi(previous = loadPreviousJav(app)))
    val jav: StateFlow<JavUi> = _jav.asStateFlow()

    /** Stable Mode runs in its own foreground service, so leaving this
     *  screen (or the app) does not kill it; only its Stop button does. */
    val stable: StateFlow<StableUi> = StableService.state

    private val _vpn = MutableStateFlow(VpnUi())
    val vpn: StateFlow<VpnUi> = _vpn.asStateFlow()

    private val _bond = MutableStateFlow(BondUi())
    val bond: StateFlow<BondUi> = _bond.asStateFlow()

    private val _target = MutableStateFlow(StreamTargets.UHD)
    val target: StateFlow<StreamTarget> = _target.asStateFlow()

    private var gamingJob: Job? = null
    private var streamJob: Job? = null
    private var javJob: Job? = null
    private var vpnJob: Job? = null
    private var bondJob: Job? = null

    fun isGamingRunning(): Boolean = gamingJob?.isActive == true
    fun isStreamRunning(): Boolean = streamJob?.isActive == true
    fun isJavRunning(): Boolean = javJob?.isActive == true
    fun isVpnRunning(): Boolean = vpnJob?.isActive == true
    fun isBondRunning(): Boolean = bondJob?.isActive == true

    /** Stops every running test. Called when the person leaves the screen or the app. */
    fun stopAll() {
        gamingJob?.cancel()
        streamJob?.cancel()
        javJob?.cancel()
        vpnJob?.cancel()
        bondJob?.cancel()
    }

    fun stopGaming() {
        gamingJob?.cancel()
    }

    fun cancelStream() {
        streamJob?.cancel()
    }

    fun cancelJav() {
        // Probes are bounded by a 9 s call timeout; the UI flips off when they die,
        // so a fresh run can never overlap a dying one.
        _jav.update { it.copy(message = "Stopping the knocking...") }
        javJob?.cancel()
    }

    fun cancelVpn() {
        // Socket connects are bounded by a 2.5 s timeout; the UI flips off
        // when they die, so a fresh run can never overlap a dying one.
        _vpn.update { it.copy(message = "Stopping the knocking...") }
        vpnJob?.cancel()
    }

    fun startVpnCheck() {
        if (isVpnRunning() || isGamingRunning() || isStreamRunning() || isJavRunning() || isBondRunning()) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _vpn.update { it.copy(message = "No internet, mate. Connect first, then knock.") }
            return
        }
        _vpn.value = VpnUi(running = true, vpnActive = begin.vpnActive)
        vpnJob = viewModelScope.launch {
            try {
                val results = SmartVpn.checkEdges { done, total ->
                    _vpn.update { it.copy(doneCount = done, totalCount = total) }
                }
                val now = network.value
                if (now == null || !now.connected ||
                    now.transport != begin.transport || now.vpnActive != begin.vpnActive
                ) {
                    _vpn.value = VpnUi(
                        running = false,
                        message = "Network or VPN changed mid-check, so that run " +
                            "was binned. Run it again clean."
                    )
                    return@launch
                }
                _vpn.value = VpnUi(
                    running = false,
                    doneCount = results.size,
                    totalCount = results.size,
                    results = results,
                    vpnActive = begin.vpnActive
                )
            } catch (e: CancellationException) {
                _vpn.update { it.copy(running = false) }
                throw e
            } catch (e: Exception) {
                _vpn.update {
                    it.copy(running = false,
                        message = "The edge knock flopped. Give it another go.")
                }
            }
        }
    }

    fun cancelBond() {
        // Legs are bounded (request 10 s, download 9 s); the UI flips off
        // when they die, so a fresh run can never overlap a dying one.
        _bond.update { it.copy(message = "Stopping the dual check...") }
        bondJob?.cancel()
    }

    fun startBond() {
        if (isBondRunning() || isGamingRunning() || isStreamRunning() ||
            isJavRunning() || isVpnRunning()
        ) return
        _bond.value = BondUi(running = true)
        bondJob = viewModelScope.launch {
            try {
                val result = Bonding.run(getApplication()) { phase ->
                    _bond.update { it.copy(phase = phase) }
                }
                _bond.value = BondUi(running = false, result = result)
            } catch (e: CancellationException) {
                _bond.update { it.copy(running = false, phase = null) }
                throw e
            } catch (e: Exception) {
                _bond.update {
                    it.copy(running = false, phase = null,
                        message = "The dual check flopped. Give it another go.")
                }
            }
        }
    }

    fun startStable() = StableService.start(getApplication())

    fun stopStable() = StableService.stop(getApplication())

    fun setSimReady(want: Boolean) = StableService.setSimReady(getApplication(), want)

    fun selectTarget(t: StreamTarget) {
        _target.value = t
    }

    fun selectProfile(p: GamingProfile) {
        if (isGamingRunning()) return
        _gaming.update { old ->
            val s = old.stats
            old.copy(
                profile = p,
                readiness = if (s == null) Readiness.UNKNOWN else GamingMath.readiness(s, p),
                reasons = if (s == null) emptyList() else GamingMath.reasons(s, p)
            )
        }
    }

    // ----------------------------------------------------------------- gaming

    fun startGaming() {
        if (isGamingRunning() || isStreamRunning() || isJavRunning() || isVpnRunning() || isBondRunning()) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _gaming.update { it.copy(message = "No internet, mate. Nothing to test.") }
            return
        }
        val profile = _gaming.value.profile
        _gaming.value = GamingUi(running = true, profile = profile)

        gamingJob = viewModelScope.launch {
            val pinger = LivePinger()
            val samples = ArrayList<Double?>()
            var interrupted = false
            try {
                coroutineScope {
                    val work = async { pingLoop(pinger, samples, profile) }
                    // Numbers from two different networks must not be mixed.
                    val watcher = launch {
                        network.collect { now ->
                            if (now != null &&
                                (!now.connected || now.transport != begin.transport ||
                                    now.vpnActive != begin.vpnActive)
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
                _gaming.update {
                    it.copy(
                        running = false,
                        message = "The check stopped by itself after $GAME_MAX_SECONDS seconds."
                    )
                }
            } catch (e: CancellationException) {
                if (interrupted) {
                    _gaming.value = GamingUi(
                        running = false,
                        profile = profile,
                        message = "Network changed mid-check, so I binned it. Run it clean."
                    )
                } else {
                    _gaming.update { it.copy(running = false) }
                    throw e
                }
            } catch (e: Exception) {
                _gaming.update {
                    it.copy(running = false, message = "That check flopped. Give it another go.")
                }
            } finally {
                pinger.close()
                saveGaming(profile, begin.transport)
            }
        }
    }

    /** Saves a finished gaming check. A new coroutine is used because this one may be cancelled. */
    private fun saveGaming(profile: GamingProfile, transport: Transport) {
        val g = _gaming.value
        val s = g.stats ?: return
        if (s.sent < GamingMath.MIN_SAMPLES) return
        viewModelScope.launch {
            store.add(HistoryRecorder.gaming(s, profile, g.readiness, transport))
        }
    }

    private suspend fun pingLoop(
        pinger: LivePinger,
        samples: ArrayList<Double?>,
        profile: GamingProfile
    ) {
        val startNs = System.nanoTime()
        // The first request, and the first one after a failure, may have to open a
        // new connection, so it is not counted as a latency sample.
        var needWarmUp = true
        while (true) {
            val elapsed = (System.nanoTime() - startNs) / 1_000_000_000L
            if (elapsed >= GAME_MAX_SECONDS) break
            val ms = pinger.ping()
            if (needWarmUp) {
                needWarmUp = ms == null
            } else {
                samples.add(ms)
                if (ms == null) needWarmUp = true
                val copy = samples.toList()
                val stats = GamingMath.stats(copy)
                _gaming.update {
                    it.copy(
                        samples = copy,
                        stats = stats,
                        readiness = GamingMath.readiness(stats, profile),
                        reasons = GamingMath.reasons(stats, profile),
                        elapsedSec = elapsed.toInt()
                    )
                }
            }
            delay(GAME_GAP_MS)
        }
    }

    // -------------------------------------------------------------- streaming

    fun startStream() {
        if (isStreamRunning() || isGamingRunning() || isJavRunning() || isVpnRunning() || isBondRunning()) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _stream.value = StreamUi.Error("No internet, mate. Nothing to test.")
            return
        }

        streamJob = viewModelScope.launch {
            var interrupted = false
            _stream.value = StreamUi.Running(null, 0L, 0.0)
            try {
                val run = coroutineScope {
                    val work = async {
                        StreamTester(STREAM_SECONDS, STREAM_MAX_BYTES).run { live, used, sec ->
                            _stream.value = StreamUi.Running(live, used, sec)
                        }
                    }
                    val watcher = launch {
                        network.collect { now ->
                            if (now != null &&
                                (!now.connected || now.transport != begin.transport ||
                                    now.vpnActive != begin.vpnActive)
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
                val slices = StreamMath.slices(run.samples)
                _stream.value = StreamUi.Done(slices, run.usedBytes, run.server)
                val chosen = _target.value
                val st = StreamMath.stats(slices, chosen)
                if (st != null) {
                    store.add(
                        HistoryRecorder.stream(
                            st, chosen, StreamMath.risk(st, chosen), run.usedBytes, begin.transport
                        )
                    )
                }
            } catch (e: CancellationException) {
                if (interrupted) {
                    _stream.value = StreamUi.Error(
                        "Network changed mid-test, so that result got binned."
                    )
                } else {
                    _stream.value = StreamUi.Idle
                    throw e
                }
            } catch (e: StreamTestException) {
                _stream.value = StreamUi.Error(e.message ?: "The test failed.")
            } catch (e: Exception) {
                _stream.value = StreamUi.Error(
                    "That test flopped. Check your line and give it another go."
                )
            }
        }
    }

    // -------------------------------------------------------------------- jav

    fun startJav() {
        if (isJavRunning() || isGamingRunning() || isStreamRunning() || isVpnRunning() || isBondRunning()) return
        val begin = network.value
        if (begin == null || !begin.connected) {
            _jav.update { it.copy(message = "No internet, mate. Connect first, then knock.") }
            return
        }
        val previous = _jav.value.run ?: _jav.value.previous
        _jav.value = JavUi(running = true, previous = previous)
        javJob = viewModelScope.launch {
            try {
                val run = JavCheck.run(begin.vpnActive) { done, total, _ ->
                    _jav.update { it.copy(doneCount = done, totalCount = total) }
                }
                val now = network.value
                if (now == null || !now.connected ||
                    now.transport != begin.transport || now.vpnActive != begin.vpnActive
                ) {
                    // VPN/network flipped mid-run: the numbers are a mix, bin them.
                    _jav.value = JavUi(running = false, previous = previous,
                        message = "Network or VPN changed mid-check, so that run " +
                            "was binned. Run it again clean.")
                    return@launch
                }
                _jav.value = JavUi(running = false, doneCount = run.results.size,
                    totalCount = run.results.size, run = run, previous = previous)
                savePreviousJav(run)
                store.add(HistoryRecorder.jav(run, begin.transport))
            } catch (e: CancellationException) {
                _jav.update { it.copy(running = false) }
                throw e
            } catch (e: Exception) {
                _jav.update {
                    it.copy(running = false,
                        message = "The JAV check flopped. Give it another go.")
                }
            }
        }
    }

    /** Keeps the last JAV run on the phone so the next run can compare against it. */
    private fun savePreviousJav(run: JavRun) {
        val app = getApplication<Application>()
        val body = run.results.joinToString(";") { r ->
            r.target.host + "=" + (r.code?.toString() ?: "-") + "," +
                (r.ttfbMs?.toString() ?: "-")
        }
        app.getSharedPreferences(JAV_PREFS, android.content.Context.MODE_PRIVATE)
            .edit()
            .putBoolean("vpn", run.vpnActive)
            .putLong("time", run.timeMs)
            .putString("rows", body)
            .apply()
    }

    companion object {
        private const val JAV_PREFS = "speedplus_jav_last"
        const val GAME_MAX_SECONDS = 120L
        private const val GAME_GAP_MS = 500L
        const val STREAM_SECONDS = 12
        const val STREAM_MAX_BYTES = 80_000_000L
    }
}

/** Reads back the last saved JAV run, or null if there is none / it is unreadable. */
private fun loadPreviousJav(app: Application): JavRun? {
    return try {
        val prefs = app.getSharedPreferences("speedplus_jav_last", android.content.Context.MODE_PRIVATE)
        val rows = prefs.getString("rows", null) ?: return null
        val byHost = JavCheck.targets.associateBy { it.host }
        val results = rows.split(";").mapNotNull { row ->
            val host = row.substringBefore("=", "")
            val target = byHost[host] ?: return@mapNotNull null
            val rest = row.substringAfter("=", "")
            val code = rest.substringBefore(",", "-").toIntOrNull()
            val ttfb = rest.substringAfter(",", "-").toDoubleOrNull()
            JavResult(target, code, null, null, null, ttfb, 0L, null)
        }
        if (results.isEmpty()) null
        else JavRun(results, prefs.getBoolean("vpn", false), prefs.getLong("time", 0L))
    } catch (e: Exception) {
        null
    }
}
