package com.speedplus.app.ui.optimize

import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import com.speedplus.app.ui.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.speedplus.app.core.dns.AdviceKind
import com.speedplus.app.core.dns.DnsAdvice
import com.speedplus.app.core.network.Transport
import com.speedplus.app.core.optimize.Finding
import com.speedplus.app.core.optimize.MetricChange
import com.speedplus.app.core.optimize.Metrics
import com.speedplus.app.core.optimize.Overall
import com.speedplus.app.core.optimize.Severity
import com.speedplus.app.core.optimize.Verdict
import com.speedplus.app.ui.theme.SpColors
import java.util.Locale

@Composable
fun OptimizeScreen(
    modifier: Modifier = Modifier,
    onClose: () -> Unit,
    viewModel: OptimizeViewModel = viewModel()
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val snapshot by viewModel.network.collectAsStateWithLifecycle()
    var confirm by rememberSaveable { mutableStateOf(false) }

    BackHandler {
        viewModel.leave()
        onClose()
    }

    val onMobile = snapshot?.let { it.metered || it.transport == Transport.CELLULAR } == true
    val canStart = snapshot?.connected == true

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Optimize",
                style = MaterialTheme.typography.headlineMedium,
                color = SpColors.TextPrimary,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = {
                viewModel.leave()
                onClose()
            }) {
                Text("Close", color = SpColors.Accent)
            }
        }

        when (state) {
            is OptUiState.Idle -> IdleBlock(
                canStart = canStart,
                onStart = { if (onMobile) confirm = true else viewModel.start(true) },
                onStartNoSpeed = { viewModel.start(false) }
            )

            is OptUiState.Measuring -> MeasuringBlock(state, onCancel = viewModel::cancel)

            is OptUiState.Report -> ReportBlock(
                state = state,
                onVerify = viewModel::verify,
                onDone = viewModel::reset
            )

            is OptUiState.Compared -> ComparedBlock(
                state = state,
                onAgain = viewModel::reset,
                onDone = {
                    viewModel.reset()
                    onClose()
                }
            )

            is OptUiState.Error -> {
                Note(state.message, SpColors.Warn)
                OutlinedButton(
                    onClick = viewModel::reset,
                    shape = CutCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Try again") }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = SpColors.SurfaceHigh,
            title = { Text("Heads up: you are on mobile or metered data") },
            text = {
                Text(
                    "The speed test uses up to 40 MB, once before and once after (up to 80 MB " +
                        "in total). You can also run Optimize without it. Tap outside if you want out."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.start(true)
                }) { Text("Include speed test", color = SpColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.start(false)
                }) { Text("Without speed test", color = SpColors.Accent) }
            }
        )
    }
}

@Composable
private fun IdleBlock(canStart: Boolean, onStart: () -> Unit, onStartNoSpeed: () -> Unit) {
    Card {
        Text(
            text = "What this does",
            style = MaterialTheme.typography.titleMedium,
            color = SpColors.TextPrimary
        )
        Text(
            text = "1. Measures your connection now (latency, jitter, DNS, speed).\n" +
                "2. Looks for real problems in those numbers.\n" +
                "3. Suggests a change only if the measurements support it.\n" +
                "4. You make the change. Android does not let apps change it for you.\n" +
                "5. Runs the same tests again and shows before and after, side by side.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
        Text(
            text = "Nothing is changed automatically. If nothing measurable can be improved, " +
                "it will say so.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }
    Button(
        onClick = onStart,
        enabled = canStart,
        shape = CutCornerShape(12.dp),
        colors = accentButton(),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
    ) { Text("Start", style = MaterialTheme.typography.titleMedium) }
    OutlinedButton(
        onClick = onStartNoSpeed,
        enabled = canStart,
        shape = CutCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) { Text("Start without the speed test (tiny data use)") }
    Text(
        text = if (canStart) "The full run takes about a minute and uses up to 40 MB, twice."
        else "Get online first, then we start.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun MeasuringBlock(state: OptUiState.Measuring, onCancel: () -> Unit) {
    Card {
        Text(
            text = if (state.kind == RunKind.BASELINE) "Measuring" else "Checking again",
            style = MaterialTheme.typography.titleMedium,
            color = SpColors.TextPrimary
        )
        Text(
            text = state.label,
            style = MaterialTheme.typography.bodyMedium,
            color = SpColors.TextSecondary
        )
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            color = SpColors.Accent,
            trackColor = SpColors.Outline
        )
        Text(
            text = "Keep the app open and do not hop networks mid-run.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }
    OutlinedButton(
        onClick = onCancel,
        shape = CutCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) { Text("Cancel") }
}

@Composable
private fun ReportBlock(state: OptUiState.Report, onVerify: () -> Unit, onDone: () -> Unit) {
    state.notice?.let { Note(it, SpColors.Warn) }

    Card {
        Text(
            text = "Measured now (before)",
            style = MaterialTheme.typography.titleMedium,
            color = SpColors.TextPrimary
        )
        MetricsLines(state.baseline.metrics)
    }

    Card {
        Text(
            text = "What the numbers show",
            style = MaterialTheme.typography.titleMedium,
            color = SpColors.TextPrimary
        )
        for (f in state.findings) FindingLine(f)
    }

    AdviceBlock(state.advice, onVerify, onDone)
}

@Composable
private fun AdviceBlock(advice: DnsAdvice, onVerify: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val host = advice.privateDnsHost

    Card {
        val accent: Color = when (advice.kind) {
            AdviceKind.SWITCH -> SpColors.Accent
            AdviceKind.KEEP -> SpColors.Good
            AdviceKind.NO_BASELINE, AdviceKind.INCONCLUSIVE -> SpColors.Warn
        }
        Text(
            text = "Suggested change",
            style = MaterialTheme.typography.titleMedium,
            color = SpColors.TextPrimary
        )
        Text(
            text = if (advice.kind == AdviceKind.SWITCH) advice.title else "None",
            style = MaterialTheme.typography.titleSmall,
            color = accent
        )
        if (advice.detail.isNotEmpty()) {
            Text(
                text = advice.detail,
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextPrimary
            )
        }
        if (advice.kind != AdviceKind.SWITCH) {
            Text(
                text = "No setting that this app can suggest is supported by the measurements, " +
                    "so nothing needs to be changed.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
    }

    if (advice.kind == AdviceKind.SWITCH && host != null) {
        Card {
            Text(
                text = "How to apply it",
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            Text(
                text = "1. Tap \"Copy hostname\" below.\n" +
                    "2. Tap \"Open network settings\". Find Private DNS (on many phones under " +
                    "Connection & sharing).\n" +
                    "3. Choose \"Private DNS provider hostname\" and paste:",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            Text(
                text = host,
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            Text(
                text = "4. Save, come back here and tap \"Verify\". The same tests run again.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            OutlinedButton(
                onClick = { clipboard.setText(AnnotatedString(host)) },
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Copy hostname") }
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                    } catch (e: ActivityNotFoundException) {
                        // Some devices hide this screen; the steps above still apply.
                    }
                },
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Open network settings") }
        }
        Button(
            onClick = onVerify,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Verify (run same tests)", style = MaterialTheme.typography.titleMedium) }
        TextButton(
            onClick = onDone,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Nah, not changing anything", color = SpColors.TextSecondary) }
    } else {
        Button(
            onClick = onDone,
            shape = CutCornerShape(12.dp),
            colors = accentButton(),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
    }
}

@Composable
private fun ComparedBlock(state: OptUiState.Compared, onAgain: () -> Unit, onDone: () -> Unit) {
    val headline: Color = when (state.overall) {
        Overall.IMPROVED -> SpColors.Good
        Overall.WORSE -> SpColors.Bad
        Overall.MIXED, Overall.INCONCLUSIVE -> SpColors.Warn
        Overall.NO_CHANGE -> SpColors.TextPrimary
    }

    Card {
        Text(
            text = state.overall.label,
            style = MaterialTheme.typography.titleLarge,
            color = headline
        )
        when (state.dnsApplied) {
            true -> Text(
                text = "Android now reports your new Private DNS, so this compares before " +
                    "and after the change.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            false -> Text(
                text = "Android does not report the suggested Private DNS as active. Any " +
                    "difference below is normal test-to-test variation, not the effect of a change.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.Warn
            )
            null -> Unit
        }
    }

    Card {
        Row(Modifier.fillMaxWidth()) {
            Text(
                "",
                modifier = Modifier.weight(0.40f)
            )
            Text(
                "Before",
                style = MaterialTheme.typography.labelMedium,
                color = SpColors.TextSecondary,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.20f)
            )
            Text(
                "After",
                style = MaterialTheme.typography.labelMedium,
                color = SpColors.TextSecondary,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(0.20f)
            )
            Text(
                "",
                modifier = Modifier.weight(0.20f)
            )
        }
        HorizontalDivider(color = SpColors.Outline)
        for (c in state.changes) ChangeRow(c)
        Text(
            text = "Small differences are treated as noise. Speed and latency vary from one " +
                "test to the next even on an unchanged connection.",
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }

    if (state.advice.privateDnsHost != null) {
        Card {
            Text(
                text = "Undo",
                style = MaterialTheme.typography.titleMedium,
                color = SpColors.TextPrimary
            )
            Text(
                text = state.restoreText,
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
    }

    Button(
        onClick = onDone,
        shape = CutCornerShape(12.dp),
        colors = accentButton(),
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
    ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
    OutlinedButton(
        onClick = onAgain,
        shape = CutCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) { Text("Start over") }
}

@Composable
private fun ChangeRow(c: MetricChange) {
    val (mark, color) = when (c.verdict) {
        Verdict.BETTER -> "Better" to SpColors.Good
        Verdict.WORSE -> "Worse" to SpColors.Bad
        Verdict.SAME -> "Same" to SpColors.TextSecondary
        Verdict.UNKNOWN -> "n/a" to SpColors.TextSecondary
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = c.name,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextPrimary,
            modifier = Modifier.weight(0.40f)
        )
        Text(
            text = value(c.before, c.unit),
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.20f)
        )
        Text(
            text = value(c.after, c.unit),
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.20f)
        )
        Text(
            text = mark,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.20f)
        )
    }
}

@Composable
private fun MetricsLines(m: Metrics) {
    Line("Latency (median)", m.medianMs?.let { fmt(it, 0) + " ms" } ?: "n/a")
    Line("Jitter", m.jitterMs?.let { fmt(it, 1) + " ms" } ?: "n/a")
    Line("Failed requests", fmt(m.failurePct, 0) + "%")
    Line("DNS lookup", m.dnsMs?.let { fmt(it, 0) + " ms" } ?: "n/a")
    Line("Download", m.downloadMbps?.let { fmt(it, 1) + " Mbps" } ?: "not tested")
    Line("Download server", m.downloadServer ?: "not tested")
    Line("Upload", m.uploadMbps?.let { fmt(it, 1) + " Mbps" } ?: "not tested")
    Line("Extra delay under load", m.bloatMs?.let { fmt(it, 0) + " ms" } ?: "not tested")
    Text(
        text = "Latency is HTTP round-trip time to Cloudflare, not an ICMP ping. " +
            "DNS speed is not download speed.",
        style = MaterialTheme.typography.bodySmall,
        color = SpColors.TextSecondary
    )
}

@Composable
private fun Line(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary,
            modifier = Modifier.weight(0.5f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextPrimary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.5f)
        )
    }
}

@Composable
private fun FindingLine(f: Finding) {
    val color = when (f.severity) {
        Severity.INFO -> SpColors.Good
        Severity.WARN -> SpColors.Warn
        Severity.BAD -> SpColors.Bad
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = f.title,
            style = MaterialTheme.typography.bodyMedium,
            color = color
        )
        Text(
            text = f.detail,
            style = MaterialTheme.typography.bodySmall,
            color = SpColors.TextSecondary
        )
    }
}

@Composable
private fun Note(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        content()
    }
}

@Composable
private fun accentButton() = ButtonDefaults.buttonColors(
    containerColor = SpColors.Accent,
    contentColor = MaterialTheme.colorScheme.onPrimary,
    disabledContainerColor = SpColors.SurfaceHigh,
    disabledContentColor = SpColors.TextSecondary
)

private fun fmt(v: Double, decimals: Int): String =
    String.format(Locale.US, "%." + decimals + "f", v)

private fun value(v: Double?, unit: String): String =
    if (v == null) "n/a" else fmt(v, if (unit == "ms" || unit == "%") 0 else 1)
