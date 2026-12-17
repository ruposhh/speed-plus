package com.speedplus.app.ui.dns

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.speedplus.app.ui.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.speedplus.app.core.dns.AdviceKind
import com.speedplus.app.core.dns.DnsAdvice
import com.speedplus.app.core.dns.DnsRowResult
import com.speedplus.app.core.dns.DnsTransport
import com.speedplus.app.core.network.NetworkSnapshot
import com.speedplus.app.ui.theme.SpColors
import java.util.Locale

@Composable
fun DnsScreen(
    modifier: Modifier = Modifier,
    viewModel: DnsViewModel = viewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    // Leaving the tab stops the test, so two tabs never saturate
    // the same line and corrupt each other's numbers.
    DisposableEffect(Unit) { onDispose { viewModel.cancel() } }
    val snapshot = viewModel.network.collectAsStateWithLifecycle().value

    val running = state is DnsUiState.Running
    val rows: List<DnsRowResult> = when (state) {
        is DnsUiState.Running -> state.rows
        is DnsUiState.Done -> state.rows
        else -> emptyList()
    }
    val advice: DnsAdvice? = (state as? DnsUiState.Done)?.advice

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp)
    ) {
        Column {
            Text(
                text = "DNS Intelligence",
                style = MaterialTheme.typography.headlineMedium,
                color = SpColors.TextPrimary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when (state) {
                    is DnsUiState.Idle ->
                        "Compares Cloudflare, Google and Quad9 with your current DNS."
                    is DnsUiState.Running ->
                        "Testing ${state.label} (${state.done} of ${state.total})..."
                    is DnsUiState.Done -> "Test complete."
                    is DnsUiState.Error -> state.message
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (state is DnsUiState.Error) SpColors.Warn else SpColors.TextSecondary
            )
        }

        CurrentDnsPanel(snapshot)

        if (advice != null) {
            AdviceCard(advice)
        }

        if (rows.isNotEmpty()) {
            ResultsList(rows)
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
                    onClick = viewModel::start,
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
                        text = if (state is DnsUiState.Done) "Test again" else "Test DNS",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "About 100 tiny DNS queries, well under 100 KB of data. " +
                    "DNS speed is not download speed: it only affects how fast a " +
                    "connection starts. Popular domains are usually cached by resolvers, " +
                    "so this shows how close and quick each resolver is.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun CurrentDnsPanel(snapshot: NetworkSnapshot?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "CURRENT DNS",
            style = MaterialTheme.typography.labelSmall,
            color = SpColors.TextSecondary
        )
        if (snapshot == null || !snapshot.connected) {
            Text(
                text = "No network up right now.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        } else {
            DetailLine(
                "Network DNS",
                if (snapshot.dnsServers.isEmpty()) "Not reported"
                else snapshot.dnsServers.joinToString("\n")
            )
            DetailLine(
                "Private DNS",
                when {
                    !snapshot.privateDnsActive -> "Off"
                    snapshot.privateDnsHost.isNullOrEmpty() -> "On (automatic)"
                    else -> "On (${snapshot.privateDnsHost})"
                }
            )
            if (snapshot.vpnActive) {
                Text(
                    text = "A VPN is active. It may handle DNS itself, so these results can " +
                        "differ from what your apps experience.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpColors.Warn
                )
            }
        }
    }
}

@Composable
private fun AdviceCard(advice: DnsAdvice) {
    val context = LocalContext.current
    val accent: Color = when (advice.kind) {
        AdviceKind.SWITCH -> SpColors.Accent
        AdviceKind.KEEP -> SpColors.Good
        AdviceKind.NO_BASELINE, AdviceKind.INCONCLUSIVE -> SpColors.Warn
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = advice.title,
            style = MaterialTheme.typography.titleMedium,
            color = accent
        )
        if (advice.detail.isNotEmpty()) {
            Text(
                text = advice.detail,
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextPrimary
            )
        }
        if (advice.kind == AdviceKind.SWITCH && advice.privateDnsHost != null) {
            Text(
                text = "To use it: open network settings, find Private DNS (on many phones " +
                    "under Connection & sharing), choose \"Private DNS provider hostname\" and " +
                    "enter:",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            Text(
                text = advice.privateDnsHost,
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                    } catch (e: ActivityNotFoundException) {
                        // Some devices do not expose this screen; the steps above still apply.
                    }
                },
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open network settings")
            }
            Text(
                text = "Android does not let apps change this for you. To undo it later, set " +
                    "Private DNS back to Automatic or Off. Re-test afterwards to confirm it helped.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
    }
}

@Composable
private fun ResultsList(rows: List<DnsRowResult>) {
    val usableMax = rows.mapNotNull { it.medianMs }.maxOrNull() ?: 1.0
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        DnsTransport.values().forEach { transport ->
            val group = rows
                .filter { it.transport == transport }
                // Reliable rows first: a 1-of-8 fluke must not top the list.
                .sortedWith(
                    compareBy<DnsRowResult> { if (it.stats.received >= 5) 0 else 1 }
                        .thenBy { it.medianMs ?: Double.MAX_VALUE }
                )
            if (group.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = transport.label.uppercase(Locale.US),
                        style = MaterialTheme.typography.labelSmall,
                        color = SpColors.TextSecondary
                    )
                    group.forEach { row -> ResultRow(row, usableMax) }
                }
            }
        }
    }
}

@Composable
private fun ResultRow(row: DnsRowResult, maxMs: Double) {
    val median = row.medianMs
    val answered = row.stats.received
    val sent = row.stats.sent
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.label + "  " + (row.host ?: row.target),
                style = MaterialTheme.typography.bodyMedium,
                color = SpColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (median == null) "No answer" else fmt(median) + " ms",
                style = MaterialTheme.typography.titleMedium,
                color = if (median == null) SpColors.Bad else SpColors.TextPrimary
            )
        }
        val fraction = if (median == null || maxMs <= 0.0) 0f else (median / maxMs).toFloat().coerceIn(0.03f, 1f)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(SpColors.Outline, RoundedCornerShape(2.dp))
        ) {
            if (median != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(4.dp)
                        .background(SpColors.Accent, RoundedCornerShape(2.dp))
                )
            }
        }
        Text(
            text = if (median == null) {
                "Blocked, or this network cannot reach it at all."
            } else {
                "median of $answered of $sent answered" +
                    (row.firstMs?.let { " · first query ${fmt(it)} ms (includes connection setup)" } ?: "")
            },
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary,
            modifier = Modifier.weight(0.4f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.6f)
        )
    }
}

private fun fmt(v: Double): String = String.format(Locale.US, "%.0f", v)
