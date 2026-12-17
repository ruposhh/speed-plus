package com.speedplus.app.ui.modes

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.speedplus.app.ui.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.speedplus.app.core.modes.BondLeg
import com.speedplus.app.core.modes.BufferRisk
import com.speedplus.app.core.modes.JavResult
import com.speedplus.app.core.modes.GamingProfiles
import com.speedplus.app.core.modes.Readiness
import com.speedplus.app.core.modes.SmartVpn
import com.speedplus.app.core.modes.StableUi
import com.speedplus.app.core.modes.StreamMath
import com.speedplus.app.core.modes.StreamTarget
import com.speedplus.app.core.modes.StreamTargets
import com.speedplus.app.core.network.Transport
import com.speedplus.app.ui.theme.SpColors
import java.util.Locale
import kotlin.math.max

@Composable
fun ModesScreen(
    modifier: Modifier = Modifier,
    viewModel: ModesViewModel = viewModel()
) {
    val gaming = viewModel.gaming.collectAsStateWithLifecycle().value
    val stream = viewModel.stream.collectAsStateWithLifecycle().value
    val jav = viewModel.jav.collectAsStateWithLifecycle().value
    val stable = viewModel.stable.collectAsStateWithLifecycle().value
    val vpn = viewModel.vpn.collectAsStateWithLifecycle().value
    val bond = viewModel.bond.collectAsStateWithLifecycle().value
    val target = viewModel.target.collectAsStateWithLifecycle().value
    val snapshot = viewModel.network.collectAsStateWithLifecycle().value
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var bondConfirm by rememberSaveable { mutableStateOf(false) }
    var javConfirm by rememberSaveable { mutableStateOf(false) }

    // No test keeps running when the person leaves this tab or the app.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.stopAll() }
    DisposableEffect(Unit) { onDispose { viewModel.stopAll() } }

    val connected = snapshot?.connected == true
    val costly = snapshot != null &&
        (snapshot.metered || snapshot.transport == Transport.CELLULAR)
    val gamingRunning = gaming.running
    val streamRunning = stream is StreamUi.Running
    val javRunning = jav.running
    val anyRunning = gamingRunning || streamRunning || javRunning || vpn.running || bond.running

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = SpColors.Surface,
            title = { Text("Use mobile data?") },
            text = {
                Text(
                    "This test can use up to " +
                        "${ModesViewModel.STREAM_MAX_BYTES / 1_000_000L} MB of your data."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.startStream()
                }) { Text("Start test") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Cancel") }
            }
        )
    }

    if (javConfirm) {
        AlertDialog(
            onDismissRequest = { javConfirm = false },
            containerColor = SpColors.Surface,
            title = { Text("VPN is OFF — really knock?") },
            text = {
                Text(
                    "Without VPN your ISP can see every JAV hostname this " +
                        "knock touches. Turn 1.1.1.1 on first if you want to " +
                        "stay hidden. Knock anyway?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    javConfirm = false
                    viewModel.startJav()
                }) { Text("Knock anyway") }
            },
            dismissButton = {
                TextButton(onClick = { javConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (bondConfirm) {
        AlertDialog(
            onDismissRequest = { bondConfirm = false },
            containerColor = SpColors.Surface,
            title = { Text("SIM data will be used") },
            text = {
                Text(
                    "This wakes Wi-Fi and SIM together and downloads a small " +
                        "test file on each. The SIM side can eat up to about " +
                        "2 MB of your SIM data. Still go?"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    bondConfirm = false
                    viewModel.startBond()
                }) { Text("Go, eat it") }
            },
            dismissButton = {
                TextButton(onClick = { bondConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Gaming, Streaming, JAV, Stable, VPN, Bond",
                style = MaterialTheme.typography.headlineMedium,
                color = SpColors.TextPrimary
            )
            Text(
                text = "Real numbers on how steady your line is — games, video, and your JAV sites.",
                style = MaterialTheme.typography.bodyMedium,
                color = SpColors.TextSecondary
            )
        }

        // Six tabs in two rows of three: every label stays on one line,
        // nothing is squeezed or hidden behind a sideways scroll.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(
                    label = "Gaming",
                    selected = tab == 0,
                    enabled = !anyRunning,
                    onClick = { tab = 0 },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Choice(
                    label = "Streaming",
                    selected = tab == 1,
                    enabled = !anyRunning,
                    onClick = { tab = 1 },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Choice(
                    label = "JAV",
                    selected = tab == 2,
                    enabled = !anyRunning,
                    onClick = { tab = 2 },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(
                    label = "Stable",
                    selected = tab == 3,
                    enabled = !anyRunning,
                    onClick = { tab = 3 },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Choice(
                    label = "VPN",
                    selected = tab == 4,
                    enabled = !anyRunning,
                    onClick = { tab = 4 },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Choice(
                    label = "Bond",
                    selected = tab == 5,
                    enabled = !anyRunning,
                    onClick = { tab = 5 },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (tab == 0) {
            GamingSection(
                g = gaming,
                canStart = connected && !streamRunning && !javRunning,
                onProfile = viewModel::selectProfile,
                onStart = viewModel::startGaming,
                onStop = viewModel::stopGaming
            )
        } else if (tab == 1) {
            StreamingSection(
                state = stream,
                target = target,
                canStart = connected && !gamingRunning && !javRunning,
                onTarget = viewModel::selectTarget,
                onStart = { if (costly) confirm = true else viewModel.startStream() },
                onCancel = viewModel::cancelStream
            )
        } else if (tab == 2) {
            JavSection(
                state = jav,
                vpnActive = snapshot?.vpnActive == true,
                canStart = connected && !gamingRunning && !streamRunning,
                onStart = {
                    // Privacy rule: knocking with VPN off shows the ISP the
                    // JAV hostnames, so it needs an explicit yes first.
                    if (snapshot?.vpnActive == true) viewModel.startJav()
                    else javConfirm = true
                },
                onCancel = viewModel::cancelJav
            )
        } else if (tab == 3) {
            StableSection(
                state = stable,
                onStart = viewModel::startStable,
                onStop = viewModel::stopStable,
                onSimReady = viewModel::setSimReady
            )
        } else if (tab == 4) {
            VpnSection(
                state = vpn,
                vpnActive = snapshot?.vpnActive == true,
                canStart = connected && !gamingRunning && !streamRunning && !javRunning,
                onStart = viewModel::startVpnCheck,
                onCancel = viewModel::cancelVpn
            )
        } else {
            BondSection(
                state = bond,
                onStart = { bondConfirm = true },
                onCancel = viewModel::cancelBond
            )
        }
    }
}

// ------------------------------------------------------------------- bond

@Composable
private fun BondSection(
    state: BondUi,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    Text(
        text = "Wi-Fi plus SIM at the same time — can your phone even hold " +
            "both lines up together, and how fast is each one really? " +
            "This wakes both networks, knocks on each line, and downloads " +
            "a small test file on both at the same moment. The SIM side " +
            "eats up to about 2 MB of SIM data, so do not spam it on a " +
            "tiny pack.",
        style = MaterialTheme.typography.bodyMedium,
        color = SpColors.TextSecondary
    )

    val result = state.result
    if (state.running) {
        Panel {
            Text(
                text = state.phase ?: "Working on it...",
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            LinearProgressIndicator(
                color = SpColors.Accent,
                trackColor = SpColors.SurfaceHigh,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else if (result != null) {
        Panel {
            val combined = result.combinedMbps
            Text(
                text = if (combined != null) {
                    "Both lines together pulled " + fmt1(combined) +
                        " Mbps in that test"
                } else {
                    if (!result.wifi.up && !result.sim.up) {
                        "Neither line came up. No number to brag about."
                    } else {
                        "Only one line really pulled. No combined number to brag about."
                    }
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (combined != null) SpColors.Good else SpColors.Warn
            )
            BondLegLines(result.wifi)
            BondLegLines(result.sim)
            Line("SIM data eaten", fmtMb(result.sim.bytes))
        }
    }

    val msg = state.message
    if (msg != null) {
        Text(msg, style = MaterialTheme.typography.bodySmall, color = SpColors.Warn)
    }

    if (state.running) {
        OutlinedButton(
            onClick = onCancel,
            shape = CutCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Stop the dual check") }
    } else {
        Button(
            onClick = onStart,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text(if (result == null) "Wake Wi-Fi + SIM together" else "Run it again") }
    }

    Text(
        text = "Honest bit, no sugar: this measures both lines side by side, " +
            "it does not bond them. Android will not let one app merge " +
            "Wi-Fi and SIM for the whole phone — real bonding needs a " +
            "server at the other end stitching the two lines into one " +
            "stream, and that server does not exist yet. What you get " +
            "today: proof both lines can stay up together, each line's " +
            "real speed, and a SIM that is already warm if Wi-Fi dies. " +
            "The test touches only the speed-test server, never a JAV " +
            "site — JAV stays on the VPN, always, so your ISP cannot see which sites you touch.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}

@Composable
private fun BondLegLines(leg: BondLeg) {
    Line(
        leg.name,
        when {
            !leg.up -> "did not come up"
            leg.mbps != null -> fmt1(leg.mbps ?: 0.0) + " Mbps"
            else -> "up, but no clean speed"
        }
    )
    Line(
        leg.name + " knock",
        leg.latencyMs?.let { fmt0(it) + " ms" } ?: "no answer"
    )
    val err = leg.error
    if (err != null && leg.up) {
        Text(
            text = leg.name + ": " + err,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.Warn
        )
    }
}

// ------------------------------------------------------------------ gaming

@Composable
private fun GamingSection(
    g: GamingUi,
    canStart: Boolean,
    onProfile: (com.speedplus.app.core.modes.GamingProfile) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Game type", style = MaterialTheme.typography.labelLarge, color = SpColors.TextSecondary)
        for (p in GamingProfiles.all) {
            Choice(
                label = p.name,
                selected = g.profile.id == p.id,
                enabled = !g.running,
                onClick = { onProfile(p) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    Panel {
        val stats = g.stats
        Text(
            text = g.readiness.label,
            style = MaterialTheme.typography.titleLarge,
            color = readinessColor(g.readiness)
        )
        val last = g.samples.lastOrNull()
        Text(
            text = when {
                g.samples.isEmpty() && g.running -> "Measuring..."
                g.samples.isEmpty() -> "Not started"
                last == null -> "No answer"
                else -> fmt0(last) + " ms"
            },
            style = MaterialTheme.typography.headlineLarge,
            color = SpColors.TextPrimary
        )
        if (g.running && g.samples.size < com.speedplus.app.core.modes.GamingMath.MIN_SAMPLES) {
            Text(
                "Needs at least ${com.speedplus.app.core.modes.GamingMath.MIN_SAMPLES} readings " +
                    "(about 5 seconds) before it judges.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
        if (g.samples.isNotEmpty()) {
            Sparkline(
                samples = g.samples,
                lineColor = SpColors.Accent,
                failColor = SpColors.Bad,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
            )
        }
        if (stats != null && stats.sent > 0) {
            Line("Median", ms(stats.medianMs))
            Line("Slowest 5%", ms(stats.p95Ms))
            Line("Jitter", ms(stats.jitterMs))
            Line("Failed requests", fmt0(stats.failurePct) + "%")
            Line("Spikes (150 ms or more)", stats.spikes.toString())
            Line("Readings", "${stats.received} of ${stats.sent}")
            Line("Time", "${g.elapsedSec} s")
        }
        if (g.reasons.isNotEmpty() && g.readiness != Readiness.UNKNOWN) {
            Text(
                "What dragged it down",
                style = MaterialTheme.typography.labelLarge,
                color = SpColors.TextSecondary
            )
            for (r in g.reasons) {
                Text(
                    "- $r",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpColors.Warn
                )
            }
        }
        val msg = g.message
        if (msg != null) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = SpColors.Warn)
        }
    }

    if (g.running) {
        OutlinedButton(
            onClick = onStop,
            shape = CutCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Stop") }
    } else {
        Button(
            onClick = onStart,
            enabled = canStart,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text(if (g.samples.isEmpty()) "Start live check" else "Start again") }
    }

    Text(
        text = "Latency is measured to Cloudflare, not to a game server, and it is HTTP " +
            "time, not ICMP ping. The limits are this app's own defaults, not official game " +
            "requirements. This app cannot prioritise game traffic or lower your ping. " +
            "The check uses very little data and stops after 2 minutes.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}

// --------------------------------------------------------------- streaming

@Composable
private fun StreamingSection(
    state: StreamUi,
    target: StreamTarget,
    canStart: Boolean,
    onTarget: (StreamTarget) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Video quality", style = MaterialTheme.typography.labelLarge, color = SpColors.TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in StreamTargets.all) {
                Choice(
                    label = shortLabel(t),
                    selected = target.id == t.id,
                    enabled = true,
                    onClick = { onTarget(t) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Text(
            "Needs roughly ${fmt0(target.mbps)} Mbps, steadily.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }

    when (state) {
        is StreamUi.Idle -> Panel {
            Text(
                "Downloads real data for ${ModesViewModel.STREAM_SECONDS} seconds and watches " +
                    "how steady the speed is, second by second.",
                style = MaterialTheme.typography.bodyMedium,
                color = SpColors.TextSecondary
            )
        }

        is StreamUi.Running -> Panel {
            Text(
                text = state.liveMbps?.let { fmt1(it) + " Mbps" } ?: "Measuring...",
                style = MaterialTheme.typography.headlineLarge,
                color = SpColors.TextPrimary
            )
            LinearProgressIndicator(
                progress = {
                    (state.elapsedSec / ModesViewModel.STREAM_SECONDS).toFloat().coerceIn(0f, 1f)
                },
                color = SpColors.Accent,
                trackColor = SpColors.SurfaceHigh,
                modifier = Modifier.fillMaxWidth()
            )
            Line("Data used", fmtMb(state.usedBytes))
        }

        is StreamUi.Done -> {
            val stats = remember(state.slices, target) { StreamMath.stats(state.slices, target) }
            val risk = remember(stats, target) { StreamMath.risk(stats, target) }
            Panel {
                Text(
                    text = risk.label,
                    style = MaterialTheme.typography.titleLarge,
                    color = riskColor(risk)
                )
                if (stats == null) {
                    Text(
                        "Too few readings — the data cap or a network hiccup killed it early.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SpColors.TextSecondary
                    )
                } else {
                    Line("Average speed", fmt1(stats.avgMbps) + " Mbps")
                    Line("Lowest second", fmt1(stats.minMbps) + " Mbps")
                    Line("Slowest 10% of seconds", fmt1(stats.p10Mbps) + " Mbps")
                    Line(
                        "Speed variation",
                        stats.variationPct?.let { fmt0(it) + "%" } ?: "n/a"
                    )
                    Line(
                        "Seconds below ${fmt0(target.mbps)} Mbps",
                        "${stats.secondsBelowTarget} of ${stats.seconds}"
                    )
                    Line(
                        "Simulated pauses",
                        "${stats.sim.stalls} (${fmt0(stats.sim.stalledSeconds)} s waiting)"
                    )
                }
                Line("Data used", fmtMb(state.usedBytes))
                Line("Download server", state.server)
            }
        }

        is StreamUi.Error -> Panel {
            Text(state.message, style = MaterialTheme.typography.bodyMedium, color = SpColors.Warn)
        }
    }

    if (state is StreamUi.Running) {
        OutlinedButton(
            onClick = onCancel,
            shape = CutCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Cancel") }
    } else {
        Button(
            onClick = onStart,
            enabled = canStart,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text(if (state is StreamUi.Done) "Test again" else "Start streaming test") }
    }

    Text(
        text = "The pauses are a simulation of a video player fed by the speeds that were " +
            "measured. They are not a measurement of any streaming service. Real apps lower " +
            "the quality instead of pausing, and a slow video server cannot be fixed from " +
            "your phone. Bitrates are rough guides.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}


// -------------------------------------------------------------------- jav

@Composable
private fun JavSection(
    state: JavUi,
    vpnActive: Boolean,
    canStart: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    Text(
        text = "Which JAV site and video server is fastest right now? " +
            "This knocks on all 12 of your JAV sites plus the TV, FST, ST and VOE " +
            "servers and times the answer. No video gets downloaded, promise — " +
            "just a tiny knock on each door.",
        style = MaterialTheme.typography.bodyMedium,
        color = SpColors.TextSecondary
    )
    Text(
        text = if (vpnActive) {
            "VPN is ON right now — good, keep it that way for JAV. " +
                "Your ISP cannot see which sites you knock on or watch. " +
                "Yes, the VPN route is slower; that is the price of hiding, " +
                "and we make the tunnel itself faster instead of dropping it."
        } else {
            "VPN is OFF right now. Careful: even this little knock shows " +
                "your ISP which JAV sites you are touching, and watching " +
                "without VPN shows them everything. Turn 1.1.1.1 on first, " +
                "then knock. Direct is faster, but it is not private — " +
                "HTTPS and Private DNS do not hide the site name from your ISP."
        },
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.Warn
    )

    val run = state.run
    if (state.running) {
        Panel {
            Text(
                text = "Knocking... ${state.doneCount} of ${state.totalCount} answered",
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            LinearProgressIndicator(
                progress = {
                    if (state.totalCount == 0) 0f
                    else (state.doneCount.toFloat() / state.totalCount).coerceIn(0f, 1f)
                },
                color = SpColors.Accent,
                trackColor = SpColors.SurfaceHigh,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else if (run != null) {
        val fastest = run.fastest
        Panel {
            Text(
                text = if (fastest != null && fastest.blocked) {
                    "Everyone who answered wants a browser verify. " +
                        "No clean winner this run."
                } else if (fastest != null) {
                    "Fastest right now: " + fastest.target.name + " — first byte in " +
                        fmt0(fastest.ttfbMs ?: 0.0) + " ms"
                } else {
                    "Nobody answered. Line dead, or everything is blocked right now."
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (fastest != null && !fastest.blocked) SpColors.Good
                    else if (fastest != null) SpColors.Warn else SpColors.Bad
            )
            Text(
                text = if (run.vpnActive) {
                    "That run went through the VPN."
                } else {
                    "That run went direct, no VPN."
                },
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            val prev = state.previous
            if (prev != null) {
                Text(
                    text = "Small line under each name = last run (VPN " +
                        (if (prev.vpnActive) "on" else "off") + "), so you can compare.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpColors.TextSecondary
                )
            }
        }
        Panel {
            val prevByHost = state.previous?.results?.associateBy { it.target.host }
                ?: emptyMap()
            run.ranked.forEachIndexed { index, r ->
                JavRow(index + 1, r, prevByHost[r.target.host])
            }
        }
        Text(
            text = "First byte time is how fast the site starts answering, not video " +
                "speed. A fast knock usually means a smoother start, but a slow video " +
                "server can still buffer — nobody can promise zero buffering. " +
                "Blocked means the site wants a browser verify; this app will not " +
                "sneak past it.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }

    val msg = state.message
    if (msg != null) {
        Text(msg, style = MaterialTheme.typography.bodySmall, color = SpColors.Warn)
    }

    if (state.running) {
        OutlinedButton(
            onClick = onCancel,
            shape = CutCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Stop, enough knocking") }
    } else {
        Button(
            onClick = onStart,
            enabled = canStart,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text(if (run == null) "Knock on every JAV site" else "Knock again") }
    }
}

@Composable
private fun JavRow(rank: Int, r: JavResult, previous: JavResult?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = rank.toString() + ". " + r.target.name +
                    (if (r.target.server) " (video server)" else ""),
                style = MaterialTheme.typography.bodyLarge,
                color = SpColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = when {
                    r.code == null -> "no answer"
                    r.blocked -> "blocked/verify"
                    else -> fmt0(r.ttfbMs ?: 0.0) + " ms"
                },
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    r.code == null -> SpColors.Bad
                    r.blocked -> SpColors.Warn
                    else -> SpColors.Good
                }
            )
        }
        Text(
            text = r.target.host + " · " + javDetail(r),
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
        if (previous != null) {
            Text(
                text = "last run: " + when {
                    previous.code == null -> "no answer"
                    previous.blocked -> "blocked/verify"
                    else -> fmt0(previous.ttfbMs ?: 0.0) + " ms"
                },
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
    }
}

private fun javDetail(r: JavResult): String {
    if (r.code == null) return "did not answer" + (r.error?.let { " ($it)" } ?: "")
    val parts = ArrayList<String>()
    parts.add("HTTP " + r.code)
    r.dnsMs?.let { parts.add("dns " + fmt0(it) + " ms") }
    r.connectMs?.let { parts.add("connect " + fmt0(it) + " ms") }
    r.tlsMs?.let { parts.add("tls " + fmt0(it) + " ms") }
    r.ttfbMs?.let { parts.add("first byte " + fmt0(it) + " ms") }
    return parts.joinToString(" · ")
}

// ----------------------------------------------------------------- stable

@Composable
private fun StableSection(
    state: StableUi,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onSimReady: (Boolean) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val notifLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { /* Granted or not, Stable Mode still runs; only the banner hides. */ }

    Text(
        text = "Stable Mode keeps your Wi-Fi from dozing off mid-video. " +
            "Phones love to nap the Wi-Fi radio between bursts to save battery, " +
            "and that nap is a classic reason a video suddenly buffers. " +
            "This asks Android to hold Wi-Fi awake (it honours that best " +
            "while this app or its banner is up) and sends one tiny keeper knock every " +
            "25 seconds so the line and the VPN tunnel stay warm.",
        style = MaterialTheme.typography.bodyMedium,
        color = SpColors.TextSecondary
    )

    Panel {
        Text(
            text = if (state.on) "Stable Mode is ON" else "Stable Mode is off",
            style = MaterialTheme.typography.titleLarge,
            color = if (state.on) SpColors.Good else SpColors.TextSecondary
        )
        if (state.on) {
            Line("Route right now", state.route)
            Line(
                "Wi-Fi awake lock",
                if (state.wifiLockHeld) "held" else "not held"
            )
            Line(
                "SIM kept ready",
                when {
                    state.simReady -> "yes, SIM network is up"
                    state.simReadyWanted -> "asking Android..."
                    else -> "no"
                }
            )
            Line("Keeper knocks", state.pings.toString())
            Line("Keeper fails", state.fails.toString())
            Line(
                "Last keeper",
                state.lastMs?.let { it.toString() + " ms" } ?: "not yet"
            )
            if (state.fails > 0) {
                Text(
                    "Keeper fails mean the line itself dropped those moments. " +
                        "If fails keep climbing, the problem is the line or the " +
                        "VPN route, not the video site.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpColors.Warn
                )
            }
        }
        val msg = state.message
        if (msg != null) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = SpColors.Warn)
        }
    }

    if (state.on) {
        OutlinedButton(
            onClick = onStop,
            shape = CutCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Stop Stable Mode") }
    } else {
        Button(
            onClick = {
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        context, android.Manifest.permission.POST_NOTIFICATIONS
                    ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                }
                onStart()
            },
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Turn on Stable Mode") }
    }

    Choice(
        label = if (state.simReadyWanted) {
            "SIM ready: ON (tap to turn off)"
        } else {
            "SIM ready: OFF (tap to turn on)"
        },
        selected = state.simReadyWanted,
        enabled = true,
        onClick = { onSimReady(!state.simReadyWanted) },
        modifier = Modifier.fillMaxWidth()
    )
    Text(
        text = "SIM ready keeps the mobile network warmed up so if Wi-Fi dies, " +
            "Android can land on SIM faster. Honest bits: Android still decides " +
            "when to switch — this app cannot force it. Keeping SIM up sips " +
            "battery and can use a little SIM data, so turn it on only while " +
            "watching. Stable Mode also uses some battery by keeping Wi-Fi " +
            "awake; that is the trade. It cannot make a slow JAV server fast " +
            "and it does not touch the 1.1.1.1 app's route.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}

// -------------------------------------------------------------------- vpn

@Composable
private fun VpnSection(
    state: VpnUi,
    vpnActive: Boolean,
    canStart: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    Text(
        text = "Smart VPN plan: only your JAV sites and video servers go " +
            "through the tunnel, so your ISP cannot see them. Everything " +
            "else on the phone goes direct and stays fast. That is the whole " +
            "trick — hide the dirty stuff, do not slow down the clean stuff.",
        style = MaterialTheme.typography.bodyMedium,
        color = SpColors.TextSecondary
    )
    Text(
        text = if (vpnActive) {
            "A VPN is ON right now. Good for JAV. The edge knock below " +
                "will travel through that VPN, so it measures the tunnel route."
        } else {
            "No VPN is ON right now. Do not watch JAV like this — your ISP " +
                "sees every site name. Turn 1.1.1.1 on for watching. The edge " +
                "knock below is safe either way; it touches no JAV site."
        },
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.Warn
    )

    Panel {
        Text(
            text = "Would go through the tunnel (" + SmartVpn.tunnelHosts.size + ")",
            style = MaterialTheme.typography.titleMedium,
            color = SpColors.TextPrimary
        )
        for (host in SmartVpn.tunnelHosts) {
            Text(
                text = host,
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
        Text(
            text = "Everything else: direct, full speed.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.Good
        )
    }

    if (state.running) {
        Panel {
            Text(
                text = "Knocking on edges... " + state.doneCount +
                    " of " + state.totalCount + " answered",
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            LinearProgressIndicator(
                progress = {
                    if (state.totalCount == 0) 0f
                    else (state.doneCount.toFloat() / state.totalCount).coerceIn(0f, 1f)
                },
                color = SpColors.Accent,
                trackColor = SpColors.SurfaceHigh,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else if (state.results.isNotEmpty()) {
        Panel {
            val best = state.results.firstOrNull { it.medianMs != null }
            Text(
                text = if (best != null) {
                    "Fastest edge right now: " + best.endpoint.name + " — " +
                        fmt0(best.medianMs ?: 0.0) + " ms"
                } else {
                    "No edge answered. Line dead, or everything is blocked right now."
                },
                style = MaterialTheme.typography.titleLarge,
                color = if (best != null) SpColors.Good else SpColors.Bad
            )
            Text(
                text = if (state.vpnActive) {
                    "That knock went through the VPN."
                } else {
                    "That knock went direct, no VPN."
                },
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            for (r in state.results) {
                Line(
                    r.endpoint.name + " (" + r.endpoint.address + ")",
                    if (r.medianMs == null) "no answer"
                    else fmt0(r.medianMs ?: 0.0) + " ms"
                )
            }
        }
    }

    val msg = state.message
    if (msg != null) {
        Text(msg, style = MaterialTheme.typography.bodySmall, color = SpColors.Warn)
    }

    if (state.running) {
        OutlinedButton(
            onClick = onCancel,
            shape = CutCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Stop knocking") }
    } else {
        Button(
            onClick = onStart,
            enabled = canStart,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text(if (state.results.isEmpty()) "Knock on tunnel edges" else "Knock edges again") }
    }

    Text(
        text = "Honest bit: this app has no tunnel server yet, so Smart VPN " +
            "cannot switch on today — anyone who tells you otherwise is lying. " +
            "A real tunnel needs a server at the other end. Until that exists, " +
            "keep 1.1.1.1 on for JAV, and use this knock to see which " +
            "provider edge answers fastest from your line. Edge time is route " +
            "quality, not a promise of VPN speed, and nobody can promise " +
            "zero buffering.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}

// ----------------------------------------------------------------- pieces

@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false
) {
    if (selected) {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = modifier
        ) { Text(label, maxLines = if (singleLine) 1 else Int.MAX_VALUE) }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = CutCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = modifier
        ) { Text(label, maxLines = if (singleLine) 1 else Int.MAX_VALUE) }
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        content()
    }
}

@Composable
private fun Line(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = SpColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = SpColors.TextPrimary
        )
    }
}

/** The last readings as a line. A red bar marks a failed request. */
@Composable
private fun Sparkline(
    samples: List<Double?>,
    lineColor: Color,
    failColor: Color,
    modifier: Modifier = Modifier
) {
    val shown = samples.takeLast(60)
    Box(modifier = modifier) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (shown.isEmpty()) return@Canvas
            val top = max(shown.filterNotNull().maxOrNull() ?: 50.0, 50.0)
            val stepX = if (shown.size > 1) size.width / (shown.size - 1) else size.width
            var prev: Offset? = null
            shown.forEachIndexed { i, v ->
                val x = i * stepX
                if (v == null) {
                    drawLine(failColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f)
                    prev = null
                } else {
                    val y = size.height - (v / top).toFloat() * size.height
                    val point = Offset(x, y)
                    val before = prev
                    if (before != null) {
                        drawLine(lineColor, before, point, strokeWidth = 4f)
                    }
                    prev = point
                }
            }
        }
    }
}

@Composable
private fun accentButton() = ButtonDefaults.buttonColors(
    containerColor = SpColors.Accent,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor = SpColors.SurfaceHigh,
    disabledContentColor = SpColors.TextSecondary
)

private fun readinessColor(r: Readiness): Color = when (r) {
    Readiness.GOOD -> SpColors.Good
    Readiness.PLAYABLE -> SpColors.Warn
    Readiness.RISKY -> SpColors.Bad
    Readiness.UNKNOWN -> SpColors.TextSecondary
}

private fun riskColor(r: BufferRisk): Color = when (r) {
    BufferRisk.LOW -> SpColors.Good
    BufferRisk.MEDIUM -> SpColors.Warn
    BufferRisk.HIGH -> SpColors.Bad
    BufferRisk.UNKNOWN -> SpColors.TextSecondary
}

private fun shortLabel(t: StreamTarget): String = when (t.id) {
    "hd" -> "HD"
    "fhd" -> "Full HD"
    else -> "4K"
}

private fun ms(v: Double?): String = if (v == null) "n/a" else fmt0(v) + " ms"

private fun fmtMb(bytes: Long): String = fmt1(bytes / 1_000_000.0) + " MB"

private fun fmt0(v: Double): String = String.format(Locale.US, "%.0f", v)

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
