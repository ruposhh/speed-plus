package com.speedplus.app.ui.home

import com.speedplus.app.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.speedplus.app.ui.i18n.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.speedplus.app.core.network.LatencyResult
import com.speedplus.app.core.network.NetworkSnapshot
import com.speedplus.app.core.network.Quality
import com.speedplus.app.core.network.Transport
import com.speedplus.app.ui.theme.SpColors
import java.util.Locale

@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onOptimize: () -> Unit,
    viewModel: HomeViewModel = viewModel()
) {
    val snapshot by viewModel.network.collectAsStateWithLifecycle()
    val latencyState = viewModel.latency.collectAsStateWithLifecycle().value
    var expanded by rememberSaveable { mutableStateOf(false) }

    val result: LatencyResult? = (latencyState as? LatencyUiState.Done)?.result

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        Column {
            Image(
                painter = painterResource(R.drawable.sp_wordmark),
                contentDescription = "Speed Plus",
                modifier = Modifier.height(36.dp)
            )
            Spacer(Modifier.height(8.dp))
            StatusHeader(
                snapshot = snapshot,
                expanded = expanded,
                onToggle = { expanded = !expanded }
            )
            AnimatedVisibility(visible = expanded) {
                DetailsPanel(snapshot, result)
            }
        }

        Row(Modifier.fillMaxWidth()) {
            Metric("DOWNLOAD", "--", "Mbps", big = true, modifier = Modifier.weight(1f))
            Metric("UPLOAD", "--", "Mbps", big = true, modifier = Modifier.weight(1f))
        }

        HorizontalDivider(color = SpColors.Outline)

        Row(Modifier.fillMaxWidth()) {
            Metric(
                "LATENCY",
                result?.stats?.medianMs?.let { fmt(it, 0) } ?: "--",
                "ms",
                modifier = Modifier.weight(1f)
            )
            Metric(
                "JITTER",
                result?.stats?.jitterMs?.let { fmt(it, 1) } ?: "--",
                "ms",
                modifier = Modifier.weight(1f)
            )
            Metric(
                "QUALITY",
                result?.quality?.label ?: "--",
                "",
                modifier = Modifier.weight(1f),
                valueStyle = MaterialTheme.typography.titleMedium,
                valueColor = qualityColor(result?.quality)
            )
        }

        MeasureBlock(
            state = latencyState,
            canStart = snapshot?.connected == true,
            onStart = viewModel::measureLatency,
            onCancel = viewModel::cancelMeasurement
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Run one real test and the live chart shows up here",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(16.dp)
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Button(
                onClick = onOptimize,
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
                Text("Optimize", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Measures first, only suggests what the numbers back up, then checks again",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun fmt(value: Double, decimals: Int): String =
    String.format(Locale.US, "%." + decimals + "f", value)

private fun fmtMs(value: Double?): String =
    if (value == null) "n/a" else fmt(value, 1) + " ms"

private fun qualityColor(q: Quality?): Color = when (q) {
    null -> SpColors.TextPrimary
    Quality.EXCELLENT, Quality.GOOD -> SpColors.Good
    Quality.FAIR -> SpColors.Warn
    Quality.POOR, Quality.UNSTABLE -> SpColors.Bad
}

private fun transportLabel(s: NetworkSnapshot): String {
    val base = when (s.transport) {
        Transport.WIFI -> "Wi-Fi"
        Transport.CELLULAR -> "Mobile data"
        Transport.ETHERNET -> "Ethernet"
        Transport.OTHER -> "Other network"
        Transport.NONE -> "Offline"
    }
    return if (s.vpnActive) "$base + VPN" else base
}

private fun formatKbps(kbps: Int): String = when {
    kbps <= 0 -> "Not reported"
    kbps >= 1000 -> "${kbps / 1000} Mbps"
    else -> "$kbps Kbps"
}

@Composable
private fun MeasureBlock(
    state: LatencyUiState,
    canStart: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    val caption: String
    val captionColor: Color
    when (state) {
        is LatencyUiState.Done -> {
            val s = state.result.stats
            caption = "${s.received} of ${s.sent} requests answered. " +
                "HTTP round-trip time to Cloudflare, not an ICMP ping."
            captionColor = SpColors.TextSecondary
        }
        is LatencyUiState.Error -> {
            caption = state.message
            captionColor = SpColors.Warn
        }
        is LatencyUiState.Running -> {
            caption = "Sending about 11 small requests..."
            captionColor = SpColors.TextSecondary
        }
        is LatencyUiState.Idle -> {
            caption = "Uses about 11 tiny requests (a few KB of data)."
            captionColor = SpColors.TextSecondary
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state is LatencyUiState.Running) {
            OutlinedButton(
                onClick = onCancel,
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Measuring... tap to cancel")
            }
        } else {
            OutlinedButton(
                onClick = onStart,
                enabled = canStart,
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Measure latency")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = captionColor,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun StatusHeader(
    snapshot: NetworkSnapshot?,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val dotColor = when {
        snapshot == null -> SpColors.TextSecondary
        !snapshot.connected -> SpColors.Bad
        snapshot.validated -> SpColors.Good
        else -> SpColors.Warn
    }
    val text = when {
        snapshot == null -> "Checking connection..."
        !snapshot.connected -> "No connection"
        snapshot.validated -> "${transportLabel(snapshot)} · Internet verified"
        else -> "${transportLabel(snapshot)} · Internet not verified"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(dotColor, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = SpColors.TextSecondary,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = if (expanded) "Hide" else "Details",
            style = MaterialTheme.typography.labelMedium,
            color = SpColors.Accent
        )
    }
}

@Composable
private fun DetailsPanel(snapshot: NetworkSnapshot?, result: LatencyResult?) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (snapshot == null || !snapshot.connected) {
            Text(
                text = "No network up right now, nothing to describe.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        } else {
            DetailRow("Connection", transportLabel(snapshot))
            DetailRow("Data type", if (snapshot.metered) "Metered" else "Unmetered")
            snapshot.wifiSignalDbm?.let { DetailRow("Wi-Fi signal", "$it dBm") }
            DetailRow(
                "DNS servers",
                if (snapshot.dnsServers.isEmpty()) "Not reported"
                else snapshot.dnsServers.joinToString("\n")
            )
            DetailRow(
                "Private DNS",
                when {
                    !snapshot.privateDnsActive -> "Off"
                    snapshot.privateDnsHost.isNullOrEmpty() -> "On (automatic)"
                    else -> "On (${snapshot.privateDnsHost})"
                }
            )
            DetailRow(
                "Link estimate",
                "${formatKbps(snapshot.estDownKbps)} down · ${formatKbps(snapshot.estUpKbps)} up"
            )
            Text(
                text = "That link estimate is Android guessing, not a real measured speed.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )

            if (result != null) {
                HorizontalDivider(color = SpColors.Outline)
                val s = result.stats
                DetailRow("DNS lookup", fmtMs(result.dnsMs) + " (may be cached)")
                DetailRow("TCP connect", fmtMs(result.tcpMs))
                DetailRow("TLS handshake", fmtMs(result.tlsMs))
                DetailRow("First request", fmtMs(result.firstRequestMs))
                DetailRow("Protocol", result.protocol ?: "n/a")
                DetailRow(
                    "Min / median / max",
                    "${s.minMs?.let { fmt(it, 0) } ?: "n/a"} / " +
                        "${s.medianMs?.let { fmt(it, 0) } ?: "n/a"} / " +
                        "${s.maxMs?.let { fmt(it, 0) } ?: "n/a"} ms"
                )
                DetailRow("Failed requests", "${s.sent - s.received} of ${s.sent}")
                Text(
                    text = "Failed requests are not exact packet loss. " +
                        "Jitter is the average change between consecutive samples.",
                    style = MaterialTheme.typography.bodySmall,
                    color = SpColors.TextSecondary
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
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

@Composable
private fun Metric(
    label: String,
    value: String,
    unit: String,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    valueStyle: TextStyle? = null,
    valueColor: Color = SpColors.TextPrimary
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SpColors.TextSecondary
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                style = valueStyle ?: if (big) MaterialTheme.typography.displaySmall
                else MaterialTheme.typography.headlineSmall,
                color = valueColor
            )
            if (unit.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = unit,
                    style = MaterialTheme.typography.bodySmall,
                    color = SpColors.TextSecondary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
        }
    }
}
