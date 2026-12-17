package com.speedplus.app.ui.speed

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.speedplus.app.ui.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.speedplus.app.core.network.Bufferbloat
import com.speedplus.app.core.network.LatencyStats
import com.speedplus.app.core.network.SpeedPreset
import com.speedplus.app.core.network.SpeedProgress
import com.speedplus.app.core.network.SpeedResult
import com.speedplus.app.core.network.SpeedStage
import com.speedplus.app.core.network.SpeedWindow
import com.speedplus.app.core.network.Transport
import com.speedplus.app.ui.theme.SpColors
import java.util.Locale

@Composable
fun SpeedScreen(
    modifier: Modifier = Modifier,
    viewModel: SpeedViewModel = viewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    // Leaving the tab stops the test, so two tabs never saturate
    // the same line and corrupt each other's numbers.
    DisposableEffect(Unit) { onDispose { viewModel.cancel() } }
    val snapshot = viewModel.network.collectAsStateWithLifecycle().value
    val preset = viewModel.preset.collectAsStateWithLifecycle().value
    var confirm by rememberSaveable { mutableStateOf(false) }

    val running = state is SpeedUiState.Running
    val costly = snapshot != null &&
        (snapshot.metered || snapshot.transport == Transport.CELLULAR)

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = SpColors.Surface,
            title = { Text("Use mobile data?") },
            text = {
                Text(
                    "This test can use up to ${preset.maxMb} MB of your data. " +
                        "Choose Light to use less."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.start()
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
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Column {
            Text(
                text = "Speed Lab",
                style = MaterialTheme.typography.headlineMedium,
                color = SpColors.TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when (state) {
                    is SpeedUiState.Idle ->
                        "Measures real download and upload speed, and how steady your line stays under load."
                    is SpeedUiState.Running -> stageText(state.progress.stage)
                    is SpeedUiState.Done -> "Test complete."
                    is SpeedUiState.Error -> state.message
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state is SpeedUiState.Error) SpColors.Warn else SpColors.TextSecondary
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeedPreset.values().forEach { p ->
                    val selected = p == preset
                    OutlinedButton(
                        onClick = { viewModel.selectPreset(p) },
                        enabled = !running,
                        shape = CutCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (selected) SpColors.SurfaceHigh else Color.Transparent,
                            contentColor = if (selected) SpColors.Accent else SpColors.TextSecondary
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(p.label)
                    }
                }
            }
            Text(
                text = "Uses up to ${preset.maxMb} MB. Takes about " +
                    "${preset.downloadSeconds + preset.uploadSeconds + 6} seconds.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }

        when (state) {
            is SpeedUiState.Running -> LivePanel(state.progress, preset)
            is SpeedUiState.Done -> ResultPanel(state.result)
            else -> Unit
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (running) {
                OutlinedButton(
                    onClick = viewModel::cancel,
                    shape = CutCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Text("Cancel test")
                }
            } else {
                Button(
                    onClick = {
                        if (costly) confirm = true else viewModel.start()
                    },
                    enabled = snapshot?.connected == true,
                    shape = CutCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SpColors.Accent,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = SpColors.SurfaceHigh,
                        disabledContentColor = SpColors.TextSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Text(
                        text = if (state is SpeedUiState.Done) "Test again" else "Start test",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = (if (state is SpeedUiState.Done) {
                    "Download tested against " + state.result.downloadServer +
                        " using several connections at once. "
                } else {
                    "Tested against Cloudflare's servers using several connections at once. " +
                        "If Cloudflare sends no data on this network, a fallback server is used. "
                }) +
                    "A real app or video server can be slower or faster, and results change " +
                    "from run to run, so test a few times.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun stageText(stage: SpeedStage): String = when (stage) {
    SpeedStage.LATENCY -> "Checking latency on a quiet line..."
    SpeedStage.DOWNLOAD -> "Testing download..."
    SpeedStage.UPLOAD -> "Testing upload..."
}

@Composable
private fun LivePanel(progress: SpeedProgress, preset: SpeedPreset) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = when (progress.stage) {
                SpeedStage.LATENCY -> "LATENCY"
                SpeedStage.DOWNLOAD -> "DOWNLOAD"
                SpeedStage.UPLOAD -> "UPLOAD"
            },
            style = MaterialTheme.typography.labelSmall,
            color = SpColors.TextSecondary
        )
        Text(
            text = progress.liveMbps?.let { fmt1(it) + " Mbps" } ?: "...",
            style = MaterialTheme.typography.headlineLarge,
            color = SpColors.TextPrimary
        )
        if (progress.downloadMbps != null && progress.stage == SpeedStage.UPLOAD) {
            DetailLine("Download result", fmt1(progress.downloadMbps) + " Mbps")
        }
        DetailLine(
            "Data used so far",
            fmt1(progress.usedBytes / 1_000_000.0) + " MB of " + preset.maxMb + " MB"
        )
    }
}

@Composable
private fun ResultPanel(r: SpeedResult) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SpeedBlock("DOWNLOAD", r.download)
        SpeedBlock("UPLOAD", r.upload)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "LATENCY (HTTP round trip, not ICMP ping)",
                style = MaterialTheme.typography.labelSmall,
                color = SpColors.TextSecondary
            )
            DetailLine("Idle", latencyText(r.idle))
            DetailLine("During download", latencyText(r.downloadLoaded))
            DetailLine("During upload", latencyText(r.uploadLoaded))
            BloatLine(r)
        }

        Text(
            text = "Data used: " + fmt1(r.usedBytes / 1_000_000.0) + " MB of " +
                r.preset.maxMb + " MB limit.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }
}

@Composable
private fun SpeedBlock(title: String, w: SpeedWindow?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = SpColors.TextSecondary
        )
        if (w == null) {
            Text(
                text = "Not measured",
                style = MaterialTheme.typography.titleLarge,
                color = SpColors.Warn
            )
            Text(
                text = "The data limit or the server stopped the test before a steady " +
                    "reading was possible. Try a bigger preset.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        } else {
            Text(
                text = fmt1(w.mbps) + " Mbps",
                style = MaterialTheme.typography.headlineLarge,
                color = SpColors.TextPrimary
            )
            Text(
                text = "Mostly between " + fmt0(w.lowMbps) + " and " + fmt0(w.highMbps) +
                    " Mbps" +
                    (w.variationPct?.let { " (moved about " + fmt0(it) + "%)" } ?: "") +
                    ". Steady part: " + fmt1(w.seconds) + " s.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
    }
}

@Composable
private fun BloatLine(r: SpeedResult) {
    val grade = r.bloat
    val ms = r.bloatMs
    if (grade == null || ms == null) {
        Text(
            text = "Could not measure latency under load well enough to judge bufferbloat, sorry.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
        return
    }
    val colour = when (grade) {
        Bufferbloat.LOW -> SpColors.Good
        Bufferbloat.MODERATE -> SpColors.Warn
        Bufferbloat.HIGH -> SpColors.Bad
    }
    val meaning = when (grade) {
        Bufferbloat.LOW -> "Latency stays steady even when the line is busy."
        Bufferbloat.MODERATE -> "Latency rises noticeably when the line is busy."
        Bufferbloat.HIGH ->
            "Latency jumps a lot when the line is busy. Calls and games may lag during downloads. " +
                "This is usually a router setting that this app cannot change."
    }
    Text(
        text = "Bufferbloat: " + grade.label + " (+" + fmt0(ms) + " ms)",
        style = MaterialTheme.typography.titleMedium,
        color = colour
    )
    Text(
        text = meaning,
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.55f)
        )
    }
}

private fun latencyText(s: LatencyStats?): String {
    if (s == null) return "Not measured"
    val m = s.medianMs ?: return "Not measured"
    val j = s.jitterMs
    return fmt0(m) + " ms" + (if (j != null) " (jitter " + fmt0(j) + " ms)" else "")
}

private fun fmt0(v: Double): String = String.format(Locale.US, "%.0f", v)

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
