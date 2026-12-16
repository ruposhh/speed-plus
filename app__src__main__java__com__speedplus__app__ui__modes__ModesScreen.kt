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
import com.speedplus.app.core.modes.BufferRisk
import com.speedplus.app.core.modes.GamingProfiles
import com.speedplus.app.core.modes.Readiness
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
    val target = viewModel.target.collectAsStateWithLifecycle().value
    val snapshot = viewModel.network.collectAsStateWithLifecycle().value
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var confirm by rememberSaveable { mutableStateOf(false) }

    // No test keeps running when the person leaves this tab or the app.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.stopAll() }
    DisposableEffect(Unit) { onDispose { viewModel.stopAll() } }

    val connected = snapshot?.connected == true
    val costly = snapshot != null &&
        (snapshot.metered || snapshot.transport == Transport.CELLULAR)
    val gamingRunning = gaming.running
    val streamRunning = stream is StreamUi.Running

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

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Gaming and Streaming",
                style = MaterialTheme.typography.headlineMedium,
                color = SpColors.TextPrimary
            )
            Text(
                text = "Real measurements of how steady your line is for games and for video.",
                style = MaterialTheme.typography.bodyMedium,
                color = SpColors.TextSecondary
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(
                label = "Gaming",
                selected = tab == 0,
                enabled = !gamingRunning && !streamRunning,
                onClick = { tab = 0 },
                modifier = Modifier.weight(1f)
            )
            Choice(
                label = "Streaming",
                selected = tab == 1,
                enabled = !gamingRunning && !streamRunning,
                onClick = { tab = 1 },
                modifier = Modifier.weight(1f)
            )
        }

        if (tab == 0) {
            GamingSection(
                g = gaming,
                canStart = connected && !streamRunning,
                onProfile = viewModel::selectProfile,
                onStart = viewModel::startGaming,
                onStop = viewModel::stopGaming
            )
        } else {
            StreamingSection(
                state = stream,
                target = target,
                canStart = connected && !gamingRunning,
                onTarget = viewModel::selectTarget,
                onStart = { if (costly) confirm = true else viewModel.startStream() },
                onCancel = viewModel::cancelStream
            )
        }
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
                "What held it back",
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
                        "Too few readings. The data limit or a network problem ended the test early.",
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

// ----------------------------------------------------------------- pieces

@Composable
private fun Choice(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selected) {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = modifier
        ) { Text(label) }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            shape = CutCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
            modifier = modifier
        ) { Text(label) }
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
