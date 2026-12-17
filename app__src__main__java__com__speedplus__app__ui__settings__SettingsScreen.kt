package com.speedplus.app.ui.settings

import okhttp3.Request
import okhttp3.OkHttpClient
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import com.speedplus.app.core.network.Endpoints
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.OutlinedTextField
import com.speedplus.app.ui.theme.ThemeColors
import com.speedplus.app.ui.theme.AppPrefs
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.border
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import com.speedplus.app.ui.i18n.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.speedplus.app.data.HistoryRecord
import com.speedplus.app.ui.theme.SpColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = viewModel()
) {
    var showHistory by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showHistory) { showHistory = false }

    if (showHistory) {
        HistoryView(modifier, viewModel) { showHistory = false }
    } else {
        MainSettings(modifier, viewModel) { showHistory = true }
    }
}

@Composable
private fun MainSettings(
    modifier: Modifier,
    viewModel: SettingsViewModel,
    onOpenHistory: () -> Unit
) {
    val context = LocalContext.current
    val save = viewModel.saveEnabled.collectAsStateWithLifecycle().value

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = SpColors.TextPrimary
        )

        Panel("Language") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "English", true to "বাংলা").forEach { (bn, name) ->
                    OutlinedButton(
                        onClick = { AppPrefs.setLanguage(bn) },
                        shape = CutCornerShape(12.dp)
                    ) {
                        Text(if (AppPrefs.bangla == bn) "✓ $name" else name)
                    }
                }
            }
        }

        Panel("Theme color") {
            ThemeColors.chunked(5).forEachIndexed { row, colors ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    colors.forEachIndexed { col, color ->
                        val index = row * 5 + col
                        Box(
                            Modifier
                                .size(44.dp)
                                .clickable { AppPrefs.setTheme(index) }
                                .border(
                                    2.dp,
                                    if (AppPrefs.themeIndex == index) Color.White else Color.Transparent,
                                    CutCornerShape(10.dp)
                                )
                                .padding(6.dp)
                                .background(color, CutCornerShape(7.dp))
                        )
                    }
                }
            }
        }

        ServerPanel()

        Panel("History") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Save results on this phone",
                        style = MaterialTheme.typography.bodyLarge,
                        color = SpColors.TextPrimary
                    )
                    Text(
                        "Only the summary of each finished test. Never uploaded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = SpColors.TextSecondary
                    )
                }
                Switch(
                    checked = save,
                    onCheckedChange = viewModel::setSaveEnabled,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = SpColors.Accent,
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }
            OutlinedButton(
                onClick = onOpenHistory,
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("View history") }
        }

        Panel("Private DNS") {
            Text(
                "Android does not let apps change Private DNS. This opens your network " +
                    "settings so you can do it yourself after a DNS test suggests a change.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                    } catch (e: ActivityNotFoundException) {
                        // Nothing to open on this phone.
                    }
                },
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Open network settings") }
        }

        Panel("VPN and Cloudflare WARP") {
            Text(
                "Smart VPN in Modes is groundwork only — no tunnel server yet, so it " +
            "cannot switch on today. Android allows only one active VPN at a time, " +
            "so keep 1.1.1.1 on for JAV and your ISP cannot see which sites you touch. If a VPN or WARP " +
            "is on, the numbers here show the path through it, and Private DNS may " +
            "not apply. WARP does not always make a connection faster, by the way.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
            OutlinedButton(
                onClick = {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://one.one.one.one/"))
                        )
                    } catch (e: ActivityNotFoundException) {
                        // No browser installed.
                    }
                },
                shape = CutCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Official Cloudflare WARP page") }
        }

        Panel("Privacy") {
            Text(
                "Internet permission: to run the tests.\n" +
                    "Network state permission: to see whether you are on Wi-Fi or mobile data.\n\n" +
                    "No account, no tracking, no ads. Tests talk to public test " +
            "servers (Cloudflare, plus OVH/Vultr fallbacks, Google/Quad9 DNS, " +
            "or your own custom server) and, in Modes, knock on your JAV " +
            "sites. History stays on this phone and you can delete it any time.",
                style = MaterialTheme.typography.bodySmall,
                color = SpColors.TextSecondary
            )
        }
    }
}

@Composable
private fun HistoryView(
    modifier: Modifier,
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val records = viewModel.records.collectAsStateWithLifecycle().value
    var confirm by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.load() }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = SpColors.Surface,
            title = { Text("Delete all history?") },
            text = { Text("This removes every saved result from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    viewModel.clear()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Cancel") }
            }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "History",
                    style = MaterialTheme.typography.headlineMedium,
                    color = SpColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onBack) { Text("Back", color = SpColors.Accent) }
            }
        }
        if (records.isEmpty()) {
            item {
                Text(
                    "Nothing saved yet. Finished speed tests, optimize checks and gaming or " +
                        "streaming checks appear here while saving is on.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpColors.TextSecondary
                )
            }
        } else {
            items(records, key = { it.id }) { r -> RecordRow(r) }
            item {
                OutlinedButton(
                    onClick = { confirm = true },
                    shape = CutCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) { Text("Delete all history", color = SpColors.Bad) }
            }
        }
    }
}

@Composable
private fun RecordRow(r: HistoryRecord) {
    val whenText = remember(r.timeMs) {
        SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(r.timeMs))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(r.title, style = MaterialTheme.typography.titleMedium, color = SpColors.TextPrimary)
        Text(
            whenText + "  -  " + r.transport,
            style = MaterialTheme.typography.labelMedium,
            color = SpColors.TextSecondary
        )
        Text(r.detail, style = MaterialTheme.typography.bodySmall, color = SpColors.TextSecondary)
    }
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SpColors.Surface, CutCornerShape(12.dp))
            .border(1.dp, SpColors.Outline, CutCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = SpColors.TextPrimary)
        content()
    }
}

@Composable
private fun ServerPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(Endpoints.custom) }
    var status by remember { mutableStateOf("") }

    Panel("Test server") {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it; status = "" },
            placeholder = { Text("Blank = Cloudflare") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedButton(
            shape = CutCornerShape(12.dp),
            onClick = {
                val clean = url.trim().trimEnd('/')
                scope.launch {
                    val ok = clean.isEmpty() ||
                        (clean.startsWith("https://") && serverHealthy(clean))
                    if (ok) Endpoints.save(context, clean)
                    status = if (ok) "Saved." else "Server did not answer. Not saved."
                }
            }
        ) { Text("Save") }
        if (status.isNotEmpty()) Text(status, color = SpColors.TextSecondary)
    }
}

private suspend fun serverHealthy(base: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        OkHttpClient().newCall(Request.Builder().url("$base/health").build())
            .execute().use { it.isSuccessful }
    }.getOrDefault(false)
}
